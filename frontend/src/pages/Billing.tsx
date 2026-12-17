import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Receipt, Wallet, CheckCircle2, ClipboardList, Plus, Trash2, RefreshCw,
  ChevronLeft, ChevronRight, Download, Printer, X, Search } from 'lucide-react'
import { isAxiosError } from 'axios'
import api from '../services/api'
import { useAuth } from '../context/AuthContext'
import type { Patient } from '../types'
import './billing.css'

type BillStatus = 'UNPAID'|'PAID'|'VOID'
type Method = 'CASH'|'UPI'|'CARD'
type Item = {position:number;description:string;quantity:number;unitPaise:number;lineTotalPaise:number}
type Bill = {
  id:number;visitId:number;patientId:number;patientName:string;doctorName:string
  clinicName:string;clinicAddress:string|null;clinicPhone:string|null
  consultationDate:string;issuedDate:string;createdAt:string
  subtotalPaise:number;discountPaise:number;totalPaise:number;status:BillStatus;revision:number
  paymentMethod:Method|null;paymentReference:string|null;paidAt:string|null
  voidReason:string|null;voidedAt:string|null;items:Item[]
}
type PendingVisit = {visitId:number;patientId:number;patientName:string;doctorName:string;tokenNumber:number;consultationDate:string;completedAt:string}
type Workspace = {ready:PendingVisit[];bills:Bill[]}
type ChargeDraft = {key:number;description:string;quantity:string;price:string}
const EMPTY:Workspace={ready:[],bills:[]}
const MAX_PAISE=100_000_000
const currency=new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR',minimumFractionDigits:2,maximumFractionDigits:2})
const money=(paise:number)=>currency.format(paise/100)
const billNumber=(id:number)=>`BILL-${String(id).padStart(6,'0')}`
const methodName=(method:Method|null)=>method==='CASH'?'Cash':method==='UPI'?'UPI':method==='CARD'?'Card':''
function localDate(d=new Date()) {
  const pad=(n:number)=>String(n).padStart(2,'0')
  return `${d.getFullYear()}-${pad(d.getMonth()+1)}-${pad(d.getDate())}`
}
function moveDate(date:string,days:number) {
  const d=new Date(`${date}T12:00:00`);d.setDate(d.getDate()+days);return localDate(d)
}
function niceDate(date:string) {
  return new Date(`${date}T12:00:00`).toLocaleDateString('en-IN',{day:'numeric',month:'short',year:'numeric'})
}
function niceTime(timestamp:string|null) {
  if(!timestamp) return '—'
  const date=new Date(timestamp.replace(' ','T').replace(/([+-]\d{2})$/,'$1:00'))
  return Number.isNaN(date.getTime())?timestamp:date.toLocaleString('en-IN',{day:'numeric',month:'short',year:'numeric',hour:'numeric',minute:'2-digit'})
}
function errorText(err:unknown,fallback:string) {
  if(isAxiosError<{message?:string}>(err)) {
    if(err.response?.status===403) return 'You do not have access to this billing action.'
    return err.response?.data?.message || fallback
  }
  return fallback
}
/** Convert exact decimal rupees to integer paise, not Math.round on a float. */
function paise(input:string):number|null {
  const x=input.trim()
  if(!/^\d{1,7}(?:\.\d{1,2})?$/.test(x)) return null
  const [whole,decimal='']=x.split('.')
  const amount=Number(whole)*100+Number(decimal.padEnd(2,'0'))
  return Number.isSafeInteger(amount)&&amount<=MAX_PAISE?amount:null
}
function calculate(fee:string, additional:ChargeDraft[], discount:string) {
  const consultationFeePaise=paise(fee),discountPaise=paise(discount.trim()||'0')
  if(consultationFeePaise===null||consultationFeePaise<=0) return {error:'Enter a positive consultation fee.'}
  const additionalCharges:{description:string;quantity:number;unitPaise:number}[]=[]
  let subtotal=consultationFeePaise
  for(const line of additional) {
    const unitPaise=paise(line.price), quantity=Number(line.quantity)
    if(!line.description.trim()||unitPaise===null||unitPaise<=0||!/^\d+$/.test(line.quantity)||!Number.isInteger(quantity)||quantity<1||quantity>100)
      return {error:'Enter the description, quantity (1–100) and positive price for each charge.'}
    additionalCharges.push({description:line.description.trim(),quantity,unitPaise})
    subtotal+=quantity*unitPaise
  }
  if(subtotal>MAX_PAISE) return {error:'Bill exceeds the supported limit of ₹10,00,000.'}
  if(discountPaise===null||discountPaise>=subtotal) return {error:'Discount must be a non-negative amount less than the subtotal.'}
  return {consultationFeePaise,discountPaise,additionalCharges,subtotal,total:subtotal-discountPaise}
}
function StatusBadge({status}:{status:BillStatus}) {
  return <span className={`badge billing-badge billing-${status.toLowerCase()}`}>{status==='VOID'?'Void':status==='PAID'?'Paid':'Unpaid'}</span>
}
function Document({bill}:{bill:Bill}) {
  return <div className="billing-print-document" aria-hidden="true">
    <header><h1>{bill.clinicName}</h1>{bill.clinicAddress&&<p>{bill.clinicAddress}</p>}{bill.clinicPhone&&<p>{bill.clinicPhone}</p>}</header>
    <h2>{bill.status==='PAID'?'Payment receipt':bill.status==='VOID'?'VOID BILL — NOT PAYABLE':'Clinic bill — unpaid'}</h2>
    <p><strong>{billNumber(bill.id)}</strong> · Issued {niceDate(bill.issuedDate)}</p>
    <div className="billing-print-meta"><div><strong>Patient</strong><p>{bill.patientName}</p></div><div><strong>Doctor</strong><p>{bill.doctorName}</p></div>
      <div><strong>Consultation</strong><p>{niceDate(bill.consultationDate)} · Visit #{bill.visitId}</p></div><div><strong>Status</strong><p>{bill.status}</p></div></div>
    <table><thead><tr><th>Charge</th><th>Qty</th><th>Unit price</th><th>Amount</th></tr></thead><tbody>{bill.items.map(i=><tr key={i.position}><td>{i.description}</td><td>{i.quantity}</td><td>{money(i.unitPaise)}</td><td>{money(i.lineTotalPaise)}</td></tr>)}</tbody></table>
    <dl className="billing-print-totals"><div><dt>Subtotal</dt><dd>{money(bill.subtotalPaise)}</dd></div><div><dt>Discount</dt><dd>{money(bill.discountPaise)}</dd></div><div><dt>Total</dt><dd>{money(bill.totalPaise)}</dd></div></dl>
    {bill.status==='PAID'?<p>Payment recorded: {money(bill.totalPaise)} via {methodName(bill.paymentMethod)} · {niceTime(bill.paidAt)}{bill.paymentReference&&<> · Ref: {bill.paymentReference}</>}<br/>Balance due: {money(0)}</p>:
     bill.status==='VOID'?<p><strong>Voided:</strong> {bill.voidReason} · {niceTime(bill.voidedAt)}. Do not collect payment against this bill.</p>:<p><strong>Outstanding: {money(bill.totalPaise)}</strong></p>}
    <footer>Clinic billing record · Payment details are recorded by clinic staff.</footer>
  </div>
}

export default function Billing() {
  const {user}=useAuth()
  const isOwner=user?.role==='OWNER'
  const today=localDate()
  const [mode,setMode]=useState<'daily'|'patient'>('daily')
  const [day,setDay]=useState(today)
  const [patientId,setPatientId]=useState('')
  const [patientQuery,setPatientQuery]=useState('')
  const [patients,setPatients]=useState<Patient[]>([])
  const [directoryError,setDirectoryError]=useState('')
  const [directoryLoading,setDirectoryLoading]=useState(false)
  const [directoryRefresh,setDirectoryRefresh]=useState(0)
  const [workspace,setWorkspace]=useState<Workspace>(EMPTY)
  const [loadedKey,setLoadedKey]=useState('')
  const [loading,setLoading]=useState(true)
  const [workspaceError,setWorkspaceError]=useState('')
  const [refresh,setRefresh]=useState(0)
  const [filter,setFilter]=useState('')
  const [search,setSearch]=useState('')
  const [message,setMessage]=useState('')
  const [actionError,setActionError]=useState('')
  const [busy,setBusy]=useState(false)
  const lock=useRef(false)

  const [visit,setVisit]=useState<PendingVisit|null>(null)
  const [fee,setFee]=useState('')
  const [charges,setCharges]=useState<ChargeDraft[]>([])
  const [discount,setDiscount]=useState('0')
  const nextKey=useRef(1)
  const [billId,setBillId]=useState<number|null>(null)
  const [selectedBill,setSelectedBill]=useState<Bill|null>(null)
  const [detailLoading,setDetailLoading]=useState(false)
  const [detailError,setDetailError]=useState('')
  const [detailRefresh,setDetailRefresh]=useState(0)
  const [method,setMethod]=useState<Method>('CASH')
  const [reference,setReference]=useState('')
  const [voidOpen,setVoidOpen]=useState(false)
  const [voidReason,setVoidReason]=useState('')
  const workbench=useRef<HTMLDivElement>(null)
  const key=mode==='daily'?day:`patient:${patientId}`
  const amounts=calculate(fee,charges,discount)

  useEffect(()=>{
    if(mode!=='patient'||!user) return
    const controller=new AbortController()
    setDirectoryLoading(true);setDirectoryError('')
    api.get<Patient[]>(`/patients/clinic/${user.clinicId}`,{signal:controller.signal})
      .then(({data})=>{if(!controller.signal.aborted)setPatients(data)})
      .catch((err:unknown)=>{if(!controller.signal.aborted)setDirectoryError(errorText(err,'Could not load clinic patients.'))})
      .finally(()=>{if(!controller.signal.aborted)setDirectoryLoading(false)})
    return ()=>controller.abort()
  },[mode,user,directoryRefresh])

  useEffect(()=>{
    if(!user||(mode==='patient'&&!patientId)) {setWorkspace(EMPTY);setLoadedKey(key);setLoading(false);setWorkspaceError('');return}
    const controller=new AbortController()
    setLoading(true);setWorkspaceError('')
    api.get<Workspace>('/billing/workspace',{params:{date:day,...(mode==='patient'?{patientId}: {})},signal:controller.signal})
      .then(({data})=>{if(!controller.signal.aborted){setWorkspace(data);setLoadedKey(key)}})
      .catch((err:unknown)=>{if(!controller.signal.aborted){setWorkspace(EMPTY);setWorkspaceError(errorText(err,'Could not load billing records.'));setLoadedKey(key)}})
      .finally(()=>{if(!controller.signal.aborted)setLoading(false)})
    return ()=>controller.abort()
  },[user,mode,patientId,day,key,refresh])

  useEffect(()=>{
    if(billId===null||!user) return
    const controller=new AbortController()
    setDetailLoading(true);setDetailError('')
    api.get<Bill>(`/billing/${billId}`,{signal:controller.signal})
      .then(({data})=>{if(!controller.signal.aborted)setSelectedBill(data)})
      .catch((err:unknown)=>{if(!controller.signal.aborted){setSelectedBill(null);setDetailError(errorText(err,'Could not load bill details.'))}})
      .finally(()=>{if(!controller.signal.aborted)setDetailLoading(false)})
    return ()=>controller.abort()
  },[billId,user,detailRefresh])

  function jump() {
    // The workbench is mounted after the selection state changes.
    window.requestAnimationFrame(()=>{workbench.current?.scrollIntoView({behavior:'smooth',block:'start'});workbench.current?.focus({preventScroll:true})})
  }
  function clearSelection() {
    setVisit(null);setBillId(null);setSelectedBill(null);setDetailError('');setDetailLoading(false);setVoidOpen(false);setVoidReason('');setReference('');setMethod('CASH')
  }
  function changeMode(next:'daily'|'patient') {
    if(busy)return
    clearSelection();setActionError('');setMessage('');setFilter('');setSearch('');setMode(next)
  }
  function changeDate(next:string) {
    if(!next||busy)return
    clearSelection();setActionError('');setMessage('');setDay(next)
  }
  function newBill(v:PendingVisit) {
    clearSelection();setVisit(v);setFee('');setCharges([]);setDiscount('0');setActionError('');setMessage('');jump()
  }
  function openBill(id:number) {
    clearSelection();setBillId(id);setDetailRefresh(n=>n+1);setActionError('');setMessage('');jump()
  }
  function changeCharge(key:number,field:'description'|'quantity'|'price',value:string) {
    setCharges(prev=>prev.map(c=>c.key===key?{...c,[field]:value}:c))
  }
  async function submitBill(event:FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if(!visit||lock.current)return
    const current=calculate(fee,charges,discount)
    if('error' in current && current.error){setActionError(current.error);return}
    if(current.consultationFeePaise===undefined||current.total===undefined)return
    if(!window.confirm(`Issue an unpaid bill of ${money(current.total)} for ${visit.patientName}? Issued charges cannot be edited.`))return
    lock.current=true;setBusy(true);setActionError('');setMessage('')
    try {
      const {data}=await api.post<Bill>('/billing',{visitId:visit.visitId,consultationFeePaise:current.consultationFeePaise,
        additionalCharges:current.additionalCharges,discountPaise:current.discountPaise})
      setVisit(null);setBillId(data.id);setSelectedBill(data);setDetailRefresh(n=>n+1);setFilter('');setSearch('')
      if(mode==='daily')setDay(data.issuedDate)
      setMessage(`${billNumber(data.id)} issued successfully. Payment is outstanding.`)
    } catch(err) {setActionError(errorText(err,'Could not issue bill. Refresh and try again.'))}
    finally {lock.current=false;setBusy(false);setRefresh(n=>n+1)}
  }
  async function payBill(event:FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const b=selectedBill
    if(!b||b.status!=='UNPAID'||lock.current)return
    if(!window.confirm(`Confirm ${money(b.totalPaise)} was already received via ${methodName(method)}. This records payment; it does not charge the patient.`))return
    lock.current=true;setBusy(true);setActionError('');setMessage('')
    try{
      const {data}=await api.post<Bill>(`/billing/${b.id}/pay`,{revision:b.revision,amountPaise:b.totalPaise,method,reference:method==='CASH'?'':reference.trim()})
      setSelectedBill(data);setMessage(`Payment recorded for ${billNumber(data.id)}. Receipt is available.`)
      setVoidOpen(false)
    }catch(err){setActionError(errorText(err,'Could not record payment. Refresh and check the bill status.'));setDetailRefresh(n=>n+1)}
    finally{lock.current=false;setBusy(false);setRefresh(n=>n+1)}
  }
  async function voidBill(event:FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const b=selectedBill
    if(!isOwner||!b||b.status!=='UNPAID'||!voidReason.trim()||lock.current)return
    if(!window.confirm(`Void ${billNumber(b.id)}? It will stay in history and the consultation can be billed again.`))return
    lock.current=true;setBusy(true);setActionError('');setMessage('')
    try{
      const {data}=await api.patch<Bill>(`/billing/${b.id}/void`,{revision:b.revision,reason:voidReason.trim()})
      setSelectedBill(data);setMessage(`${billNumber(data.id)} voided. The visit can be billed again.`)
      setVoidOpen(false);if(mode==='daily')setDay(data.consultationDate)
    }catch(err){setActionError(errorText(err,'Could not void the bill. Refresh and check the status.'));setDetailRefresh(n=>n+1)}
    finally{lock.current=false;setBusy(false);setRefresh(n=>n+1)}
  }
  async function downloadPdf() {
    if(!selectedBill||lock.current)return
    const b=selectedBill
    lock.current=true;setBusy(true);setActionError('')
    try {
      const {data}=await api.get<Blob>(`/billing/${b.id}/pdf`,{responseType:'blob'})
      const url=URL.createObjectURL(data);const a=document.createElement('a')
      a.href=url;a.download=`${b.status==='PAID'?'receipt':b.status==='VOID'?'void-bill':'bill'}-${b.id}.pdf`
      a.click();window.setTimeout(()=>URL.revokeObjectURL(url),3000)
    }catch(err){
      if(isAxiosError(err)&&err.response?.status===422)setActionError('This document contains characters unsupported by direct PDF export. Use Print / Save as PDF.')
      else setActionError('PDF export failed. Please retry or use Print / Save as PDF.')
    }finally{lock.current=false;setBusy(false)}
  }
  function printBill() {
    if(!selectedBill)return
    document.body.classList.add('billing-printing')
    try{window.print()}finally{document.body.classList.remove('billing-printing')}
  }
  useEffect(()=>()=>{document.body.classList.remove('billing-printing')},[])

  const waitingForPatient=mode==='patient'&&!patientId
  const data=loadedKey===key&&!loading&&!workspaceError?workspace:EMPTY
  const q=search.trim().toLowerCase()
  const visibleReady=data.ready.filter(v=>`${v.patientName} ${v.doctorName} ${v.tokenNumber} ${v.visitId}`.toLowerCase().includes(q))
  const visibleBills=data.bills.filter(b=>(!filter||b.status===filter)&&`${billNumber(b.id)} ${b.patientName} ${b.doctorName}`.toLowerCase().includes(q))
  const paid=data.bills.filter(b=>b.status==='PAID')
  const patientOptions=patients.filter(p=>String(p.id)===patientId||`${p.name} ${p.mobile??''}`.toLowerCase().includes(patientQuery.toLowerCase().trim()))
  const summary=[
    {label:'Ready to bill',value:String(data.ready.length),icon:ClipboardList,color:'blue'},
    {label:'Unpaid bills',value:String(data.bills.filter(b=>b.status==='UNPAID').length),icon:Receipt,color:'amber'},
    {label:'Paid bills',value:String(paid.length),icon:CheckCircle2,color:'green'},
    {label:'Paid bill total',value:money(paid.reduce((sum,b)=>sum+b.totalPaise,0)),icon:Wallet,color:'purple'}
  ]
  const unavailable=loading||loadedKey!==key

  return <div className="billing-page">
    <div className="page-heading billing-heading">
      <div><h1>Billing &amp; Receipts</h1><p>Issue bills for completed consultations and record payments.</p></div>
      <button type="button" className="button secondary" disabled={busy||unavailable}
        onClick={()=>{setRefresh(n=>n+1);setDetailRefresh(n=>n+1);if(mode==='patient')setDirectoryRefresh(n=>n+1)}}>
        <RefreshCw size={15} aria-hidden="true"/> Refresh
      </button>
    </div>
    <div className="panel billing-filter-panel">
      <div className="billing-filter-top">
        <div className="billing-tabs" aria-label="Billing view">
          <button type="button" className={mode==='daily'?'active':''} aria-pressed={mode==='daily'} disabled={busy} onClick={()=>changeMode('daily')}>Daily activity</button>
          <button type="button" className={mode==='patient'?'active':''} aria-pressed={mode==='patient'} disabled={busy} onClick={()=>changeMode('patient')}>Patient history</button>
        </div>
        {mode==='daily'&&<div className="billing-day-nav">
          <button type="button" className="button secondary" aria-label="Previous day" disabled={busy} onClick={()=>changeDate(moveDate(day,-1))}><ChevronLeft size={17}/></button>
          <button type="button" className="button secondary" disabled={busy||day===today} onClick={()=>changeDate(today)}>Today</button>
          <button type="button" className="button secondary" aria-label="Next day" disabled={busy} onClick={()=>changeDate(moveDate(day,1))}><ChevronRight size={17}/></button>
        </div>}
      </div>
      <div className="billing-filters">
        {mode==='daily'?<label className="field">Activity date<input aria-label="Activity date" type="date" value={day} disabled={busy} onChange={e=>changeDate(e.target.value)}/></label>:
          <><label className="field">Find patient<input aria-label="Find patient" value={patientQuery} disabled={busy||directoryLoading} onChange={e=>setPatientQuery(e.target.value)} placeholder="Name or mobile"/></label>
          <label className="field">Patient<select aria-label="Patient history" value={patientId} disabled={busy||directoryLoading} onChange={e=>{clearSelection();setActionError('');setMessage('');setPatientId(e.target.value)}}>
            <option value="">{directoryLoading?'Loading…':'Select patient'}</option>{patientOptions.map(p=><option key={p.id} value={p.id}>{p.name}{p.mobile?` · ${p.mobile}`:''}</option>)}</select></label></>}
        <label className="field">Search records<span className="billing-search"><Search size={14} aria-hidden="true"/><input aria-label="Search records" value={search} onChange={e=>setSearch(e.target.value)} placeholder="Name or bill no."/></span></label>
      </div>
      {directoryError&&mode==='patient'&&<div className="alert error" role="alert">{directoryError} <button type="button" onClick={()=>setDirectoryRefresh(n=>n+1)}>Retry</button></div>}
    </div>
    <div className="stat-grid billing-stats">{summary.map(({label,value,icon:Icon,color})=>
      <div key={label} className="stat-card"><span className={`stat-icon ${color}`}><Icon aria-hidden="true"/></span>
        <span className="stat-label">{label}</span><strong>{unavailable||workspaceError?'—':value}</strong></div>)}</div>
    {message&&<div className="alert info" role="status">{message}</div>}
    {actionError&&<div className="alert error" role="alert">{actionError}</div>}

    {(visit||billId!==null)&&<div className="panel billing-workbench" ref={workbench} tabIndex={-1}>
      <div className="panel-head billing-workbench-head"><div><h3>{visit?'Create consultation bill':selectedBill?billNumber(selectedBill.id):'Bill details'}</h3>
        <p>{visit?`${visit.patientName} · ${visit.doctorName} · Visit #${visit.visitId}`:selectedBill?`${selectedBill.patientName} · ${selectedBill.doctorName}`:''}</p></div>
        <button type="button" className="button secondary" aria-label="Close billing details" disabled={busy} onClick={()=>{clearSelection();setActionError('')}}><X size={17}/> Close</button></div>
      {visit&&<form onSubmit={submitBill} className="billing-compose">
        <div className="billing-charge-editor">
          <label className="field">Consultation fee (₹)<input aria-label="Consultation fee" autoComplete="off" inputMode="decimal" maxLength={10} required placeholder="0.00" value={fee} disabled={busy} onChange={e=>setFee(e.target.value)}/></label>
          <div className="billing-charge-heading"><h4>Additional charges</h4><button type="button" className="button secondary" disabled={busy||charges.length>=10} onClick={()=>setCharges(prev=>[...prev,{key:nextKey.current++,description:'',quantity:'1',price:''}])}><Plus size={15}/> Add charge</button></div>
          {charges.length===0&&<p className="billing-help">No additional charges.</p>}
          {charges.map((c,index)=><div className="billing-charge-row" key={c.key}>
            <label className="field">Description<input aria-label={`Charge ${index+1} description`} required maxLength={120} placeholder="e.g. Dressing" disabled={busy} value={c.description} onChange={e=>changeCharge(c.key,'description',e.target.value)}/></label>
            <label className="field">Qty<input aria-label={`Charge ${index+1} quantity`} type="number" required min={1} max={100} disabled={busy} value={c.quantity} onChange={e=>changeCharge(c.key,'quantity',e.target.value)}/></label>
            <label className="field">Unit price (₹)<input aria-label={`Charge ${index+1} unit price`} inputMode="decimal" required maxLength={10} disabled={busy} placeholder="0.00" value={c.price} onChange={e=>changeCharge(c.key,'price',e.target.value)}/></label>
            <button type="button" aria-label={`Remove charge ${index+1}`} title="Remove charge" className="button billing-danger" disabled={busy} onClick={()=>setCharges(prev=>prev.filter(i=>i.key!==c.key))}><Trash2 size={16}/></button>
          </div>)}
          <label className="field">Discount (₹)<input aria-label="Discount" inputMode="decimal" maxLength={10} value={discount} disabled={busy} onChange={e=>setDiscount(e.target.value)}/></label>
        </div>
        <div className="billing-total-box">
          <h4>Bill summary</h4>
          <dl><div><dt>Subtotal</dt><dd>{amounts.subtotal===undefined?'—':money(amounts.subtotal)}</dd></div>
            <div><dt>Discount</dt><dd>{amounts.discountPaise===undefined?'—':money(amounts.discountPaise)}</dd></div>
            <div className="billing-grand-total"><dt>Total due</dt><dd>{amounts.total===undefined?'—':money(amounts.total)}</dd></div></dl>
          {amounts.error&&fee.trim()&&<p className="billing-help billing-invalid">{amounts.error}</p>}
          <p className="billing-help">Issued charges are fixed. An owner can void an unpaid bill and issue a correction.</p>
          <button className="button primary full" type="submit" disabled={busy||amounts.total===undefined}><Receipt size={16}/> {busy?'Issuing…':'Issue unpaid bill'}</button>
        </div>
      </form>}
      {!visit&&billId!==null&&(detailLoading?<div className="loading" role="status">Loading bill…</div>:
        detailError?<div className="alert error" role="alert">{detailError} <button type="button" onClick={()=>setDetailRefresh(n=>n+1)}>Retry</button></div>:
        selectedBill&&selectedBill.id===billId&&<div className="billing-detail">
          <div className="billing-document-info">
            <div className="billing-detail-top"><div><strong>{selectedBill.clinicName}</strong><span>Consultation {niceDate(selectedBill.consultationDate)} · Issued {niceDate(selectedBill.issuedDate)}</span></div><StatusBadge status={selectedBill.status}/></div>
            <div className="billing-items">{selectedBill.items.map(i=><div key={i.position} className="billing-item">
              <div><strong>{i.description}</strong><span>{i.quantity} × {money(i.unitPaise)}</span></div><strong>{money(i.lineTotalPaise)}</strong></div>)}</div>
            <dl className="billing-detail-totals"><div><dt>Subtotal</dt><dd>{money(selectedBill.subtotalPaise)}</dd></div><div><dt>Discount</dt><dd>{money(selectedBill.discountPaise)}</dd></div>
              <div className="billing-grand-total"><dt>Total</dt><dd>{money(selectedBill.totalPaise)}</dd></div></dl>
            <div className="billing-export"><button type="button" className="button secondary" disabled={busy} onClick={downloadPdf}><Download size={15}/> {selectedBill.status==='PAID'?'Download receipt':'Download bill'}</button>
              <button type="button" className="button secondary" disabled={busy} onClick={printBill}><Printer size={15}/> Print / Save as PDF</button></div>
          </div>
          <div className="billing-total-box">
            {selectedBill.status==='PAID'?<><StatusBadge status="PAID"/><h4>Payment recorded</h4><strong className="billing-payment-value">{money(selectedBill.totalPaise)}</strong>
              <p className="billing-help">{methodName(selectedBill.paymentMethod)} · {niceTime(selectedBill.paidAt)}</p>
              {selectedBill.paymentReference&&<p className="billing-help">Ref: {selectedBill.paymentReference}</p>}<p className="billing-help">Balance due: {money(0)}</p></>:
              selectedBill.status==='VOID'?<><StatusBadge status="VOID"/><h4>Bill voided</h4><p className="billing-help">{selectedBill.voidReason}</p><p className="billing-help">{niceTime(selectedBill.voidedAt)} · No payment recorded.</p></>:
              <><h4>Record payment</h4><strong className="billing-payment-value">{money(selectedBill.totalPaise)}</strong>
                <p className="billing-help">Outstanding amount · Record a payment already received. No online charge is made.</p>
                <form className="billing-payment-form" onSubmit={payBill}>
                  <label className="field">Payment method<select aria-label="Payment method" value={method} disabled={busy} onChange={e=>{setMethod(e.target.value as Method);setReference('')}}>
                    <option value="CASH">Cash</option><option value="UPI">UPI</option><option value="CARD">Card</option></select></label>
                  {method!=='CASH'&&<label className="field">Transaction reference (optional)<input aria-label="Transaction reference" maxLength={80} disabled={busy} value={reference} onChange={e=>setReference(e.target.value)} placeholder="External reference only"/></label>}
                  <button type="submit" className="button primary full" disabled={busy}><CheckCircle2 size={16}/> Record full payment</button>
                </form>
                {isOwner&&<div className="billing-void">
                  {!voidOpen?<button type="button" className="button billing-danger full" disabled={busy} onClick={()=>setVoidOpen(true)}>Void unpaid bill</button>:
                    <form className="billing-payment-form" onSubmit={voidBill}><label className="field">Reason for voiding<textarea aria-label="Void reason" required maxLength={200} rows={2} disabled={busy} value={voidReason} onChange={e=>setVoidReason(e.target.value)} placeholder="Enter reason"/></label>
                      <button className="button billing-danger full" type="submit" disabled={busy||!voidReason.trim()}>Confirm void</button><button className="button secondary full" type="button" disabled={busy} onClick={()=>setVoidOpen(false)}>Cancel</button></form>}
                </div>}
              </>}
          </div>
        </div>)}
    </div>}

    {workspaceError?<div className="alert error" role="alert">{workspaceError} <button type="button" onClick={()=>setRefresh(n=>n+1)}>Retry</button></div>:
      waitingForPatient?<div className="panel billing-empty"><Search size={26}/><strong>Select a patient</strong><p>View billing records and unbilled consultations for that patient.</p></div>:
      unavailable?<div className="panel loading" role="status">Loading billing workspace…</div>:
      <div className="billing-lists">
        <section className="panel billing-ready"><div className="panel-head"><div><h3>Ready to bill</h3><p>{mode==='daily'?`Consultations completed on ${niceDate(day)}`:'Completed consultations without a live bill'}</p></div><span className="billing-count">{visibleReady.length}</span></div>
          {visibleReady.length===0?<div className="billing-empty"><ClipboardList size={28}/><strong>{data.ready.length?'No matching visits':'No unbilled consultations'}</strong><p>{data.ready.length?'Adjust your search.':'Complete a consultation to create its bill.'}</p></div>:
            <div className="billing-records">{visibleReady.map(v=><article className="billing-record" key={v.visitId}>
              <div className="billing-record-person"><strong>{v.patientName}</strong><span>{v.doctorName}</span><small>Visit #{v.visitId} · Token #{v.tokenNumber} · {niceDate(v.consultationDate)}</small></div>
              <button type="button" className="button primary" disabled={busy} onClick={()=>newBill(v)}><Plus size={14}/> Create bill</button>
            </article>)}</div>}
        </section>
        <section className="panel billing-record-panel"><div className="panel-head billing-record-head"><div><h3>Billing records</h3><p>{mode==='daily'?`Bills issued on ${niceDate(day)}`:'Patient billing history · all dates'}</p></div>
          <label className="field billing-status-filter">Status<select aria-label="Bill status" value={filter} onChange={e=>setFilter(e.target.value)}><option value="">All statuses</option><option value="UNPAID">Unpaid</option><option value="PAID">Paid</option><option value="VOID">Void</option></select></label></div>
          {visibleBills.length===0?<div className="billing-empty"><Receipt size={28}/><strong>{data.bills.length?'No matching bills':'No bills issued'}</strong><p>{data.bills.length?'Change the search or status filter.':'Issued bills and payment receipts will appear here.'}</p></div>:
            <div className="billing-records">{visibleBills.map(b=><article className="billing-record billing-bill-row" key={b.id}>
              <div className="billing-record-person"><strong>{b.patientName}</strong><span>{billNumber(b.id)} · {b.doctorName}</span><small>{niceDate(b.issuedDate)}{b.paymentMethod?` · ${methodName(b.paymentMethod)}`:''}</small></div>
              <div className="billing-record-amount"><strong>{money(b.totalPaise)}</strong><StatusBadge status={b.status}/></div>
              <button type="button" className="button secondary" disabled={busy} onClick={()=>openBill(b.id)}>{b.status==='PAID'?'View receipt':'View bill'}</button>
            </article>)}</div>}
        </section>
      </div>}
    {selectedBill&&selectedBill.id===billId&&!visit&&!detailLoading&&!detailError&&<Document bill={selectedBill}/>}
  </div>
}
