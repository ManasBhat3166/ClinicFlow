import { useEffect, useState, type FormEvent } from 'react'
import api from '../services/api'
import './prescription.css'

export type Medicine = {
  medicineName: string; dosage: string; frequency: string
  route: string; duration: string; instructions: string
}
export type Prescription = {
  id: number; visitId: number; status: 'DRAFT' | 'FINALIZED'; revision: number
  followUpDate: string | null; generalInstructions: string; issuedAt: string | null
  clinicName: string | null; clinicAddress: string | null; clinicPhone: string | null
  doctorName: string | null; doctorSpecialization: string | null; patientName: string | null
  medicines: Medicine[]
}
type Draft = { revision: number; followUpDate: string; generalInstructions: string; medicines: Medicine[] }

const blank = (): Medicine => ({ medicineName: '', dosage: '', frequency: '', route: '', duration: '', instructions: '' })
const initial = (): Draft => ({ revision: 0, followUpDate: '', generalInstructions: '', medicines: [] })
const fields: { key: keyof Medicine; label: string; max: number }[] = [
  { key: 'medicineName', label: 'Medicine name', max: 160 },
  { key: 'dosage', label: 'Dosage', max: 100 },
  { key: 'frequency', label: 'Frequency', max: 100 },
  { key: 'route', label: 'Route', max: 100 },
  { key: 'duration', label: 'Duration', max: 100 },
  { key: 'instructions', label: 'Medicine-specific instructions (optional)', max: 500 }
]

function errorText(error: unknown, fallback: string) {
  const err = error as { response?: { data?: { detail?: string; message?: string }; status?: number } }
  if (err.response?.status === 403 || err.response?.status === 404) return 'This record is unavailable or access is not permitted.'
  if (err.response?.status === 409) return 'This record changed or is no longer editable. Reload and try again.'
  return err.response?.data?.detail || err.response?.data?.message || fallback
}

export async function fetchPrescription(visitId: number, signal?: AbortSignal) {
  const response = await api.get<Prescription>(`/prescriptions/visits/${visitId}`, { signal })
  return response.status === 204 ? null : response.data
}

export function PrescriptionDocument({ prescription: p }: { prescription: Prescription }) {
  return (
    <div className="rx-document">
      <div className="rx-document-heading"><b>{p.clinicName}</b><span>DEMO ONLY</span></div>
      <p>{p.clinicAddress} {p.clinicPhone}</p>
      <div className="rx-details">
        <div><small>Patient</small><strong>{p.patientName}</strong></div>
        <div><small>Doctor</small><strong>{p.doctorName}</strong><small>{p.doctorSpecialization}</small></div>
        <div><small>Prescription</small><strong>#{p.id} · Visit #{p.visitId}</strong></div>
        <div><small>Issued</small><strong>{p.issuedAt}</strong></div>
      </div>
      {p.medicines.map((m, i) => <div className="rx-medicine" key={i}>
        <h4>{i + 1}. {m.medicineName}</h4>
        <p>Dosage: {m.dosage} · Frequency: {m.frequency}</p>
        <p>Route: {m.route} · Duration: {m.duration}</p>
        {m.instructions && <p>{m.instructions}</p>}
      </div>)}
      <p><b>General instructions:</b> {p.generalInstructions || 'Not specified'}</p>
      <p><b>Follow-up:</b> {p.followUpDate || 'Not specified'}</p>
      <small>Recorded by {p.doctorName}. Demo only; not a signed or validated medical prescription.</small>
    </div>
  )
}

function printPrescription(p: Prescription) {
  const win = window.open('', '_blank', 'width=900,height=750')
  if (!win) throw new Error('Allow pop-ups to print.')
  win.opener = null
  const d = win.document
  d.title = `ClinicFlow prescription #${p.id}`
  const style = d.createElement('style')
  style.textContent = '@page{size:A4;margin:18mm}body{font:15px system-ui,sans-serif;color:#182f35;max-width:780px;margin:28px auto;padding:20px}h1{color:#124f58;border-bottom:3px solid #124f58;padding-bottom:10px}h2{font-size:18px}p{white-space:pre-wrap;overflow-wrap:anywhere;margin:8px 0}section{border-top:1px solid #aaa;padding:12px 0;break-inside:avoid}button{padding:12px 18px} @media print{button{display:none}body{margin:0;padding:0}}'
  d.head.append(style)
  const line = (tag: string, value: string, parent: HTMLElement = d.body) => {
    const el = d.createElement(tag); el.textContent = value; parent.append(el); return el
  }
  line('h1', p.clinicName || 'ClinicFlow')
  line('p', [p.clinicAddress, p.clinicPhone].filter(Boolean).join(' · '))
  line('h2', 'Prescription · DEMO ONLY')
  line('p', `Patient: ${p.patientName}\nDoctor: ${p.doctorName} ${p.doctorSpecialization || ''}\nPrescription #${p.id} · Visit #${p.visitId}\nIssued: ${p.issuedAt}`)
  p.medicines.forEach((m, i) => {
    const section = d.createElement('section'); d.body.append(section)
    line('h2', `${i + 1}. ${m.medicineName}`, section)
    line('p', `Dosage: ${m.dosage}\nFrequency: ${m.frequency}\nRoute: ${m.route}\nDuration: ${m.duration}\nInstructions: ${m.instructions}`, section)
  })
  line('p', `General instructions: ${p.generalInstructions}\nFollow-up: ${p.followUpDate || 'Not specified'}`)
  line('p', 'Demo only; not a signed or validated medical prescription.')
  const button = d.createElement('button'); button.textContent = 'Print / Save as PDF'; button.onclick = () => win.print(); d.body.append(button)
}

export function PrescriptionActions({ prescription: p }: { prescription: Prescription }) {
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  async function download() {
    setBusy(true); setError('')
    try {
      const response = await api.get(`/prescriptions/visits/${p.visitId}/pdf`, { responseType: 'blob' })
      const blob = response.data as Blob
      if (!blob.type.includes('application/pdf')) throw new Error('Invalid PDF response')
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url; a.download = `prescription-${p.id}.pdf`; document.body.append(a); a.click(); a.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch {
      setError('PDF could not be downloaded. Use Print / Save as PDF, especially for non-Latin text.')
    } finally { setBusy(false) }
  }
  return <>
    <div className="rx-actions">
      <button type="button" className="button primary" disabled={busy} onClick={download}>{busy ? 'Downloading…' : 'Download PDF'}</button>
      <button type="button" className="button secondary" onClick={() => { setError(''); try { printPrescription(p) } catch { setError('Allow pop-ups to print the prescription.') } }}>Print / Save as PDF</button>
    </div>
    {error && <p role="alert" className="rx-error">{error}</p>}
  </>
}

export default function PrescriptionPanel({ visitId, onBlockingChange, disabled }: {
  visitId: number; onBlockingChange: (blocked: boolean) => void; disabled?: boolean
}) {
  const [prescription, setPrescription] = useState<Prescription | null>(null)
  const [draft, setDraft] = useState<Draft>(initial)
  const [dirty, setDirty] = useState(false)
  const [loading, setLoading] = useState(true)
  const [failed, setFailed] = useState(false)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [reload, setReload] = useState(0)
  const finalized = prescription?.status === 'FINALIZED'

  function apply(p: Prescription | null) {
    setPrescription(p)
    setDraft(p ? { revision: p.revision, followUpDate: p.followUpDate || '',
      generalInstructions: p.generalInstructions, medicines: p.medicines } : initial())
    setDirty(false)
  }

  useEffect(() => {
    const controller = new AbortController()
    setLoading(true); setFailed(false); setError(''); setMessage('')
    fetchPrescription(visitId, controller.signal)
      .then(p => { if (!controller.signal.aborted) apply(p) })
      .catch(e => { if (!controller.signal.aborted) { setFailed(true); setError(errorText(e, 'Unable to load prescription.')) } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false) })
    return () => controller.abort()
  }, [visitId, reload])

  const blocked = loading || failed || busy || dirty || prescription?.status === 'DRAFT'
  useEffect(() => { onBlockingChange(Boolean(blocked)) }, [blocked, onBlockingChange])
  useEffect(() => {
    if (!dirty) return
    const warn = (e: BeforeUnloadEvent) => { e.preventDefault(); e.returnValue = '' }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [dirty])

  function change(next: Draft) { onBlockingChange(true); setDraft(next); setDirty(true); setMessage(''); setError('') }

  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    if (busy || disabled || finalized || failed || !draft.medicines.length) return
    const button = (e.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null
    const finalize = button?.value === 'finalize'
    if (draft.medicines.some(m => fields.some(f => f.key !== 'instructions' && !m[f.key].trim()))) {
      setError('Fill in all required medicine fields.'); return
    }
    if (finalize && !window.confirm('Finalize this prescription? You cannot edit it afterward.')) return
    setBusy(true); setMessage(''); setError('')
    const body = { ...draft, followUpDate: draft.followUpDate || null }
    try {
      const url = `/prescriptions/visits/${visitId}`
      const response = finalize ? await api.post<Prescription>(url + '/finalize', body) : await api.put<Prescription>(url, body)
      apply(response.data)
      setMessage(finalize ? 'Prescription finalized.' : 'Draft saved. You can safely refresh.')
    } catch (e) { setError(errorText(e, 'Unable to save prescription.')) }
    finally { setBusy(false) }
  }

  async function discard() {
    if (busy || disabled || finalized || failed || !window.confirm('Discard this prescription draft and any unsaved changes?')) return
    setBusy(true); setError(''); setMessage('')
    try {
      if (prescription?.status === 'DRAFT')
        await api.delete(`/prescriptions/visits/${visitId}`, { params: { revision: prescription.revision } })
      apply(null); setMessage('Prescription discarded. You can complete the visit without structured medicines.')
    } catch (e) { setError(errorText(e, 'Unable to discard draft.')) }
    finally { setBusy(false) }
  }

  return <section className="panel rx-panel">
    <div className="rx-heading"><div><h3>Digital prescription</h3><p>Optional. Enter medicines yourself and finalize before completing the consultation.</p></div>
      <span className={'rx-status ' + (finalized ? 'rx-final' : '')}>{loading ? 'Loading' : finalized ? 'Finalized' : prescription ? 'Draft' : dirty ? 'Unsaved' : 'Not started'}</span>
    </div>
    {error && <div role="alert" className="rx-error">{error}</div>}
    {message && <div role="status" className="rx-success">{message}</div>}
    {loading ? <p>Loading prescription…</p> : failed ? <button className="button secondary" type="button" onClick={() => setReload(v => v + 1)}>Retry</button>
      : finalized && prescription ? <><PrescriptionDocument prescription={prescription} /><PrescriptionActions prescription={prescription} /></>
      : <form className="rx-form" onSubmit={save}>
        <fieldset disabled={busy || disabled}>
          {draft.medicines.map((medicine, index) => <div className="rx-medicine" key={index}>
            <div className="rx-heading"><h4>Medicine {index + 1}</h4><button type="button" className="rx-remove" onClick={() => change({ ...draft, medicines: draft.medicines.filter((_, i) => i !== index) })}>Remove</button></div>
            <div className="rx-fields">
              {fields.map(f => <label className="field" key={f.key}>{f.label}
                <input required={f.key !== 'instructions'} maxLength={f.max} value={medicine[f.key]} onChange={e => change({
                  ...draft, medicines: draft.medicines.map((m, i) => i === index ? { ...m, [f.key]: e.target.value } : m)
                })} /></label>)}
            </div>
          </div>)}
          <div className="rx-actions"><button type="button" className="button secondary" disabled={draft.medicines.length >= 20} onClick={() => change({ ...draft, medicines: [...draft.medicines, blank()] })}>+ Add medicine</button></div>
          {!!draft.medicines.length && <>
            <div className="rx-fields">
              <label className="field">Follow-up date (optional)<input type="date" value={draft.followUpDate} onChange={e => change({ ...draft, followUpDate: e.target.value })} /></label>
              <label className="field">General instructions (optional)<textarea maxLength={2000} rows={3} value={draft.generalInstructions} onChange={e => change({ ...draft, generalInstructions: e.target.value })} /></label>
            </div>
            <div className="rx-actions">
              <button type="submit" value="draft" className="button secondary">Save draft</button>
              <button type="submit" value="finalize" className="button primary">Finalize prescription</button>
            </div>
          </>}
          {(dirty || prescription) && <div className="rx-actions">
            <button type="button" className="rx-remove" onClick={discard}>Discard draft</button>
            <button type="button" className="button secondary" onClick={() => { if (!dirty || window.confirm('Reload and lose unsaved changes?')) setReload(v => v + 1) }}>Reload saved draft</button>
          </div>}
        </fieldset>
      </form>}
  </section>
}
