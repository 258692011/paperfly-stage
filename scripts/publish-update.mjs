import {readFile,stat} from 'node:fs/promises'
import {createReadStream} from 'node:fs'
import {execFileSync} from 'node:child_process'
import {createHash} from 'node:crypto'
import path from 'node:path'
import os from 'node:os'
import {fileURLToPath} from 'node:url'

export const EXPECTED_PACKAGE='cn.paperfly.workbench'
export const EXPECTED_APP_ID='open-workbench'
export const EXPECTED_CHANNEL='stable'
export const UPDATE_ORIGIN_META='cn.paperfly.workbench.update_origin'

export function extractSignerSha256(certOutput){
 const match=/Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]{64})/i.exec(certOutput)
 if(!match)throw Error('Unable to read APK signer SHA-256 certificate digest')
 return match[1].toLowerCase()
}

export function extractUpdateOrigin(xmlTree){
 const lines=xmlTree.split(/\r?\n/)
 let inMeta=false,metaIndent=-1,name=null,value=null
 for(const line of lines){
  const indent=line.search(/\S/)
  if(indent<0)continue
  if(inMeta&&indent<=metaIndent){
   if(name===UPDATE_ORIGIN_META)return value ?? ''
   inMeta=false;name=null;value=null
  }
  if(/^\s*E:\s+meta-data\b/.test(line)){
   inMeta=true;metaIndent=indent;name=null;value=null
   continue
  }
  if(!inMeta)continue
  const nameMatch=/^\s*A:\s+android:name\([^)]*\)="([^"]*)"/.exec(line)
  if(nameMatch){name=nameMatch[1];continue}
  const valueMatch=/^\s*A:\s+android:value\([^)]*\)="([^"]*)"/.exec(line)
  if(valueMatch){value=valueMatch[1];continue}
 }
 if(inMeta&&name===UPDATE_ORIGIN_META)return value ?? ''
 return null
}

export function validateApkRelease({badging,certOutput,xmlTree,expectedOrigin,expectedSignerSha256=''}){
 const identity=/^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'/m.exec(badging)
 if(!identity||identity[1]!==EXPECTED_PACKAGE||!/^2\.\d+\.\d+$/.test(identity[3]))throw Error('Expected a signed stable OpenWorkbench 2.x APK')
 if(Number(identity[2])<=144)throw Error('APK versionCode must exceed 1.4.19 (144)')
 const signerSha256=extractSignerSha256(certOutput)
 const pinned=expectedSignerSha256.trim().toLowerCase()
 if(pinned&&!/^[0-9a-f]{64}$/.test(pinned))throw Error('EXPECTED_APK_SIGNER_SHA256 must be a 64-char hex SHA-256 digest')
 if(pinned&&signerSha256!==pinned)throw Error(`APK signer SHA-256 mismatch: expected ${pinned}, got ${signerSha256}`)
 const apkOrigin=extractUpdateOrigin(xmlTree)
 if(apkOrigin===null)throw Error(`APK is missing manifest meta-data ${UPDATE_ORIGIN_META}`)
 const normalizedApkOrigin=apkOrigin.trim().replace(/\/$/,'')
 const normalizedExpected=expectedOrigin.trim().replace(/\/$/,'')
 if(!normalizedApkOrigin)throw Error('Refusing to publish a GitHub/default APK (empty update_origin); rebuild with -PworkbenchUpdateOrigin=<UPDATE_CENTER_URL>')
 if(normalizedApkOrigin!==normalizedExpected)throw Error(`APK update_origin mismatch: expected ${normalizedExpected}, got ${normalizedApkOrigin}`)
 return {packageName:identity[1],version:identity[3],versionCode:Number(identity[2]),signerSha256,updateOrigin:normalizedApkOrigin}
}

async function main(){
 // Publishing stays on the developer's machine. Never put these credentials in the APK.
 const projectConfig=fileURLToPath(new URL('../.env.deploy.local',import.meta.url))
 const config=process.env.PAPERFLY_UPDATE_CONFIG || projectConfig
 function loadConfig(file){
  try{process.loadEnvFile(file)}catch(error){if(error.code!=='ENOENT')throw error}
 }
 if(!process.env.PUBLISH_TOKEN||!(process.env.UPDATE_CENTER_URL||process.env.NAS_APP_URL)){
  loadConfig(config)
 }
 const rawBase=(process.env.UPDATE_CENTER_URL || process.env.NAS_APP_URL || '').trim()
 if(!rawBase)throw Error('Missing UPDATE_CENTER_URL (set in .env.deploy.local or environment)')
 const base=rawBase.replace(/\/$/,'')
 const origin=new URL(base)
 if(!['http:','https:'].includes(origin.protocol)||origin.username||origin.password||origin.search||origin.hash||!process.env.PUBLISH_TOKEN)throw Error('Invalid update-center configuration')
 const [apkArgument,notesArgument,mode]=process.argv.slice(2)
 if(!apkArgument||!notesArgument||!['--draft-only',undefined].includes(mode))throw Error('Usage: node scripts/publish-update.mjs APP.apk NOTES.txt [--draft-only]')
 const apk=path.resolve(apkArgument),name=path.basename(apk),notes=await readFile(notesArgument,'utf8')
 const sdk=process.env.ANDROID_HOME || path.join(os.homedir(),'Library/Android/sdk')
 const buildTools=process.env.ANDROID_BUILD_TOOLS || path.join(sdk,'build-tools/34.0.0')
 const certOutput=execFileSync(path.join(buildTools,'apksigner'),['verify','--print-certs',apk],{encoding:'utf8',stdio:['ignore','pipe','pipe']})
 const badging=execFileSync(path.join(buildTools,'aapt'),['dump','badging',apk],{encoding:'utf8'})
 const xmlTree=execFileSync(path.join(buildTools,'aapt'),['dump','xmltree',apk,'AndroidManifest.xml'],{encoding:'utf8'})
 const {version,versionCode,signerSha256,updateOrigin}=validateApkRelease({
  badging,certOutput,xmlTree,expectedOrigin:base,expectedSignerSha256:process.env.EXPECTED_APK_SIGNER_SHA256 || ''
 })
 const size=(await stat(apk)).size
 const hash=createHash('sha256');for await(const chunk of createReadStream(apk))hash.update(chunk);const sha256=hash.digest('hex')
 async function api(route,options={}){
  const response=await fetch(base+route,{...options,headers:{Authorization:`Bearer ${process.env.PUBLISH_TOKEN}`,...options.headers},signal:AbortSignal.timeout(120000)})
  const value=await response.json();if(!response.ok)throw Error(`Update center ${response.status}: ${value.error?.message||'request failed'}`);return value
 }
 const before=await api(`/api/admin/releases?appId=${EXPECTED_APP_ID}&channel=${EXPECTED_CHANNEL}`)
 const published=before.releases.find(r=>r.version===version&&r.status==='published')
 if(published){
  if(published.versionCode!==versionCode||!published.artifacts.some(a=>a.name===name&&a.sha256===sha256&&a.size===size))throw Error('Published version already exists with different contents')
  console.log(JSON.stringify({alreadyPublished:true,appId:EXPECTED_APP_ID,version,versionCode,releaseId:published.id,sha256,signerSha256,updateOrigin},null,2));process.exit(0)
 }
 const {release}=await api('/api/admin/releases',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({appId:EXPECTED_APP_ID,channel:EXPECTED_CHANNEL,version,versionCode,notes,mandatory:false})})
 const {artifact}=await api(`/api/admin/releases/${release.id}/artifacts/${encodeURIComponent(name)}?platform=android&arch=universal&kind=apk`,{method:'PUT',headers:{'Content-Type':'application/vnd.android.package-archive'},body:createReadStream(apk),duplex:'half'})
 if(artifact.sha256!==sha256||artifact.size!==size)throw Error('Uploaded artifact does not match local APK; draft retained')
 if(mode!=='--draft-only')await api(`/api/admin/releases/${release.id}/publish`,{method:'POST'})
 console.log(JSON.stringify({published:mode!=='--draft-only',appId:EXPECTED_APP_ID,version,versionCode,releaseId:release.id,url:artifact.url,sha256,signerSha256,updateOrigin,size},null,2))
}

if(process.argv[1]&&path.resolve(process.argv[1])===fileURLToPath(import.meta.url)){
 await main()
}
