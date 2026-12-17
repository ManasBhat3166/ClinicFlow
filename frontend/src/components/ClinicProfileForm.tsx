import { useState, type FormEvent } from 'react'
import { Building2, RefreshCw } from 'lucide-react'
import { isAxiosError } from 'axios'
import api from '../services/api'
import { useAuth } from '../context/AuthContext'
import { useClinicProfile, type ClinicProfile } from '../context/ClinicProfileContext'
import './clinic-profile.css'

export default function ClinicProfileForm(){
  const {profile,loading,failed,retry}=useClinicProfile()
  if(loading)return <section className="panel clinic-profile-panel"><h3>Clinic profile</h3><p role="status">Loading clinic details…</p></section>
  if(failed||!profile)return <section className="panel clinic-profile-panel"><h3>Clinic profile</h3><p role="alert">Could not load clinic details. Your existing settings remain unchanged.</p><button className="button secondary" onClick={retry}><RefreshCw size={16}/> Retry</button></section>
  return <ProfileEditor key={profile.id} profile={profile}/>
}

function ProfileEditor({profile}:{profile:ClinicProfile}){
  const {user}=useAuth()
  const {updated}=useClinicProfile()
  const [name,setName]=useState(profile.name)
  const [address,setAddress]=useState(profile.address??'')
  const [phone,setPhone]=useState(profile.phone??'')
  const [busy,setBusy]=useState(false)
  const [message,setMessage]=useState('')
  const [failed,setFailed]=useState(false)
  const dirty=name!==profile.name||address!==(profile.address??'')||phone!==(profile.phone??'')
  async function save(e:FormEvent){
    e.preventDefault()
    if(busy||!dirty||user?.role!=='OWNER'||user.clinicId!==profile.id)return
    setMessage('');setFailed(false)
    if(!name.trim()){setMessage('Enter the clinic name.');setFailed(true);return}
    setBusy(true)
    try{
      const {data}=await api.put<ClinicProfile>('/clinics/'+profile.id,{name:name.trim(),address:address.trim(),phone:phone.trim()})
      if(data.id!==profile.id||typeof data.name!=='string')throw new Error('Incorrect clinic profile response')
      updated(data);setName(data.name);setAddress(data.address??'');setPhone(data.phone??'')
      setMessage('Clinic profile saved.')
    }catch(e){
      setFailed(true);setMessage(isAxiosError(e)&&typeof e.response?.data?.message==='string'?e.response.data.message:'Unable to save the clinic profile. Please try again.')
    }finally{setBusy(false)}
  }
  function reset(){setName(profile.name);setAddress(profile.address??'');setPhone(profile.phone??'');setMessage('');setFailed(false)}
  return <section className="panel clinic-profile-panel">
    <div className="panel-head"><div><h3><Building2 size={19}/> Clinic profile</h3><p>Used in the workspace, waiting-room display and newly issued prescriptions and receipts. Previous issued documents keep their original details.</p></div></div>
    <form className="clinic-profile-form" onSubmit={save}>
      <label className="field">Clinic name<input required maxLength={150} value={name} onChange={e=>setName(e.target.value)}/></label>
      <label className="field">Clinic phone<input type="tel" maxLength={15} value={phone} onChange={e=>setPhone(e.target.value)}/></label>
      <label className="field clinic-profile-address">Clinic address<textarea rows={3} maxLength={1000} value={address} onChange={e=>setAddress(e.target.value)}/></label>
      <div className="clinic-profile-actions"><button className="button secondary" type="button" disabled={!dirty||busy} onClick={reset}>Cancel changes</button><button className="button primary" type="submit" disabled={!dirty||busy}>{busy?'Saving…':'Save clinic profile'}</button></div>
    </form>
    {message&&<p className={failed?'clinic-profile-error':'clinic-profile-success'} role={failed?'alert':'status'}>{message}</p>}
  </section>
}
