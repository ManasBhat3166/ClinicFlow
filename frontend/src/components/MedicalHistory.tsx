import { useEffect, useState, useRef, type FormEvent } from 'react'
import api from '../services/api'
import { fetchPrescription, PrescriptionActions, PrescriptionDocument, type Prescription } from './PrescriptionPanel'
import './prescription.css'
type History = {
  visitId: number; visitDate: string; completedAt: string; doctorName: string
  symptoms: string | null; diagnosis: string | null; legacyPrescription: string | null
  advice: string | null; prescriptionStatus: string | null
}

function RecordDetails({ record }: { record: History }) {
  const [prescription, setPrescription] = useState<Prescription | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    if (record.prescriptionStatus !== 'FINALIZED') return
    const ctrl = new AbortController()
    setLoading(true); setError('')
    fetchPrescription(record.visitId, ctrl.signal).then(p => {
      if (!ctrl.signal.aborted) {
        if (p?.status === 'FINALIZED') setPrescription(p)
        else setError('Finalized prescription not available.')
      }
    }).catch(() => { if (!ctrl.signal.aborted) setError('Unable to load prescription.') })
      .finally(() => { if (!ctrl.signal.aborted) setLoading(false) })
    return () => ctrl.abort()
  }, [record.visitId, record.prescriptionStatus])
  const notes = [
    ['Symptoms', record.symptoms], ['Diagnosis', record.diagnosis],
    ['Legacy prescription notes', record.legacyPrescription], ['Advice', record.advice]
  ]
  return <div className="rx-history-detail">
    <div className="rx-fields">
      {notes.map(([label, value]) => <div key={label}><strong>{label}</strong><p>{value || 'Not recorded'}</p></div>)}
    </div>
    {loading && <p>Loading prescription…</p>}
    {error && <p role="alert" className="rx-error">{error}</p>}
    {prescription ? <><PrescriptionDocument prescription={prescription} /><PrescriptionActions prescription={prescription} /></>
      : !record.prescriptionStatus && <p>No structured prescription for this visit.</p>}
  </div>
}
export default function MedicalHistory({ patients, activePatientId }: {
  patients: { id: number; name: string; mobile?: string | null }[]; activePatientId: string
}) {
  const [selected, setSelected] = useState('')
  const [records, setRecords] = useState<History[]>([])
  const [searched, setSearched] = useState(false)
  const [open, setOpen] = useState<number | null>(null)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const request = useRef<AbortController | null>(null)
  useEffect(() => () => request.current?.abort(), [])
  useEffect(() => {
    if (activePatientId) {
      request.current?.abort(); setLoading(false)
      setSelected(activePatientId); setRecords([]); setSearched(false); setOpen(null); setError('')
    }
  }, [activePatientId])
  async function history(e: FormEvent) {
    e.preventDefault()
    if (!selected || loading) return
    request.current?.abort()
    const ctrl = new AbortController(); request.current = ctrl
    setLoading(true); setError(''); setRecords([]); setOpen(null); setSearched(false)
    try {
      const response = await api.get<History[]>(`/prescriptions/history/${Number(selected)}`, { signal: ctrl.signal })
      if (!ctrl.signal.aborted) { setRecords(response.data || []); setSearched(true) }
    } catch { if (!ctrl.signal.aborted) setError('Unable to load medical history. Please retry.') }
    finally { if (!ctrl.signal.aborted) setLoading(false) }
  }
  return <section className="panel rx-panel">
    <div className="rx-heading"><div><h3>Patient medical history</h3><p>Your latest 100 completed visits for the selected patient.</p></div></div>
    <form onSubmit={history} className="rx-actions">
      <label className="field">Patient
        <select required disabled={loading} value={selected} onChange={e => {
          setSelected(e.target.value); setRecords([]); setSearched(false); setOpen(null); setError('')
        }}>
          <option value="">Select patient</option>
          {patients.map(p => <option key={p.id} value={p.id}>{p.name} · #{p.id}</option>)}
        </select>
      </label>
      <button className="button primary" disabled={!selected || loading}>{loading ? 'Loading…' : 'View medical history'}</button>
    </form>
    {error && <p className="rx-error" role="alert">{error}</p>}
    {searched && records.length === 0 && <p className="empty-state">No completed visits recorded by you for this patient.</p>}
    {records.map(record => <div key={record.visitId} className="rx-history">
      <button type="button" className="rx-history-toggle" onClick={() => setOpen(v => v === record.visitId ? null : record.visitId)} aria-expanded={open === record.visitId}>
        <span><strong>{record.visitDate}</strong><small>Visit #{record.visitId} · {record.doctorName}</small></span>
        <span>{record.prescriptionStatus === 'FINALIZED' ? 'Prescription available' : 'Clinical notes'} {open === record.visitId ? '−' : '+'}</span>
      </button>
      {open === record.visitId && <RecordDetails record={record} />}
    </div>)}
  </section>
}
