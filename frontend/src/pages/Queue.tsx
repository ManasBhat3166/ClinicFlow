import { useEffect, useState, useRef, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { Plus, RefreshCw, PhoneCall } from 'lucide-react'

import api from '../services/api'
import { useAuth } from '../context/AuthContext'
import type { Doctor, Patient, Token } from '../types'

export default function Queue() {

  const { user } = useAuth()
  const navigate = useNavigate()

  const [tokens, setTokens] = useState<Token[]>([])
  const [doctors, setDoctors] = useState<Doctor[]>([])
  const [patients, setPatients] = useState<Patient[]>([])

  const [doctorId, setDoctorId] = useState('')
  const [patientId, setPatientId] = useState('')
  const [source, setSource] = useState('WALK_IN')

  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)

  const actionLock = useRef(false)
  const loadingLock = useRef(false)

  const isDoctor = user?.role === 'DOCTOR'
  const isReception = user?.role === 'RECEPTION'
  const canGenerate = isReception || user?.role === 'OWNER'

  const ownDoctor = doctors.find(
    doctor => doctor.userId === user?.userId
  )

  const visibleTokens = isDoctor
    ? tokens.filter(token => token.doctorId === ownDoctor?.id)
    : tokens

  const hasCurrentPatient = visibleTokens.some(
    token => ['CALLED', 'IN_PROGRESS'].includes(token.status)
  )

  async function load(silent = false) {

    if (!user || loadingLock.current) return

    loadingLock.current = true

    if (!silent) setLoading(true)

    try {

      const [queueResponse, doctorResponse, patientResponse] =
        await Promise.all([
          api.get('/tokens/clinic-queue', {
            params: { clinicId: user.clinicId }
          }),
          api.get(`/doctors/clinic/${user.clinicId}`),
          api.get(`/patients/clinic/${user.clinicId}`)
        ])

      const doctorList: Doctor[] = doctorResponse.data || []

      setTokens(queueResponse.data || [])
      setDoctors(doctorList)
      setPatients(patientResponse.data || [])

      if (user.role === 'DOCTOR') {

        const doctor = doctorList.find(
          d => d.userId === user.userId
        )

        setDoctorId(doctor ? String(doctor.id) : '')

      } else {

        setDoctorId(previous =>
          previous || String(
            doctorList.find(d => d.active)?.id || ''
          )
        )
      }

      if (!silent) setError('')

    } catch (err: any) {

      setError(
        err.response?.data?.message ||
        'Unable to load queue.'
      )

    } finally {

      loadingLock.current = false

      if (!silent) setLoading(false)
    }
  }

  useEffect(() => {

    load()

    const interval = window.setInterval(() => {

      if (!document.hidden && !actionLock.current) {
        load(true)
      }

    }, 5000)

    return () => window.clearInterval(interval)

  }, [user?.clinicId, user?.userId])

  async function runAction(action: () => Promise<void>) {

    if (actionLock.current) return

    actionLock.current = true
    setBusy(true)
    setError('')
    setMessage('')

    try {

      await action()

    } catch (err: any) {

      setError(
        err.response?.data?.message ||
        'Operation failed. Please try again.'
      )

    } finally {

      actionLock.current = false
      setBusy(false)
    }
  }

  async function generate(e: FormEvent) {

    e.preventDefault()

    await runAction(async () => {

      await api.post('/tokens', {
        clinicId: user?.clinicId,
        patientId: Number(patientId),
        doctorId: Number(doctorId),
        source
      })

      setPatientId('')
      await load(true)
    })
  }

  async function callNext() {

    setMessage('')
    setError('')

    const waitingPatients = visibleTokens.filter(
      token => token.status === 'WAITING'
    )

    if (waitingPatients.length === 0) {
      setMessage('No patients are currently waiting in your queue.')
      return
    }

    await runAction(async () => {

      await api.post('/tokens/call-next', null, {
        params: {
          clinicId: user?.clinicId,
          doctorId: ownDoctor?.id
        }
      })

      await load(true)
    })
  }

  async function startConsultation(tokenId: number) {

    await runAction(async () => {

      await api.post('/visits/start', {
        tokenId
      })

      navigate('/visits')
    })
  }

  async function resumeConsultation(tokenId: number) {

    await runAction(async () => {

      const response = await api.get('/visits/active', {
        params: {
          clinicId: user?.clinicId,
          userId: user?.userId
        }
      })

      const activeVisits = response.data || []

      if (activeVisits.some(
        (visit: { tokenId: number }) => visit.tokenId === tokenId
      )) {

        navigate('/visits')

      } else {

        // Recovery for older IN_PROGRESS tokens without a visit
        await api.post('/visits/start', { tokenId })

        navigate('/visits')
      }
    })
  }

  async function changeStatus(id: number, status: string) {

    await runAction(async () => {

      await api.patch(`/tokens/${id}/status`, null, {
        params: { status }
      })

      await load(true)
    })
  }

  return (
    <>
      <div className="page-heading">

        <div>
          <h1>Queue management</h1>
          <p>Manage today's patient flow. Auto-refresh every 5 seconds.</p>
        </div>

        <button
          className="button secondary"
          disabled={busy || loading}
          onClick={() => load()}
        >
          <RefreshCw size={16} /> Refresh
        </button>

      </div>

      {error && <div className="alert error">{error}</div>}
      {message && (
        <div className="alert info">
          {message}
        </div>
      )}

      <div className="content-grid queue-grid">

        {canGenerate && (
          <div className="panel">

            <div className="panel-head">
              <div>
                <h3>Generate a token</h3>
                <p>Create a walk-in or online booking token.</p>
              </div>
              <Plus />
            </div>

            <form className="form-grid" onSubmit={generate}>

              <Field label="Patient">
                <select
                  required
                  value={patientId}
                  onChange={e => setPatientId(e.target.value)}
                >
                  <option value="">Select patient</option>

                  {patients.map(patient => (
                    <option key={patient.id} value={patient.id}>
                      {patient.name} · {patient.mobile}
                    </option>
                  ))}
                </select>
              </Field>

              <Field label="Doctor">
                <select
                  required
                  value={doctorId}
                  onChange={e => setDoctorId(e.target.value)}
                >
                  <option value="">Select doctor</option>

                  {doctors.filter(d => d.active).map(doctor => (
                    <option key={doctor.id} value={doctor.id}>
                      {doctor.name}
                    </option>
                  ))}
                </select>
              </Field>

              <Field label="Booking source">
                <select
                  value={source}
                  onChange={e => setSource(e.target.value)}
                >
                  <option value="WALK_IN">Walk-in</option>
                  <option value="ONLINE">Online</option>
                </select>
              </Field>

              <button
                className="button primary full"
                disabled={busy}
              >
                Generate token
              </button>

            </form>
          </div>
        )}

        {isDoctor && (
          <div className="panel call-panel">

            <span className="stat-icon purple">
              <PhoneCall />
            </span>

            <h3>Call next patient</h3>

            <p>{ownDoctor?.name || 'Doctor profile unavailable'}</p>

            <button
              className="button primary full"
              disabled={
                busy ||
                loading ||
                !ownDoctor?.active ||
                hasCurrentPatient
              }
              onClick={callNext}
            >
              Call next patient
            </button>

            {hasCurrentPatient && (
              <small className="muted">
                Resolve the current patient before calling another.
              </small>
            )}

          </div>
        )}

      </div>

      <div className="panel">

        <div className="panel-head">
          <div>
            <h3>{isDoctor ? 'My queue' : "Today's queue"}</h3>
            <p>{visibleTokens.length} tokens generated</p>
          </div>
        </div>

        {loading ? (
          <div className="loading">Loading queue...</div>
        ) : (
          <div className="table-wrap">

            <table>
              <thead>
                <tr>
                  <th>Token</th>
                  <th>Patient</th>
                  <th>Doctor</th>
                  <th>Source</th>
                  <th>Status</th>
                  <th>Actions</th>
                </tr>
              </thead>

              <tbody>

                {visibleTokens.map(token => (
                  <tr key={token.id}>

                    <td><b>#{token.tokenNumber}</b></td>

                    <td>
                      {patients.find(p => p.id === token.patientId)?.name
                        || `Patient #${token.patientId}`}
                    </td>

                    <td>
                      {doctors.find(d => d.id === token.doctorId)?.name
                        || `Doctor #${token.doctorId}`}
                    </td>

                    <td>{token.source}</td>

                    <td>
                      <span className={`badge ${token.status.toLowerCase()}`}>
                        {token.status}
                      </span>
                    </td>

                    <td>
                      <div className="table-actions">

                        {token.status === 'CALLED' && isDoctor && (
                          <button
                            disabled={busy}
                            onClick={() => startConsultation(token.id)}
                          >
                            Start consultation
                          </button>
                        )}

                        {token.status === 'IN_PROGRESS' && isDoctor && (
                          <button
                            disabled={busy}
                            onClick={() => resumeConsultation(token.id)}
                          >
                            Resume consultation
                          </button>
                        )}

                        {['WAITING', 'CALLED'].includes(token.status)
                          && (isDoctor || isReception) && (
                            <button
                              disabled={busy}
                              onClick={() => changeStatus(token.id, 'SKIPPED')}
                            >
                              Skip
                            </button>
                          )}

                        {token.status === 'CALLED' && isDoctor && (
                          <button
                            disabled={busy}
                            onClick={() => changeStatus(token.id, 'NO_SHOW')}
                          >
                            No show
                          </button>
                        )}

                        {token.status === 'WAITING' && isReception && (
                          <button
                            disabled={busy}
                            onClick={() => changeStatus(token.id, 'CANCELLED')}
                          >
                            Cancel
                          </button>
                        )}

                      </div>
                    </td>

                  </tr>
                ))}

              </tbody>
            </table>

            {visibleTokens.length === 0 && (
              <div className="empty-state">
                No tokens generated today.
              </div>
            )}

          </div>
        )}

      </div>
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
