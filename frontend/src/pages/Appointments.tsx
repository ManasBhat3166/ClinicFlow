import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { CalendarDays, CalendarPlus, CalendarCheck, Clock, CheckCircle2,
  ChevronLeft, ChevronRight, RefreshCw, UserRound, Search, X } from 'lucide-react'
import { isAxiosError } from 'axios'
import { useAuth } from '../context/AuthContext'
import api from '../services/api'
import type { Doctor, Patient } from '../types'
import './appointments.css'

type Appointment = {
  id: number; patientId: number; doctorId: number; patientName: string; doctorName: string
  date: string; time: string; status: string; reason: string; revision: number
  tokenId: number | null; tokenNumber: number | null; tokenStatus: string | null
}
type Slots = { date: string; start: string; end: string; defaultHours: boolean; available: string[] }

function localDate(date = new Date()) {
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth()+1)}-${pad(date.getDate())}`
}
function moveDate(date: string, days: number) {
  const next = new Date(`${date}T12:00:00`)
  next.setDate(next.getDate() + days)
  return localDate(next)
}
function displayDate(date: string) {
  return new Date(`${date}T12:00:00`).toLocaleDateString('en-IN', {
    weekday: 'short', day: 'numeric', month: 'short', year: 'numeric'
  })
}
function displayTime(time: string) {
  const [h, m] = time.split(':').map(Number)
  return `${h % 12 || 12}:${String(m).padStart(2,'0')} ${h < 12 ? 'AM' : 'PM'}`
}
function errorText(err: unknown, fallback: string) {
  if (isAxiosError<{message?: string}>(err)) {
    if (err.response?.status === 403) return 'You do not have access to this operation.'
    return err.response?.data?.message || fallback
  }
  return fallback
}

const statuses = ['BOOKED','CHECKED_IN','IN_PROGRESS','COMPLETED','CANCELLED','NO_SHOW','SKIPPED']
const statusText = (status: string) => status.replace(/_/g, ' ').toLowerCase()
const activeStatuses = ['CHECKED_IN','IN_PROGRESS']

export default function Appointments() {
  const { user } = useAuth()
  const canManage = user?.role === 'OWNER' || user?.role === 'RECEPTION'
  const today = localDate()
  const [viewDate, setViewDate] = useState(today)
  const [doctorFilter, setDoctorFilter] = useState('')
  const [statusFilter, setStatusFilter] = useState('')
  const [query, setQuery] = useState('')
  const [appointments, setAppointments] = useState<Appointment[]>([])
  const [doctors, setDoctors] = useState<Doctor[]>([])
  const [patients, setPatients] = useState<Patient[]>([])
  const [listLoading, setListLoading] = useState(true)
  const [directoryLoading, setDirectoryLoading] = useState(!!canManage)
  const [listError, setListError] = useState('')
  const [directoryError, setDirectoryError] = useState('')
  const [formError, setFormError] = useState('')
  const [message, setMessage] = useState('')
  const [refresh, setRefresh] = useState(0)
  const [directoryRefresh, setDirectoryRefresh] = useState(0)
  const [busy, setBusy] = useState(false)
  const lock = useRef(false)

  const [editing, setEditing] = useState<Appointment | null>(null)
  const [bookingDate, setBookingDate] = useState(today)
  const [doctorId, setDoctorId] = useState('')
  const [patientId, setPatientId] = useState('')
  const [patientQuery, setPatientQuery] = useState('')
  const [time, setTime] = useState('')
  const [reason, setReason] = useState('')
  const [slotData, setSlotData] = useState<Slots | null>(null)
  const [slotsLoading, setSlotsLoading] = useState(false)
  const [slotsError, setSlotsError] = useState('')
  const formRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!user || !canManage) return
    const controller = new AbortController()
    setDirectoryLoading(true); setDirectoryError('')
    Promise.all([
      api.get<Doctor[]>(`/doctors/clinic/${user.clinicId}`, { signal: controller.signal }),
      api.get<Patient[]>(`/patients/clinic/${user.clinicId}`, { signal: controller.signal })
    ]).then(([d, p]) => {
      if (controller.signal.aborted) return
      setDoctors(d.data); setPatients(p.data)
    }).catch((err: unknown) => {
      if (!controller.signal.aborted) setDirectoryError(errorText(err,'Could not load doctors or patients.'))
    }).finally(() => {
      if (!controller.signal.aborted) setDirectoryLoading(false)
    })
    return () => controller.abort()
  }, [user, canManage, directoryRefresh])

  useEffect(() => {
    if (!user) return
    const controller = new AbortController()
    setListLoading(true); setListError('')
    api.get<Appointment[]>('/appointments', {
      params: { date: viewDate, ...(canManage && doctorFilter ? {doctorId: doctorFilter} : {}) },
      signal: controller.signal
    }).then(({data}) => {
      if (!controller.signal.aborted) setAppointments(data)
    }).catch((err: unknown) => {
      if (!controller.signal.aborted) { setAppointments([]); setListError(errorText(err,'Could not load appointments.')) }
    }).finally(() => {
      if (!controller.signal.aborted) setListLoading(false)
    })
    return () => controller.abort()
  }, [user, canManage, viewDate, doctorFilter, refresh])

  useEffect(() => {
    if (!canManage || !doctorId || !bookingDate || bookingDate < today) {
      setSlotData(null); setSlotsLoading(false); setSlotsError('')
      return
    }
    const controller = new AbortController()
    setSlotsLoading(true); setSlotData(null); setSlotsError(''); setTime('')
    api.get<Slots>('/appointments/slots', {
      params: { doctorId, date: bookingDate }, signal: controller.signal
    }).then(({data}) => {
      if (!controller.signal.aborted) setSlotData(data)
    }).catch((err: unknown) => {
      if (!controller.signal.aborted) setSlotsError(errorText(err,'Could not load available slots.'))
    }).finally(() => {
      if (!controller.signal.aborted) setSlotsLoading(false)
    })
    return () => controller.abort()
  }, [canManage, doctorId, bookingDate, today, refresh])

  function resetForm(newDate = today) {
    setEditing(null); setPatientId(''); setPatientQuery(''); setDoctorId('')
    setBookingDate(newDate < today ? today : newDate); setTime(''); setReason('')
    setFormError('')
  }

  function beginEdit(appt: Appointment) {
    setEditing(appt); setDoctorId(String(appt.doctorId)); setPatientId(String(appt.patientId))
    setBookingDate(appt.date < today ? today : appt.date); setReason(appt.reason); setTime('')
    setFormError(''); setMessage('')
    setRefresh(n => n+1)
    formRef.current?.scrollIntoView({behavior:'smooth',block:'start'})
    formRef.current?.focus({preventScroll:true})
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (lock.current || !canManage || !patientId || !doctorId || !time || !slotData?.available.includes(time)) return
    lock.current=true; setBusy(true); setFormError(''); setMessage('')
    try {
      const body = { date: bookingDate, time, reason: reason.trim() }
      const {data} = editing
        ? await api.patch<Appointment>(`/appointments/${editing.id}/reschedule`, {...body, revision: editing.revision})
        : await api.post<Appointment>('/appointments', {...body, doctorId:Number(doctorId), patientId:Number(patientId)})
      setViewDate(data.date); setDoctorFilter(''); setStatusFilter(''); setQuery('')
      setMessage(editing ? 'Appointment rescheduled.' : 'Appointment booked successfully.')
      resetForm(data.date)
    } catch(err) { setFormError(errorText(err,'Unable to save the appointment. Refresh available slots and retry.')) }
    finally { lock.current=false; setBusy(false); setRefresh(n=>n+1) }
  }

  async function action(appt: Appointment, kind: 'check-in'|'cancel'|'no-show') {
    if (lock.current || !canManage) return
    if (kind !== 'check-in' && !window.confirm(
      kind === 'cancel' ? `Cancel the appointment for ${appt.patientName}?` :
        `Mark the appointment for ${appt.patientName} as no-show?`)) return
    lock.current=true; setBusy(true); setMessage(''); setFormError(''); setListError('')
    try {
      const path = `/appointments/${appt.id}/${kind}`
      const body = { revision:appt.revision }
      const {data} = kind==='check-in'
        ? await api.post<Appointment>(path,body)
        : await api.patch<Appointment>(path,body)
      setMessage(kind==='check-in' ? `Checked in. Queue token #${data.tokenNumber} created.` :
        kind==='cancel' ? 'Appointment cancelled.' : 'Appointment marked as no-show.')
      if (editing?.id===appt.id) resetForm(viewDate)
    } catch(err) {
      setMessage(''); setFormError(errorText(err,'Appointment action failed. Please refresh and retry.'))
    } finally { lock.current=false; setBusy(false); setRefresh(n=>n+1) }
  }

  const daily = listLoading || listError ? [] : appointments.filter(a=>a.date===viewDate && (!canManage || !doctorFilter || String(a.doctorId)===doctorFilter))
  const visible = daily.filter(a =>
    (!statusFilter || a.status===statusFilter) &&
    `${a.patientName} ${a.doctorName} ${a.tokenNumber ?? ''}`.toLowerCase().includes(query.trim().toLowerCase()))
  const patientOptions = patients.filter(p =>
    String(p.id)===patientId || `${p.name} ${p.mobile ?? ''}`.toLowerCase().includes(patientQuery.toLowerCase().trim()))
  const summary = [
    {label:'Total appointments', count:daily.length, icon:CalendarDays, color:'blue'},
    {label:'Booked', count:daily.filter(a=>a.status==='BOOKED').length, icon:Clock, color:'amber'},
    {label:'Checked in / in progress', count:daily.filter(a=>activeStatuses.includes(a.status)).length, icon:CalendarCheck, color:'purple'},
    {label:'Completed', count:daily.filter(a=>a.status==='COMPLETED').length, icon:CheckCircle2, color:'green'}
  ]

  return (
    <div className="appointments-page">
      <div className="page-heading appt-heading">
        <div><h1>Appointments</h1><p>{canManage ? 'Schedule visits and check patients into the OPD queue.' : 'View your scheduled and checked-in patients.'}</p></div>
        <div className="appt-heading-actions">
          {canManage && <button type="button" className="button primary appt-jump" disabled={busy} onClick={()=>{
            resetForm(viewDate); formRef.current?.scrollIntoView({behavior:'smooth',block:'start'}); formRef.current?.focus({preventScroll:true})
          }}><CalendarPlus size={16} aria-hidden="true"/> New appointment</button>}
          <button type="button" className="button secondary" disabled={busy || listLoading}
            onClick={()=>{setRefresh(n=>n+1); if(canManage) setDirectoryRefresh(n=>n+1)}}>
            <RefreshCw size={15} aria-hidden="true"/> Refresh
          </button>
        </div>
      </div>
      <div className="stat-grid appt-summary" aria-label="Appointment summary">
        {summary.map(({label,count,icon:Icon,color})=><div className="stat-card" key={label}>
          <span className={`stat-icon ${color}`}><Icon aria-hidden="true"/></span>
          <span className="stat-label">{label}</span><strong>{listLoading ? '–' : listError ? '–' : count}</strong>
        </div>)}
      </div>
      {message && <div role="status" className="alert info appt-message">{message}{message.includes('Queue token') && <> <Link to="/queue">Open queue</Link></>}</div>}
      {formError && <div role="alert" className="alert error">{formError}</div>}
      <div className={`appt-workspace ${canManage ? '' : 'read-only'}`}>
        {canManage && <div className="panel appt-form" ref={formRef} tabIndex={-1}>
          <div className="panel-head">
            <div><h3>{editing ? 'Reschedule appointment' : 'Book appointment'}</h3>
            <p>{editing ? 'Choose a new date and available time.' : 'Select a patient and an available appointment slot.'}</p></div>
            <span className="appt-form-icon"><CalendarPlus size={19} aria-hidden="true"/></span>
          </div>
          {directoryError && <div className="alert error" role="alert">{directoryError} <button type="button" onClick={()=>setDirectoryRefresh(n=>n+1)}>Retry</button></div>}
          <form className="appt-fields" onSubmit={submit}>
            {editing ? <div className="appt-edit-context"><strong>{editing.patientName}</strong><span>{editing.doctorName} · {displayDate(editing.date)}, {displayTime(editing.time)}</span></div> : <>
              <label className="field">Search patient
                <span className="appt-search"><Search size={15} aria-hidden="true"/>
                  <input value={patientQuery} onChange={e=>setPatientQuery(e.target.value)}
                    placeholder="Name or mobile" disabled={directoryLoading || busy}/>
                </span>
              </label>
              <label className="field">Patient <select aria-label="Patient" required value={patientId} onChange={e=>setPatientId(e.target.value)} disabled={directoryLoading || busy}>
                <option value="">{directoryLoading?'Loading patients…':'Select patient'}</option>
                {patientOptions.map(p=><option key={p.id} value={p.id}>{p.name}{p.mobile ? ` · ${p.mobile}` : ''}</option>)}
              </select></label>
              {!directoryLoading && patients.length===0 && !directoryError && <p className="appt-help">No registered patients.</p>}
              <Link className="appt-register" to="/patients"><UserRound size={14} aria-hidden="true"/> Register a new patient</Link>
              <label className="field">Doctor <select aria-label="Booking doctor" required value={doctorId} disabled={directoryLoading || busy}
                onChange={e=>{setDoctorId(e.target.value);setTime('');setSlotData(null)}}>
                <option value="">Select doctor</option>
                {doctors.filter(d=>d.active).map(d=><option value={d.id} key={d.id}>{d.name}{d.specialization ? ` · ${d.specialization}` : ''}</option>)}
              </select></label>
            </>}
            <label className="field">Appointment date <input required type="date" min={today} value={bookingDate} disabled={busy}
              onChange={e=>{setBookingDate(e.target.value);setTime('');setSlotData(null)}}/></label>
            <label className="field">Available time <select aria-label="Available time" required value={time}
              disabled={!slotData || slotsLoading || busy || !slotData.available.length} onChange={e=>setTime(e.target.value)}>
              <option value="">{slotsLoading?'Loading slots…':!doctorId?'Select doctor first':slotData?.available.length===0?'No available slots':'Choose time'}</option>
              {(slotData?.available ?? []).map(t=><option key={t} value={t}>{displayTime(t)}</option>)}
            </select></label>
            {slotsError && <div role="alert" className="alert error">{slotsError} <button type="button" onClick={()=>setRefresh(n=>n+1)}>Retry</button></div>}
            {slotData && <p className="appt-help">15-minute slots · {displayTime(slotData.start)} – {displayTime(slotData.end)}{slotData.defaultHours?' (default OPD hours)':''}{slotData.available.length===0?' · No slots remaining. Choose another day.':''}</p>}
            <label className="field">Booking note (optional)
              <textarea rows={2} maxLength={200} value={reason} disabled={busy} onChange={e=>setReason(e.target.value)} placeholder="e.g. Follow-up visit"/>
            </label>
            <button className="button primary full" type="submit" disabled={busy || directoryLoading || !!directoryError || slotsLoading || !time || !patientId || !doctorId}>
              <CalendarCheck size={16} aria-hidden="true"/>{busy?'Saving…':editing?'Save new appointment time':'Book appointment'}
            </button>
            {editing && <button type="button" className="button secondary full" disabled={busy} onClick={()=>resetForm(viewDate)}>
              <X size={15} aria-hidden="true"/> Cancel editing
            </button>}
          </form>
        </div>}
        <div className="panel appt-list">
          <div className="panel-head appt-list-head">
            <div><h3>Daily schedule</h3><p>{displayDate(viewDate)}</p></div>
            <div className="appt-day-nav">
              <button className="button secondary" aria-label="Previous day" title="Previous day" type="button" disabled={busy} onClick={()=>setViewDate(moveDate(viewDate,-1))}><ChevronLeft size={17}/></button>
              <button className="button secondary" type="button" disabled={busy || viewDate===today} onClick={()=>setViewDate(today)}>Today</button>
              <button className="button secondary" aria-label="Next day" title="Next day" type="button" disabled={busy} onClick={()=>setViewDate(moveDate(viewDate,1))}><ChevronRight size={17}/></button>
            </div>
          </div>
          <div className="appt-filters">
            <label className="field">Schedule date<input type="date" value={viewDate} disabled={busy} onChange={e=>{if(e.target.value) setViewDate(e.target.value)}}/></label>
            {canManage && <label className="field">Doctor<select aria-label="Filter doctor" value={doctorFilter} disabled={busy} onChange={e=>setDoctorFilter(e.target.value)}><option value="">All doctors</option>{doctors.map(d=><option key={d.id} value={d.id}>{d.name}</option>)}</select></label>}
            <label className="field">Status<select aria-label="Filter status" value={statusFilter} onChange={e=>setStatusFilter(e.target.value)}><option value="">All statuses</option>{statuses.map(s=><option key={s} value={s}>{statusText(s)}</option>)}</select></label>
            <label className="field">Search <input value={query} onChange={e=>setQuery(e.target.value)} placeholder="Patient or doctor"/></label>
          </div>
          {listError ? <div className="alert error" role="alert">{listError} <button type="button" onClick={()=>setRefresh(n=>n+1)}>Retry</button></div> : listLoading ? <div className="loading" role="status">Loading appointments…</div> : visible.length===0 ?
            <div className="appt-empty"><CalendarDays size={31} aria-hidden="true"/><strong>{daily.length ? 'No matching appointments' : 'No appointments scheduled'}</strong><p>{daily.length?'Change your filters to see other appointments.':canManage?'Book an appointment for this date or choose another day.':'Choose another date to view your schedule.'}</p></div> :
            <div className="appt-rows">
              {visible.map(a=><article className="appt-row" key={a.id}>
                <div className="appt-time"><Clock size={15} aria-hidden="true"/><strong>{displayTime(a.time)}</strong></div>
                <div className="appt-person"><strong>{a.patientName}</strong><span>{a.doctorName}</span>{a.reason && <small>{a.reason}</small>}</div>
                <div className="appt-status"><span className={`badge appt-badge ${a.status.toLowerCase()}`}>{statusText(a.status)}</span>{a.tokenNumber!=null && <Link className="appt-token" to="/queue">Token #{a.tokenNumber}</Link>}</div>
                {canManage && a.status==='BOOKED' && <div className="appt-actions">
                  <button type="button" className="button primary" disabled={busy || a.date!==today} onClick={()=>action(a,'check-in')} title={a.date!==today?'Available on the appointment date':'Generate queue token'}>Check in</button>
                  <button type="button" className="button secondary" disabled={busy} onClick={()=>beginEdit(a)}>Reschedule</button>
                  <button type="button" className="button appt-danger" disabled={busy} onClick={()=>action(a,'cancel')}>Cancel</button>
                  {new Date(`${a.date}T${a.time}`) < new Date() && <button type="button" className="button ghost" disabled={busy} onClick={()=>action(a,'no-show')}>No-show</button>}
                </div>}
              </article>)}
            </div>}
        </div>
      </div>
    </div>
  )
}
