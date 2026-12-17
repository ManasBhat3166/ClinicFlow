import PrescriptionPanel from '../components/PrescriptionPanel'
import MedicalHistory from '../components/MedicalHistory'
import { useEffect, useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import api from '../services/api'
import { useAuth } from '../context/AuthContext'
import type { Visit, Patient, Doctor, Token } from '../types'

export default function Visits() {
  const { user } = useAuth()
  const navigate = useNavigate()

  const [items, setItems] = useState<Visit[]>([])
  const [patients, setPatients] = useState<Patient[]>([])
  const [tokens, setTokens] = useState<Token[]>([])

  const [patientId, setPatientId] = useState('')
  const [activePatientId, setActivePatientId] = useState('')
  const [tokenId, setTokenId] = useState('')
  const [visitId, setVisitId] = useState('')
  const [notesSaved, setNotesSaved] = useState(false)
  const [prescriptionBlocked, setPrescriptionBlocked] = useState(true)
  const [savingNotes, setSavingNotes] = useState(false)
  const [completingVisit, setCompletingVisit] = useState(false)
  const [restoringVisit, setRestoringVisit] = useState(true)
  const [notesLoadFailed, setNotesLoadFailed] = useState(false)

  const [notes, setNotes] = useState({
    symptoms: '',
    diagnosis: '',
    prescription: '',
    advice: ''
  })

  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)

  async function loadPatients() {
    try {
      const response = await api.get(
        `/patients/clinic/${user?.clinicId}`
      )

      setPatients(response.data || [])
    } catch (err: any) {
      setError(err.response?.data?.message || 'Unable to load patients.')
    }
  }

  async function loadActiveTokens() {
    if (!user || user.role !== 'DOCTOR') return

    try {
      const [queueResponse, doctorResponse] =
        await Promise.all([
          api.get('/tokens/clinic-queue', {
            params: { clinicId: user.clinicId }
          }),
          api.get(`/doctors/clinic/${user.clinicId}`)
        ])

      const doctors: Doctor[] = doctorResponse.data || []

      const doctor = doctors.find(
        d => d.userId === user.userId
      )

      const queue: Token[] = queueResponse.data || []

      setTokens(
        queue.filter(
          token =>
            token.doctorId === doctor?.id &&
            token.status === 'IN_PROGRESS'
        )
      )
    } catch (err: any) {
      setError(
        err.response?.data?.message ||
        'Unable to load active patients.'
      )
    }
  }

  async function restoreActiveVisit() {

    if (!user || user.role !== 'DOCTOR') {
      setRestoringVisit(false)
      return
    }

    setRestoringVisit(true)

    try {

      const response = await api.get('/visits/active', {
        params: {
          clinicId: user.clinicId,
          userId: user.userId
        }
      })

      const activeVisits: Visit[] = response.data || []

      if (activeVisits.length === 1) {

        const visit = activeVisits[0]

        setPrescriptionBlocked(true)
        setVisitId(String(visit.id))
        setTokenId(String(visit.tokenId))
        setPatientId(String(visit.patientId))
        setActivePatientId(String(visit.patientId))

        await loadSavedNotes(visit.id)

      } else if (activeVisits.length > 1) {

        setError('Multiple active consultations found.')

      }

    } catch (err: any) {

      setError(
        err.response?.data?.message ||
        'Unable to restore active consultation.'
      )

    } finally {

      setRestoringVisit(false)
    }
  }

  async function loadSavedNotes(id: number) {

    setNotesLoadFailed(false)

    try {

      const response = await api.get(`/visit-notes/${id}`)

      const data = response.data

      setNotes({
        symptoms: data?.symptoms || '',
        diagnosis: data?.diagnosis || '',
        prescription: data?.prescription || '',
        advice: data?.advice || ''
      })

      setNotesSaved(response.status === 200)

    } catch (err: any) {

      setNotesLoadFailed(true)

      setError(
        err.response?.data?.message ||
        'Unable to retrieve clinical notes. Refresh and retry.'
      )
    }
  }

  useEffect(() => {
    loadPatients()
    loadActiveTokens()
    restoreActiveVisit()
  }, [user?.clinicId, user?.userId])

  async function history(e: FormEvent) {
    e.preventDefault()

    setLoading(true)

    try {
      const response = await api.get(
        `/visits/patient/${patientId}`
      )

      setItems(response.data || [])
    } catch (err: any) {
      setError(err.response?.data?.message || 'Unable to load visit history.')
    } finally {
      setLoading(false)
    }
  }

  async function saveNotes(e: FormEvent) {

    e.preventDefault()

    if (!visitId || notesSaved || savingNotes || completingVisit
        || restoringVisit || notesLoadFailed) return

    setSavingNotes(true)
    setError('')

    try {

      await api.post('/visit-notes', {
        visitId: Number(visitId),
        ...notes
      })

      setNotesSaved(true)
      setError('Clinical notes saved successfully.')

    } catch (err: any) {

      setError(
        err.response?.data?.message ||
        'Unable to save clinical notes.'
      )

    } finally {

      setSavingNotes(false)
    }
  }

  async function complete(id: number) {

    if (prescriptionBlocked || completingVisit || !notesSaved || restoringVisit || notesLoadFailed
        || Number(visitId) !== id) return

    setCompletingVisit(true)
    setError('')

    try {

      const response = await api.patch(
        `/visits/${id}/complete`
      )

      setItems(previous =>
        previous.map(visit =>
          visit.id === id ? response.data : visit
        )
      )

      setPrescriptionBlocked(true)
      setVisitId('')
      setTokenId('')
      setPatientId('')
      setActivePatientId('')
      setNotesSaved(false)

      setNotes({
        symptoms: '',
        diagnosis: '',
        prescription: '',
        advice: ''
      })

      await loadActiveTokens()

      navigate('/queue')

    } catch (err: any) {

      setError(
        err.response?.data?.message ||
        'Unable to complete consultation.'
      )

    } finally {

      setCompletingVisit(false)
    }
  }

  const selectedToken = tokens.find(
    token => token.id === Number(tokenId)
  )

  const selectedPatient = patients.find(
    patient => patient.id === Number(activePatientId)
  )

  return (
    <>
      <div className="page-heading">
        <div>
          <h1>Consultations</h1>
          <p>Record clinical notes and review patient history.</p>
        </div>
      </div>

      {error && <div className="alert info">{error}</div>}

      <div className="content-grid">
        <div className="panel">
          <h3>Current consultation</h3>
          {restoringVisit ? (
            <p>Restoring consultation...</p>
          ) : !visitId ? (
            <>
              <p className="panel-subtitle">
                No active consultation. Start a consultation from Queue Management.
              </p>
              {user?.role === 'DOCTOR' && (
                <button className="button primary full" onClick={() => navigate('/queue')}>
                  Go to queue
                </button>
              )}
            </>
          ) : (
            <>
              <div className="success-block">Active consultation · Visit #{visitId}</div>
              {selectedPatient && (
                <div className="consultation-patient">
                  <h4>Patient information</h4>
                  <p><b>Name:</b> {selectedPatient.name}</p>
                  <p><b>Mobile:</b> {selectedPatient.mobile}</p>
                  <p><b>Gender:</b> {selectedPatient.gender || 'N/A'}</p>
                  <p><b>Date of birth:</b> {selectedPatient.dob || 'N/A'}</p>
                  <p><b>Address:</b> {selectedPatient.address || 'N/A'}</p>
                  <p><b>Token number:</b> {selectedToken ? `#${selectedToken.tokenNumber}` : 'Unavailable'}</p>
                  <p><b>Status:</b> {selectedToken?.status || 'IN_PROGRESS'}</p>
                </div>
              )}
            </>
          )}
        </div>

        <div className="panel">
          <h3>Clinical notes</h3>

          <form className="form-grid" onSubmit={saveNotes}>
            {visitId ? (
              <div className="success-block">
                Active consultation · Visit #{visitId}
              </div>
            ) : (
              <p className="panel-subtitle">
                Start a consultation to record clinical notes.
              </p>
            )}

            {(
              ['symptoms', 'diagnosis', 'prescription', 'advice'] as const
            ).map(key => (
              <Field key={key} label={key.toUpperCase()}>
                <textarea
                  rows={2}
                  disabled={!visitId || notesSaved || savingNotes || completingVisit || restoringVisit || notesLoadFailed}
                  value={notes[key]}
                  onChange={e =>
                    setNotes({ ...notes, [key]: e.target.value })
                  }
                />
              </Field>
            ))}

            <button
              className="button primary full"
              disabled={!visitId || notesSaved || savingNotes || completingVisit || restoringVisit || notesLoadFailed}
            >
              {savingNotes ? 'Saving notes...' : notesSaved
                ? 'Consultation notes saved'
                : 'Save consultation notes'}
            </button>
            {visitId && (
              <button
                type="button"
                className="button complete-consultation full"
                disabled={prescriptionBlocked || !notesSaved || completingVisit || restoringVisit || notesLoadFailed}
                onClick={() => {
                  if (window.confirm('Are you sure you want to complete this consultation?')) {
                    complete(Number(visitId))
                  }
                }}
              >
                {completingVisit ? 'Completing consultation...' : 'Complete consultation'}
              </button>
            )}
          </form>
        </div>
      </div>

      {user?.role === 'DOCTOR' && visitId && (
        <>
          {prescriptionBlocked && <p role="status" className="rx-error">Finish loading, finalize or discard the prescription before completing the consultation.</p>}
          <PrescriptionPanel key={visitId} visitId={Number(visitId)}
            disabled={completingVisit} onBlockingChange={setPrescriptionBlocked} />
        </>
      )}

      {user?.role === 'DOCTOR' ? (
        <MedicalHistory key={user.userId} patients={patients} activePatientId={activePatientId} />
      ) : (
      <div className="panel">
        <h3>Patient visit history</h3>

        <form className="toolbar" onSubmit={history}>
          <select
            required
            value={patientId}
            onChange={e => setPatientId(e.target.value)}
          >
            <option value="">Select patient</option>

            {patients.map(patient => (
              <option key={patient.id} value={patient.id}>
                {patient.name} · #{patient.id}
              </option>
            ))}
          </select>

          <button className="button secondary">
            View history
          </button>
        </form>

        {loading ? (
          <div className="loading">Loading visits...</div>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Visit ID</th>
                  <th>Token ID</th>
                  <th>Visit date</th>
                  <th>Status</th>
                  <th>Record state</th>
                </tr>
              </thead>

              <tbody>
                {items.map(visit => (
                  <tr key={visit.id}>
                    <td>#{visit.id}</td>
                    <td>{visit.tokenId}</td>
                    <td>{visit.visitDate}</td>
                    <td>
                      {visit.completedAt ? 'Completed' : 'In progress'}
                    </td>
                    <td>
                      {visit.completedAt ? 'Closed' : 'Active'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>

            {items.length === 0 && (
              <div className="empty-state">
                No visit history to display.
              </div>
            )}
          </div>
        )}
      </div>
      )}
    </>
  )
}

function Field({
  label,
  children
}: {
  label: string
  children: React.ReactNode
}) {
  return <label className="field">{label}{children}</label>
}