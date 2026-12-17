import { useEffect, useRef, useState, type FormEvent } from 'react'
import { Link } from 'react-router-dom'
import { UserCog, Users, ShieldCheck, UserPlus, RefreshCw, KeyRound, Search, X } from 'lucide-react'
import { isAxiosError } from 'axios'
import api from '../services/api'
import { useAuth } from '../context/AuthContext'
import './staff.css'

type StaffMember = {id:number;name:string;mobile:string;role:'DOCTOR'|'RECEPTION';active:boolean}
type AccountEvent = {id:number;actorName:string;targetName:string;action:string;createdAt:string}
type Directory = {staff:StaffMember[];events:AccountEvent[]}
type Action = {kind:'create'} | {kind:'own'} | {kind:'status';member:StaffMember} | {kind:'reset';member:StaffMember}
const roleName = (role:string) => role==='DOCTOR'?'Doctor':'Receptionist'
const actionName = (action:string) => ({CREATED:'Account created',ACTIVATED:'Account activated',DEACTIVATED:'Account deactivated',
  PASSWORD_RESET:'Password reset',PASSWORD_CHANGED:'Owner password changed'}[action]??action)
const errorText = (e:unknown) => isAxiosError(e)&&typeof e.response?.data?.message==='string'
  ? e.response.data.message : 'Unable to complete the request. Check your connection and try again.'

export default function Staff() {
  const {user,logout}=useAuth()
  const [data,setData]=useState<Directory|null>(null)
  const [loading,setLoading]=useState(true)
  const [loadError,setLoadError]=useState('')
  const [notice,setNotice]=useState('')
  const [search,setSearch]=useState('')
  const [role,setRole]=useState('ALL')
  const [status,setStatus]=useState('ALL')
  const [action,setAction]=useState<Action|null>(null)
  const editorRef=useRef<HTMLElement>(null)
  useEffect(()=>{if(action)editorRef.current?.scrollIntoView({block:'start'})},[action])
  const [name,setName]=useState('')
  const [mobile,setMobile]=useState('')
  const [password,setPassword]=useState('')
  const [confirm,setConfirm]=useState('')
  const [current,setCurrent]=useState('')
  const [busy,setBusy]=useState(false)
  const [error,setError]=useState('')
  async function load(signal?:AbortSignal) {
    setLoading(true);setLoadError('')
    try {const {data:result}=await api.get<Directory>('/staff',{signal});if(!signal?.aborted)setData(result)}
    catch(e){if(!signal?.aborted){setData(null);setLoadError(errorText(e))}}
    finally{if(!signal?.aborted)setLoading(false)}
  }
  useEffect(()=>{const controller=new AbortController();void load(controller.signal);return()=>controller.abort()},[user?.userId])
  function clearSecrets(){setPassword('');setConfirm('');setCurrent('')}
  function open(next:Action|null) {
    setAction(next);setName('');setMobile('');clearSecrets();setError('');setNotice('')
  }
  async function submit(e:FormEvent) {
    e.preventDefault()
    if(!action||busy)return
    setError('')
    if(action.kind!=='status'){
      if([...password].length<15||new TextEncoder().encode(password).length>72||!password.trim()||password.includes('\u0000')){
        setError('Use at least 15 characters and no more than 72 UTF-8 bytes.');return
      }
      if(password!==confirm){setError('The new passwords do not match.');return}
    }
    setBusy(true)
    try{
      if(action.kind==='create'){
        await api.post('/staff',{name:name.trim(),mobile:mobile.trim(),password,ownerPassword:current})
        setNotice('Receptionist account created.')
      }else if(action.kind==='reset'){
        await api.post('/staff/'+action.member.id+'/password',{password,ownerPassword:current})
        setNotice('Password reset. Previous sessions are no longer valid.')
      }else if(action.kind==='status'){
        await api.patch('/staff/'+action.member.id+'/status',{active:!action.member.active,ownerPassword:current})
        setNotice(action.member.active?'Account deactivated. Previous sessions are no longer valid.':'Account activated.')
      }else{
        await api.post('/staff/my-password',{currentPassword:current,newPassword:password})
        clearSecrets();window.alert('Password changed. Sign in again with your new password.');logout();return
      }
      setAction(null);setName('');setMobile('');await load()
    }catch(e){setError(errorText(e))}
    finally{clearSecrets();setBusy(false)}
  }
  const staff=data?.staff??[]
  const visible=staff.filter(s=>(role==='ALL'||s.role===role)&&(status==='ALL'||s.active===(status==='ACTIVE'))&&
    (s.name.toLowerCase().includes(search.trim().toLowerCase())||s.mobile.includes(search.trim())))
  const active=staff.filter(s=>s.active).length
  const title=action?.kind==='create'?'Add receptionist':action?.kind==='own'?'Change your password':
    action?.kind==='reset'?'Reset staff password':action?.kind==='status'?(action.member.active?'Deactivate account':'Activate account'):''
  return <div className="staff-page">
    <div className="page-heading"><div><h1>Staff &amp; access</h1><p>Manage clinic accounts and access from one place.</p></div>
      <div className="staff-actions"><button className="button secondary" disabled={busy} onClick={()=>open({kind:'own'})}><KeyRound size={17}/> My password</button>
      <button className="button primary" disabled={busy} onClick={()=>open({kind:'create'})}><UserPlus size={18}/> Add receptionist</button></div>
    </div>
    {notice&&<p className="staff-success" role="status">{notice}</p>}
    <div className="staff-stats">
      <div className="panel staff-stat"><span className="staff-stat-icon"><Users size={22}/></span><div><small>Staff accounts</small><strong>{data?staff.length:'—'}</strong></div></div>
      <div className="panel staff-stat"><span className="staff-stat-icon"><ShieldCheck size={22}/></span><div><small>Active accounts</small><strong>{data?active:'—'}</strong></div></div>
      <div className="panel staff-stat"><span className="staff-stat-icon"><UserCog size={22}/></span><div><small>Inactive accounts</small><strong>{data?staff.length-active:'—'}</strong></div></div>
    </div>
    {action&&<section ref={editorRef} className="panel staff-editor" aria-label={title}>
      <div className="panel-head"><div><h3>{title}</h3><p>{'member' in action?action.member.name+' · '+roleName(action.member.role):action.kind==='own'?'Changing your password signs out all your sessions.':'Create a login for the reception desk.'}</p></div>
        <button className="button ghost" aria-label="Close account form" disabled={busy} onClick={()=>open(null)}><X size={19}/></button></div>
      <form onSubmit={submit} className="staff-form">
        {action.kind==='create'&&<><label className="field">Full name<input required maxLength={120} value={name} onChange={e=>setName(e.target.value)} autoComplete="off"/></label>
          <label className="field">Mobile number<input required pattern="[0-9]{10,15}" inputMode="numeric" maxLength={15} value={mobile} onChange={e=>setMobile(e.target.value)} autoComplete="off"/></label></>}
        {action.kind!=='status'&&<><label className="field">New password<input required type="password" autoComplete="new-password" maxLength={72} value={password} onChange={e=>setPassword(e.target.value)}/><small>At least 15 characters; maximum 72 UTF-8 bytes.</small></label>
          <label className="field">Confirm new password<input required type="password" autoComplete="new-password" maxLength={72} value={confirm} onChange={e=>setConfirm(e.target.value)}/></label></>}
        <label className="field">{action.kind==='own'?'Current password':'Current owner password'}<input required type="password" maxLength={256} autoComplete="current-password" value={current} onChange={e=>setCurrent(e.target.value)}/></label>
        {action.kind==='status'&&action.member.active&&<p className="staff-warning">This receptionist will no longer be able to sign in or use an existing session. Their past records are retained.</p>}
        {error&&<p role="alert" className="staff-error">{error}</p>}
        <div className="staff-actions staff-form-actions"><button className="button secondary" type="button" disabled={busy} onClick={()=>open(null)}>Cancel</button><button className="button primary" disabled={busy} type="submit">{busy?'Saving…':title}</button></div>
      </form>
    </section>}
    <section className="panel">
      <div className="panel-head"><div><h3>Staff directory</h3><p>Manage doctor passwords here and doctor availability on the <Link to="/doctors">Doctors page</Link>.</p></div>
        <button className="button secondary" disabled={loading||busy} onClick={()=>void load()}><RefreshCw size={16}/> Refresh</button></div>
      <div className="staff-filters">
        <label className="field">Search staff<div className="staff-search"><Search size={17}/><input placeholder="Name or mobile" value={search} onChange={e=>setSearch(e.target.value)}/></div></label>
        <label className="field">Role<select value={role} onChange={e=>setRole(e.target.value)}><option value="ALL">All roles</option><option value="RECEPTION">Receptionists</option><option value="DOCTOR">Doctors</option></select></label>
        <label className="field">Status<select value={status} onChange={e=>setStatus(e.target.value)}><option value="ALL">All statuses</option><option value="ACTIVE">Active</option><option value="INACTIVE">Inactive</option></select></label>
      </div>
      {loading?<p role="status" className="staff-empty">Loading staff…</p>:loadError?<p role="alert" className="staff-error">{loadError}</p>:visible.length===0?<p className="staff-empty">No staff accounts match your filters.</p>:
        <div className="staff-table"><table><thead><tr><th>Staff member</th><th>Role</th><th>Status</th><th>Actions</th></tr></thead>
          <tbody>{visible.map(member=><tr key={member.id}><td data-label="Staff member"><div className="staff-person"><span className="staff-avatar">{member.name.slice(0,1).toUpperCase()}</span><div><strong>{member.name}</strong><small>{member.mobile}</small></div></div></td>
            <td data-label="Role">{roleName(member.role)}</td><td data-label="Status"><span className={'staff-badge '+(member.active?'is-active':'is-inactive')}>{member.active?'Active':'Inactive'}</span></td>
            <td data-label="Actions"><div className="staff-actions"><button className="button secondary" disabled={busy} onClick={()=>open({kind:'reset',member})}><KeyRound size={14}/> Reset password</button>
            {member.role==='RECEPTION'&&<button className="button ghost" disabled={busy} onClick={()=>open({kind:'status',member})}>{member.active?'Deactivate':'Activate'}</button>}</div></td></tr>)}</tbody></table></div>}
    </section>
    <section className="panel"><div className="panel-head"><div><h3>Recent account activity</h3><p>Latest 50 changes made through Staff &amp; access.</p></div></div>
      {loading?<p className="staff-empty">Loading activity…</p>:loadError?<p className="staff-empty">Account activity unavailable.</p>:!data?.events.length?<p className="staff-empty">No account changes recorded yet.</p>:
      <div className="staff-events">{data.events.map(event=><div className="staff-event" key={event.id}><span className="staff-stat-icon"><ShieldCheck size={18}/></span><div><strong>{actionName(event.action)} · {event.targetName}</strong><small>By {event.actorName}</small></div><time>{new Date(event.createdAt).toLocaleString('en-IN')}</time></div>)}</div>}
    </section>
  </div>
}
