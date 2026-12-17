import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import api from '../services/api'
import { useAuth } from './AuthContext'

export type ClinicProfile = {id:number;name:string;address:string|null;phone:string|null}
type Context = {profile:ClinicProfile|null;loading:boolean;failed:boolean;retry:()=>void;updated:(profile:ClinicProfile)=>void}
const ClinicProfileContext=createContext<Context|null>(null)

export function ClinicProfileProvider({children}:{children:ReactNode}) {
  const {user}=useAuth()
  const id=user?.clinicId
  const [result,setResult]=useState<{id:number;profile:ClinicProfile|null;failed:boolean}|null>(null)
  const [version,setVersion]=useState(0)
  useEffect(()=>{
    if(id===undefined)return
    const controller=new AbortController()
    async function load(){
      try{
        const {data}=await api.get<ClinicProfile>('/clinics/'+id,{signal:controller.signal,timeout:8000})
        if(controller.signal.aborted)return
        if(data?.id!==id||typeof data.name!=='string')throw new Error('Incorrect clinic profile')
        setResult({id:id!,profile:data,failed:false})
      }catch{
        if(!controller.signal.aborted)setResult({id:id!,profile:null,failed:true})
      }
    }
    void load()
    return ()=>controller.abort()
  },[id,version])
  const current=result?.id===id?result:null
  function retry(){setResult(null);setVersion(n=>n+1)}
  function updated(profile:ClinicProfile){if(profile.id===id)setResult({id,profile,failed:false})}
  return <ClinicProfileContext.Provider value={{profile:current?.profile??null,loading:id!==undefined&&!current,failed:current?.failed??false,retry,updated}}>{children}</ClinicProfileContext.Provider>
}

export function useClinicProfile(){
  const value=useContext(ClinicProfileContext)
  if(!value)throw new Error('Clinic profile requires its provider')
  return value
}
