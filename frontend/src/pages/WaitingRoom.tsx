import { useEffect, useRef, useState } from 'react'
import {
  ArrowRight, CheckCircle2, ChevronLeft, ChevronRight, Clock3, HeartPulse,
  Maximize, Megaphone, Minimize, RefreshCw, Users, WifiOff
} from 'lucide-react'

import api from '../services/api'
import { useAuth } from '../context/AuthContext'
import { useClinicProfile } from '../context/ClinicProfileContext'
import type { Doctor, Token } from '../types'
import './waiting-room.css'

const POLL_MS = 10_000
const PAGE_SIZE = 8
const ROTATE_MS = 15_000

type Snapshot = {
  clinicId: number
  called: Token[]
  queue: Token[]
  updatedAt: Date
}

type Connection = { clinicId: number; failed: boolean }
type Directory = { clinicId: number; doctors: Doctor[] }
const formatToken = (number: number) => String(number)
const time = (date: Date) => date.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit' })

export default function WaitingRoom() {
  const { user } = useAuth()
  const { profile } = useClinicProfile()
  const clinicId = user?.clinicId
  const board = useRef<HTMLDivElement>(null)
  const [snapshot, setSnapshot] = useState<Snapshot | null>(null)
  const [connection, setConnection] = useState<Connection | null>(null)
  const [directory, setDirectory] = useState<Directory | null>(null)
  const [refresh, setRefresh] = useState(0)
  const [page, setPage] = useState(0)
  const [fullscreen, setFullscreen] = useState(false)
  const [windowDisplay, setWindowDisplay] = useState(false)
  const display = fullscreen || windowDisplay

  // Keep the existing two clinic-scoped queue reads and ten-second polling.
  // Don't let overlapping or obsolete requests replace a newer snapshot.
  useEffect(() => {
    if (clinicId === undefined) return
    let disposed = false
    let request: AbortController | null = null

    async function load() {
      if (disposed || request) return
      const controller = new AbortController()
      request = controller
      try {
        const [calledResponse, queueResponse] = await Promise.all([
          api.get<Token[]>('/tokens/clinic-called', { params: { clinicId }, signal: controller.signal, timeout: 8_000 }),
          api.get<Token[]>('/tokens/clinic-queue', { params: { clinicId }, signal: controller.signal, timeout: 8_000 })
        ])
        if (disposed || controller.signal.aborted || clinicId === undefined) return
        if (!Array.isArray(calledResponse.data) || !Array.isArray(queueResponse.data)) {
          throw new Error('Invalid queue response')
        }
        setSnapshot({
          clinicId,
          called: calledResponse.data.filter(token => token.clinicId === clinicId && token.status === 'CALLED'),
          queue: queueResponse.data.filter(token => token.clinicId === clinicId && token.status === 'WAITING'),
          updatedAt: new Date()
        })
        setConnection({ clinicId, failed: false })
      } catch (error) {
        if (!disposed && !controller.signal.aborted && clinicId !== undefined) {
          console.error('Waiting room update failed:', error)
          setConnection({ clinicId, failed: true })
        }
      } finally {
        controller.abort()
        if (request === controller) request = null
      }
    }

    void load()
    const timer = window.setInterval(load, POLL_MS)
    return () => {
      disposed = true
      window.clearInterval(timer)
      request?.abort()
    }
  }, [clinicId, refresh])

  // Doctor labels are presentation-only. If this optional read fails,
  // use the doctor ID rather than blocking the queue.
  useEffect(() => {
    if (clinicId === undefined) return
    let disposed = false
    let request: AbortController | null = null

    async function loadDoctors() {
      if (disposed || request) return
      const controller = new AbortController()
      request = controller
      try {
        const response = await api.get<Doctor[]>(`/doctors/clinic/${clinicId}`, {
          signal: controller.signal, timeout: 8_000
        })
        if (!disposed && !controller.signal.aborted && clinicId !== undefined && Array.isArray(response.data)) {
          setDirectory({ clinicId, doctors: response.data.filter(doctor => doctor.clinicId === clinicId) })
        }
      } catch {
        // Token display remains available even when doctor names cannot be retrieved.
      } finally {
        controller.abort()
        if (request === controller) request = null
      }
    }

    void loadDoctors()
    const timer = window.setInterval(loadDoctors, 60_000)
    return () => {
      disposed = true
      window.clearInterval(timer)
      request?.abort()
    }
  }, [clinicId, refresh])

  const failed = connection?.clinicId === clinicId && connection?.failed === true
  const current = snapshot?.clinicId === clinicId ? snapshot : null
  const live = current !== null && !failed
  // On an update failure do not show outdated tokens as currently called.
  const called = live ? current.called : []
  const waiting = live ? current.queue : []
  const pageCount = Math.max(1, Math.ceil(waiting.length / PAGE_SIZE))
  const activePage = Math.min(page, pageCount - 1)
  const visibleQueue = waiting.slice(activePage * PAGE_SIZE, (activePage + 1) * PAGE_SIZE)
  const doctors = directory && directory.clinicId === clinicId ? directory.doctors : []
  function doctorName(id: number) {
    const doctor = doctors.find(item => item.id === id)
    return doctor?.name?.trim() || `Doctor #${id}`
  }

  useEffect(() => {
    setPage(p => Math.min(p, pageCount - 1))
  }, [pageCount])

  // Rotate the remaining waiting-token pages only in patient-facing display mode.
  // Preserve the server's order; this is not a single shared FIFO queue.
  useEffect(() => {
    if (!display || !live || pageCount <= 1) return
    const timer = window.setInterval(() => setPage(p => (p + 1) % pageCount), ROTATE_MS)
    return () => window.clearInterval(timer)
  }, [display, live, pageCount])

  useEffect(() => {
    function handleFullscreen() {
      setFullscreen(document.fullscreenElement === board.current)
    }
    function handleEscape(event: KeyboardEvent) {
      if (event.key === 'Escape') setWindowDisplay(false)
    }
    document.addEventListener('fullscreenchange', handleFullscreen)
    window.addEventListener('keydown', handleEscape)
    return () => {
      document.removeEventListener('fullscreenchange', handleFullscreen)
      window.removeEventListener('keydown', handleEscape)
    }
  }, [])

  async function toggleDisplay() {
    if (document.fullscreenElement === board.current) {
      await document.exitFullscreen().catch(() => undefined)
      return
    }
    if (windowDisplay) {
      setWindowDisplay(false)
      return
    }
    if (!board.current) return
    // A browser may disallow fullscreen; an in-window display still works.
    try {
      if (!board.current.requestFullscreen) throw new Error('Fullscreen unavailable')
      await board.current.requestFullscreen()
    } catch {
      setWindowDisplay(true)
    }
  }

  const status = failed ? 'Updates paused' : live ? 'Live queue' : 'Connecting'
  return (
    <div className="waiting-room-page">
      <header className="page-heading waiting-room-title">
        <div>
          <h1>Waiting Room</h1>
          <p>Live doctor-wise token display for patients.</p>
        </div>
        <button type="button" className="button secondary" onClick={() => void toggleDisplay()}>
          <Maximize size={16} /> Fullscreen display
        </button>
      </header>

      <div ref={board} className={`waiting-board${display ? ' waiting-board-display' : ''}${windowDisplay ? ' waiting-board-window' : ''}`}>
        <header className="waiting-board-header">
          <div className="waiting-board-brand">
            <span className="waiting-board-logo"><HeartPulse size={27} aria-hidden="true" /></span>
            <div><strong title={profile?.name}>{profile?.name || 'MediQueue'}</strong><span>WAITING ROOM</span></div>
          </div>
          <div className="waiting-board-controls">
            <div className="waiting-board-connect">
              <span className={`waiting-indicator ${failed ? 'failed' : live ? 'live' : 'connecting'}`} role="status">
                <i /> {status}
              </span>
              {current && <small><Clock3 size={13} aria-hidden="true" /> Updated {time(current.updatedAt)}</small>}
            </div>
            <button type="button" className="waiting-board-button" title="Refresh queue" aria-label="Refresh queue" onClick={() => setRefresh(n => n + 1)}>
              <RefreshCw size={19} />
            </button>
            <button type="button" className="waiting-board-button" title={display ? 'Exit display' : 'Fullscreen display'} aria-label={display ? 'Exit display' : 'Open fullscreen display'} onClick={() => void toggleDisplay()}>
              {display ? <Minimize size={21} /> : <Maximize size={21} />}
            </button>
          </div>
        </header>

        {failed && (
          <div className="waiting-board-warning" role="alert">
            <WifiOff size={20} /> <span>Live updates unavailable. Please confirm your token with reception.</span>
          </div>
        )}

        <div className="waiting-board-body">
          <section className="waiting-board-section waiting-board-current" aria-labelledby="waiting-current-title">
            <header className="waiting-section-header">
              <div><span className="waiting-section-icon"><Megaphone size={21} aria-hidden="true" /></span><h2 id="waiting-current-title">Now calling</h2></div>
              <span className="waiting-section-count">{live ? called.length : '—'} <span>calling</span></span>
            </header>
            {live && called.length > 0 ? (
              <div className={`waiting-current-grid${called.length === 1 ? ' single-token' : ''}`} aria-live="polite">
                {called.map(token => (
                  <article className="waiting-current-token" key={token.id}>
                    <span className="waiting-current-label">TOKEN NUMBER</span>
                    <strong className="waiting-current-number">#{formatToken(token.tokenNumber)}</strong>
                    <div className="waiting-current-doctor">{doctorName(token.doctorId)}</div>
                    <div className="waiting-current-action"><ArrowRight size={16} aria-hidden="true" /> Proceed to consultation</div>
                  </article>
                ))}
              </div>
            ) : (
              <div className="waiting-board-empty waiting-current-empty">
                <span className="waiting-empty-icon">{failed ? <WifiOff size={34} /> : <Megaphone size={34} />}</span>
                <h3>{failed ? 'Calls unavailable' : live ? 'No token being called' : 'Connecting to the queue'}</h3>
                <p>{failed ? 'Please wait for confirmation from reception.' : live ? 'Please remain seated until your token appears.' : 'Your live token display will appear shortly.'}</p>
              </div>
            )}
          </section>

          <section className="waiting-board-section waiting-board-next" aria-labelledby="waiting-next-title">
            <header className="waiting-section-header">
              <div><span className="waiting-section-icon next"><Users size={21} aria-hidden="true" /></span><h2 id="waiting-next-title">Up next</h2></div>
              <span className="waiting-section-count">{live ? waiting.length : '—'} <span>waiting</span></span>
            </header>
            <p className="waiting-list-note">Upcoming tokens by doctor</p>
            {live && waiting.length > 0 ? (
              <>
                <div className="waiting-next-grid">
                  {visibleQueue.map(token => (
                    <article className="waiting-next-token" key={token.id}>
                      <span className="waiting-next-label">TOKEN</span>
                      <strong>#{formatToken(token.tokenNumber)}</strong>
                      <span className="waiting-next-doctor">{doctorName(token.doctorId)}</span>
                    </article>
                  ))}
                </div>
                {pageCount > 1 && (
                  <div className="waiting-board-pagination">
                    <button type="button" className="waiting-board-button" aria-label="Previous waiting tokens" disabled={activePage === 0} onClick={() => setPage(activePage - 1)}><ChevronLeft size={21} /></button>
                    <span>{activePage * PAGE_SIZE + 1}–{Math.min((activePage + 1) * PAGE_SIZE, waiting.length)} of {waiting.length}{display && <small>Auto rotating</small>}</span>
                    <button type="button" className="waiting-board-button" aria-label="Next waiting tokens" disabled={activePage + 1 >= pageCount} onClick={() => setPage(activePage + 1)}><ChevronRight size={21} /></button>
                  </div>
                )}
              </>
            ) : (
              <div className="waiting-board-empty waiting-next-empty">
                <span className="waiting-empty-icon">{failed ? <WifiOff size={29} /> : live ? <CheckCircle2 size={29} /> : <Clock3 size={29} />}</span>
                <h3>{failed ? 'Queue unavailable' : live ? 'Queue is clear' : 'Loading waiting tokens'}</h3>
                <p>{failed ? 'Please contact reception.' : live ? 'New tokens will appear here automatically.' : 'Waiting for the latest update.'}</p>
              </div>
            )}
          </section>
        </div>

        <footer className="waiting-board-footer">
          <span><HeartPulse size={17} aria-hidden="true" /> Please keep your token ready.</span>
          <span>Updates every 10 seconds</span>
        </footer>
      </div>
    </div>
  )
}
