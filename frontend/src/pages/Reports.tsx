import { useEffect, useState, type FormEvent } from 'react'
import { Users, Stethoscope, Wallet, Receipt, RefreshCw, Download, ChevronLeft, ChevronRight,
  ChartNoAxesCombined, CalendarDays, AlertCircle } from 'lucide-react'
import { isAxiosError } from 'axios'
import api from '../services/api'
import { useAuth } from '../context/AuthContext'
import './reports.css'

type Range = {from:string;to:string}
type Preset = 'today'|'week'|'month'|'custom'
type Summary = {patients:number;tokens:number;consultations:number;appointments:number;paidBills:number;collectedPaise:number;
  issuedBills:number;issuedPaise:number;unpaidIssuedBills:number;unpaidIssuedPaise:number;outstandingBills:number;outstandingPaise:number}
type Day = {date:string;patients:number;tokens:number;consultations:number;appointments:number;paidBills:number;collectedPaise:number}
type Doctor = {doctorId:number;doctorName:string;active:boolean;tokens:number;consultations:number;appointments:number;paidBills:number;collectedPaise:number}
type AppointmentStatus = {status:string;count:number}
type PaymentMethod = {method:string;count:number;collectedPaise:number}
type Report = Range & {summary:Summary;days:Day[];doctors:Doctor[];appointmentStatuses:AppointmentStatus[];paymentMethods:PaymentMethod[]}
type ExportKind = 'summary'|'daily'|'doctors'|'appointments'|'payments'
type Bucket = {label:string;description:string;collectedPaise:number;consultations:number}

const currency=new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR',minimumFractionDigits:2,maximumFractionDigits:2})
const whole=new Intl.NumberFormat('en-IN')
const money=(paise:number)=>currency.format(paise/100)
const rupees=(paise:number)=>(paise/100).toFixed(2)
const dayLabel=(day:string)=>new Date(day+'T12:00:00').toLocaleDateString('en-IN',{day:'numeric',month:'short'})
const fullDay=(day:string)=>new Date(day+'T12:00:00').toLocaleDateString('en-IN',{day:'numeric',month:'short',year:'numeric'})
const statusLabel=(status:string)=>({BOOKED:'Booked',CHECKED_IN:'Checked in',IN_PROGRESS:'In progress',COMPLETED:'Completed',
  CANCELLED:'Cancelled',NO_SHOW:'No-show',SKIPPED:'Skipped'}[status]??status)
const methodLabel=(method:string)=>({CASH:'Cash',UPI:'UPI',CARD:'Card'}[method]??method)
const PAGE_SIZE=10

function localDate(d:Date) {
  return `${d.getFullYear()}-${String(d.getMonth()+1).padStart(2,'0')}-${String(d.getDate()).padStart(2,'0')}`
}
function presetRange(preset:Exclude<Preset,'custom'>):Range {
  const now=new Date(), first=new Date(now)
  if(preset==='week')first.setDate(first.getDate()-6)
  if(preset==='month')first.setDate(1)
  return {from:localDate(first),to:localDate(now)}
}
function valid(range:Range) {
  if(!range.from||!range.to||range.from>'9998-12-31'||range.from<'1900-01-01'||range.to>'9998-12-31')return false
  const days=(Date.parse(range.to+'T00:00:00Z')-Date.parse(range.from+'T00:00:00Z'))/86400000
  return Number.isFinite(days)&&days>=0&&days<366
}
function errorText(error:unknown) {
  return isAxiosError(error)&&typeof error.response?.data?.message==='string'
    ?error.response.data.message:'Could not load reports. Check your connection and try again.'
}

function buckets(days:Day[]):Bucket[] {
  const result:Bucket[]=[]
  for(let i=0;i<days.length;i++){
    const d=days[i]
    const key=days.length<=14?d.date:days.length<=56?days[Math.floor(i/7)*7].date:d.date.slice(0,7)
    const label=days.length>56?new Date(key+'-01T12:00:00').toLocaleDateString('en-IN',{month:'short',year:'2-digit'}):dayLabel(key)
    let b=result.at(-1)
    if(!b||b.label!==label||days.length<=14){
      b={label,description:fullDay(d.date),collectedPaise:0,consultations:0}
      result.push(b)
    }else{
      const start=b.description.split(' – ')[0]
      b.description=start+' – '+fullDay(d.date)
    }
    b.collectedPaise+=d.collectedPaise;b.consultations+=d.consultations
  }
  return result
}

// All exports come from the loaded report, so they match the screen's snapshot.
// Prefix formula-like strings and escape CSV quotes/newlines, including doctor names.
function csvCell(value:string|number) {
  let s=String(value)
  if(typeof value==='string'&&(/^[\s\u0000-\u001f]*[=+\-@＝＋－＠]/u.test(s)||/^[\t\r\n]/u.test(s)))s="'"+s
  return '"'+s.replaceAll('"','""')+'"'
}
function downloadReport(report:Report,kind:ExportKind) {
  const s=report.summary
  let rows:(string|number)[][]
  switch(kind){
    case 'summary':rows=[
      ['Metric','Value','Basis'],
      ['Distinct queue patients',s.patients,'Selected token dates, excluding cancelled/no-show'],
      ['Queue tokens',s.tokens,'Selected token dates, excluding cancelled/no-show'],
      ['Completed consultations',s.consultations,'Completion dates'],
      ['Appointments',s.appointments,'Scheduled dates, all current statuses'],
      ['Payments recorded',s.paidBills,'Payment dates'],
      ['Collected revenue (INR)',rupees(s.collectedPaise),'Payment dates'],
      ['Non-void bills issued',s.issuedBills,'Bill issue dates'],
      ['Non-void billed amount (INR)',rupees(s.issuedPaise),'Bill issue dates'],
      ['Currently unpaid bills issued',s.unpaidIssuedBills,'Bill issue dates, currently unpaid'],
      ['Currently unpaid issued amount (INR)',rupees(s.unpaidIssuedPaise),'Bill issue dates, currently unpaid'],
      ['Current outstanding bills',s.outstandingBills,'All issue dates, currently unpaid'],
      ['Current outstanding (INR)',rupees(s.outstandingPaise),'All issue dates, currently unpaid']
    ];break
    case 'daily':rows=[['Date','Distinct queue patients (day)','Queue tokens','Completed consultations','Appointments','Payments','Collected revenue (INR)'],
      ...report.days.map(d=>[d.date,d.patients,d.tokens,d.consultations,d.appointments,d.paidBills,rupees(d.collectedPaise)])];break
    case 'doctors':rows=[['Doctor ID','Doctor','Active','Queue tokens','Completed consultations','Appointments','Payments','Collected revenue (INR)'],
      ...report.doctors.map(d=>[d.doctorId,d.doctorName,d.active?'Yes':'No',d.tokens,d.consultations,d.appointments,d.paidBills,rupees(d.collectedPaise)])];break
    case 'appointments':rows=[['Current status','Appointments'],...report.appointmentStatuses.map(a=>[statusLabel(a.status),a.count])];break
    case 'payments':rows=[['Payment method','Payments','Collected revenue (INR)'],...report.paymentMethods.map(p=>[methodLabel(p.method),p.count,rupees(p.collectedPaise)])];break
  }
  rows=rows.map((row,i)=>i===0?['From','To',...row]:[report.from,report.to,...row])
  const blob=new Blob(['\ufeff',rows.map(row=>row.map(csvCell).join(',')).join('\r\n'),'\r\n'],{type:'text/csv;charset=utf-8;'})
  const url=URL.createObjectURL(blob)
  const a=document.createElement('a');a.href=url;a.download=`clinicflow-${kind}-${report.from}-${report.to}.csv`
  document.body.appendChild(a);a.click();a.remove();window.setTimeout(()=>URL.revokeObjectURL(url),1000)
}

function Trend({data,metric}:{data:Bucket[];metric:'collectedPaise'|'consultations'}) {
  const financial=metric==='collectedPaise'
  const format=financial?money:(n:number)=>whole.format(n)
  const max=Math.max(0,...data.map(d=>d[metric]))
  const total=data.reduce((sum,d)=>sum+d[metric],0)
  return <section className="panel report-trend">
    <div className="panel-head">
      <div><h3>{financial?'Revenue collected':'Completed consultations'}</h3><p>{financial?'By payment date':'By completion date'}</p></div>
      <span className={`report-trend-icon ${financial?'green':'blue'}`}>{financial?<Wallet size={18}/>:<Stethoscope size={18}/>}</span>
    </div>
    <strong className="report-chart-total">{format(total)}</strong>
    {max===0?<div className="report-chart-empty">No {financial?'payments':'completed consultations'} in this period.</div>:
      <div className="report-chart" role="img" aria-label={`${financial?'Revenue':'Completed consultations'} trend, total ${format(total)}. Exact daily values in the daily activity table.`}>
        <div className="report-chart-axis" aria-hidden="true"><span>{format(max)}</span><span>{format(0)}</span></div>
        <div className="report-columns" style={{gridTemplateColumns:`repeat(${data.length}, minmax(0, 1fr))`}} aria-hidden="true">
          {data.map((b,i)=><div className="report-column" key={i} title={`${b.description}: ${format(b[metric])}`}>
            <div className={`report-column-bar ${financial?'financial':'clinical'}`} style={{height:`${b[metric]/max*100}%`}}/>
          </div>)}
        </div>
        <div className="report-chart-dates" aria-hidden="true"><span>{data[0]?.label}</span>{data.length>1&&<span>{data.at(-1)?.label}</span>}</div>
      </div>}
    <p className="report-note">{data.length===1?'Single period':data.length>0?'Exact daily figures are below.':''}</p>
  </section>
}

export default function Reports(){
  const {user}=useAuth()
  const [preset,setPreset]=useState<Preset>('week')
  const [range,setRange]=useState<Range>(()=>presetRange('week'))
  const [draft,setDraft]=useState<Range>(()=>presetRange('week'))
  const [rangeError,setRangeError]=useState('')
  const [report,setReport]=useState<Report|null>(null)
  const [loadedKey,setLoadedKey]=useState('')
  const [error,setError]=useState('')
  const [loading,setLoading]=useState(true)
  const [refresh,setRefresh]=useState(0)
  const [exportKind,setExportKind]=useState<ExportKind>('summary')
  const [page,setPage]=useState(0)
  const key=`${user?.clinicId??''}:${user?.userId??''}:${range.from}:${range.to}:${refresh}`

  useEffect(()=>{
    if(!user||user.role!=='OWNER')return
    const controller=new AbortController()
    setLoading(true);setError('');setReport(null)
    api.get<Report>('/reports',{params:range,signal:controller.signal})
      .then(({data})=>{if(!controller.signal.aborted){
        if(data.from!==range.from||data.to!==range.to)throw new Error('The report range did not match.')
        setReport(data);setLoadedKey(key)
      }})
      .catch((err:unknown)=>{if(!controller.signal.aborted){setError(errorText(err));setLoadedKey(key)}})
      .finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return ()=>controller.abort()
  },[user,range,key])

  function changePreset(p:Exclude<Preset,'custom'>){
    const next=presetRange(p)
    setPreset(p);setDraft(next);setRange(next);setRangeError('');setPage(0)
  }
  function applyRange(e:FormEvent){
    e.preventDefault()
    if(!valid(draft)){setRangeError('Choose valid start and end dates, up to 366 days.');return}
    setPreset('custom');setRange({...draft});setRangeError('');setPage(0)
  }
  const ready=!loading&&loadedKey===key&&report!==null
  const isLoading=loading||loadedKey!==key
  const draftChanged=draft.from!==range.from||draft.to!==range.to
  const s=ready?report.summary:null
  const series=ready?buckets(report.days):[]
  const pageCount=ready?Math.max(1,Math.ceil(report.days.length/PAGE_SIZE)):1

  return <div className="reports-page">
    <header className="page-heading report-heading">
      <div><h1>Reports &amp; Analytics</h1><p>Review clinic activity, consultations and recorded payments.</p></div>
      <button type="button" className="button secondary" disabled={isLoading} onClick={()=>{setRefresh(n=>n+1);setPage(0)}}><RefreshCw size={15}/> Refresh</button>
    </header>

    <section className="panel report-filter">
      <div className="report-filter-top">
        <div className="report-presets" role="group" aria-label="Date presets">
          {([['today','Today'],['week','Last 7 days'],['month','This month']] as const).map(([p,label])=>
            <button type="button" key={p} aria-pressed={preset===p&&!draftChanged} className={preset===p&&!draftChanged?'active':''} onClick={()=>changePreset(p)}>{label}</button>)}
        </div>
        <span className="report-range-label"><CalendarDays size={15}/>{fullDay(range.from)}{range.to!==range.from?' – '+fullDay(range.to):''}</span>
      </div>
      <form className="report-range-form" onSubmit={applyRange}>
        <label className="field">From date<input type="date" required min="1900-01-01" max="9998-12-31" value={draft.from} onChange={e=>{setDraft(r=>({...r,from:e.target.value}));setRangeError('')}}/></label>
        <label className="field">To date<input type="date" required min="1900-01-01" max="9998-12-31" value={draft.to} onChange={e=>{setDraft(r=>({...r,to:e.target.value}));setRangeError('')}}/></label>
        <button type="submit" className="button primary">Apply dates</button>
      </form>
      {rangeError&&<p className="report-error" role="alert">{rangeError}</p>}
      <div className="report-export-row">
        <span className="report-note">Date filters include both days. Appointment statuses and unpaid balances reflect the current records.</span>
        <div className="report-export">
          <label className="field">Export report<select value={exportKind} onChange={e=>setExportKind(e.target.value as ExportKind)}>
            <option value="summary">Summary</option><option value="daily">Daily activity</option><option value="doctors">Doctor-wise report</option>
            <option value="appointments">Appointment statuses</option><option value="payments">Payment methods</option>
          </select></label>
          <button type="button" className="button secondary" disabled={!ready||draftChanged} onClick={()=>{if(report&&ready&&!draftChanged)downloadReport(report,exportKind)}}><Download size={15}/> CSV</button>
        </div>
      </div>
      {draftChanged&&<p className="report-note" role="status">Apply the new dates before exporting. The current report still shows the selected period above.</p>}
    </section>

    {isLoading?<div className="panel report-state" role="status"><RefreshCw size={22}/> Loading clinic reports…</div>:
      error?<div className="panel report-state report-error" role="alert"><AlertCircle size={22}/>{error}
        <button className="button secondary" type="button" onClick={()=>setRefresh(n=>n+1)}>Try again</button></div>:
      ready&&s&&<>
        <div className="stat-grid report-stats">
          <article className="stat-card"><span className="stat-icon green"><Wallet/></span><span className="stat-label">Collected revenue</span><strong>{money(s.collectedPaise)}</strong><small>{whole.format(s.paidBills)} full payments in period</small></article>
          <article className="stat-card"><span className="stat-icon blue"><Users/></span><span className="stat-label">Queue patients</span><strong>{whole.format(s.patients)}</strong><small>{whole.format(s.tokens)} eligible tokens · distinct patients</small></article>
          <article className="stat-card"><span className="stat-icon purple"><Stethoscope/></span><span className="stat-label">Completed consultations</span><strong>{whole.format(s.consultations)}</strong><small>Completed in selected period</small></article>
          <article className="stat-card"><span className="stat-icon amber"><Receipt/></span><span className="stat-label">Outstanding now</span><strong>{money(s.outstandingPaise)}</strong><small>{whole.format(s.outstandingBills)} unpaid bills · all dates</small></article>
        </div>

        <div className="report-pair">
          <Trend data={series} metric="collectedPaise"/>
          <Trend data={series} metric="consultations"/>
        </div>

        <div className="report-pair">
          <section className="panel report-breakdown">
            <div className="panel-head"><div><h3>Payment methods</h3><p>Recorded payments in selected period</p></div><Wallet size={18}/></div>
            {report.paymentMethods.map(p=><div className="report-breakdown-row" key={p.method}>
              <div><b>{methodLabel(p.method)}</b><span>{whole.format(p.count)} {p.count===1?'payment':'payments'}</span><strong>{money(p.collectedPaise)}</strong></div>
              <div className="report-track"><span className={'report-fill '+p.method.toLowerCase()} style={{width:`${s.collectedPaise?p.collectedPaise/s.collectedPaise*100:0}%`}}/></div>
            </div>)}
            <dl className="report-bill-summary">
              <div><dt>Non-void billed in period <small>({s.issuedBills} bills)</small></dt><dd>{money(s.issuedPaise)}</dd></div>
              <div><dt>Still unpaid from period <small>({s.unpaidIssuedBills} bills)</small></dt><dd>{money(s.unpaidIssuedPaise)}</dd></div>
            </dl>
          </section>

          <section className="panel report-breakdown">
            <div className="panel-head"><div><h3>Appointments</h3><p>Scheduled dates in selected period</p></div><CalendarDays size={18}/></div>
            <div className="report-appointment-total"><strong>{whole.format(s.appointments)}</strong><span>Total appointments</span></div>
            <div className="report-status-list">
              {report.appointmentStatuses.map(a=><div className="report-status-row" key={a.status}>
                <span><i className={'report-status-dot '+a.status.toLowerCase()}/>{statusLabel(a.status)}</span>
                <span className="report-track"><span className={'report-fill '+a.status.toLowerCase()} style={{width:`${s.appointments?a.count/s.appointments*100:0}%`}}/></span>
                <b>{whole.format(a.count)}</b>
              </div>)}
            </div>
          </section>
        </div>

        <section className="panel report-table-panel">
          <div className="panel-head"><div><h3>Doctor-wise activity</h3><p>Doctors with activity in selected period, including inactive doctors with historical activity.</p></div><Stethoscope size={18}/></div>
          {report.doctors.length===0?<div className="report-empty">No doctor activity in this period.</div>:
            <div className="table-wrap"><table className="report-table">
              <thead><tr><th>Doctor</th><th>Queue tokens</th><th>Consultations</th><th>Appointments</th><th>Payments</th><th>Collected</th></tr></thead>
              <tbody>{report.doctors.map(d=><tr key={d.doctorId}>
                <td data-label="Doctor"><strong>{d.doctorName}</strong>{!d.active&&<small>Inactive</small>}</td>
                <td data-label="Queue tokens">{whole.format(d.tokens)}</td><td data-label="Consultations">{whole.format(d.consultations)}</td>
                <td data-label="Appointments">{whole.format(d.appointments)}</td><td data-label="Payments">{whole.format(d.paidBills)}</td>
                <td data-label="Collected">{money(d.collectedPaise)}</td>
              </tr>)}</tbody>
            </table></div>}
        </section>

        <section className="panel report-table-panel">
          <div className="panel-head"><div><h3>Daily activity</h3><p>Patients are distinct per day; the summary counts each patient once across the period.</p></div><ChartNoAxesCombined size={18}/></div>
          <div className="table-wrap"><table className="report-table">
            <thead><tr><th>Date</th><th>Patients</th><th>Tokens</th><th>Consultations</th><th>Appointments</th><th>Payments</th><th>Collected</th></tr></thead>
            <tbody>{report.days.slice(page*PAGE_SIZE,(page+1)*PAGE_SIZE).map(d=><tr key={d.date}>
              <td data-label="Date"><strong>{fullDay(d.date)}</strong></td><td data-label="Patients">{whole.format(d.patients)}</td>
              <td data-label="Tokens">{whole.format(d.tokens)}</td><td data-label="Consultations">{whole.format(d.consultations)}</td>
              <td data-label="Appointments">{whole.format(d.appointments)}</td><td data-label="Payments">{whole.format(d.paidBills)}</td>
              <td data-label="Collected">{money(d.collectedPaise)}</td>
            </tr>)}</tbody>
          </table></div>
          {pageCount>1&&<div className="report-pagination">
            <button type="button" className="button secondary" disabled={page===0} onClick={()=>setPage(p=>p-1)} aria-label="Previous daily activity page"><ChevronLeft size={16}/> Previous</button>
            <span>Page {page+1} of {pageCount}</span>
            <button type="button" className="button secondary" disabled={page+1>=pageCount} onClick={()=>setPage(p=>p+1)} aria-label="Next daily activity page">Next <ChevronRight size={16}/></button>
          </div>}
        </section>
        <p className="report-note report-definition">Queue patients and tokens exclude cancelled and no-show tokens; this is a queue activity measure, not a physical attendance count. Revenue is based on recorded payments, not bill issue dates. Keep server, database and clinic devices on the same local time zone.</p>
      </>}
  </div>
}
