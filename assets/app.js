(()=> {
"use strict";
const API=(window.SHUTTLE_CONFIG?.API_BASE_URL||"").replace(/\/$/,"");
const $=s=>document.querySelector(s);
const state={
 token:sessionStorage.getItem("driver_trip_token")||"",
 jobs:[],watchId:null,gpsTimer:null,pollTimer:null,lastSentAt:0,
 sending:false,lastPosition:null
};
const STATUS={
 confirmed:"Reservación confirmada",assigned:"Unidad asignada",
 driver_on_way:"Conductor en camino",driver_arrived:"Conductor llegó",
 passenger_onboard:"Pasajero abordó",in_transit:"Servicio en trayecto",
 completed:"Servicio completado",incident:"Incidencia reportada",
 cancelled:"Servicio cancelado"
};
const NEXT={
 confirmed:["assigned","cancelled"],
 assigned:["driver_on_way","cancelled","confirmed"],
 driver_on_way:["driver_arrived","incident"],
 driver_arrived:["passenger_onboard","incident"],
 passenger_onboard:["in_transit","incident"],
 in_transit:["completed","incident"],
 incident:["driver_on_way","driver_arrived","passenger_onboard","in_transit","completed"]
};
const esc=v=>String(v??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const CANCUN_TZ="America/Cancun";
function parseServiceDate(value){
 if(!value)return null;
 const date=new Date(value);
 return Number.isNaN(date.getTime())?null:date;
}
function formatCancunDate(value){
 const date=parseServiceDate(value);
 return date?new Intl.DateTimeFormat("es-MX",{timeZone:CANCUN_TZ,day:"2-digit",month:"2-digit",year:"numeric"}).format(date):"No disponible";
}
function formatCancunTime(value){
 const date=parseServiceDate(value);
 return date?new Intl.DateTimeFormat("es-MX",{timeZone:CANCUN_TZ,hour:"2-digit",minute:"2-digit",hour12:true}).format(date):"No disponible";
}
function formatCancunClock(value){
 const date=parseServiceDate(value);
 return date?new Intl.DateTimeFormat("es-MX",{timeZone:CANCUN_TZ,hour:"2-digit",minute:"2-digit",hour12:true}).format(date):"";
}
async function api(path,opts={}){
 if(!API)throw Error("No está configurada la URL de la API.");
 const res=await fetch(API+path,{...opts,headers:{"Content-Type":"application/json",...(state.token?{Authorization:"Bearer "+state.token}:{}),...(opts.headers||{})}});
 const data=await res.json().catch(()=>({detail:"Respuesta no válida del servidor"}));
 if(!res.ok){
  if(res.status===401){expireSession();throw Error("La sesión del conductor venció. Inicia sesión nuevamente.");}
  throw Error(data.detail||"Error de API ("+res.status+")");
 }
 return data;
}
function msg(id,text,error=false){
 const el=$(id);if(!el)return;
 el.textContent=text;el.className="message"+(error?" error":"");
}
function show(){
 $("#login").classList.toggle("hidden",!!state.token);
 $("#workspace").classList.toggle("hidden",!state.token);
}
function stopGps(clearMessage=false){
 if(state.watchId!==null&&navigator.geolocation)navigator.geolocation.clearWatch(state.watchId);
 if(state.gpsTimer!==null)clearInterval(state.gpsTimer);
 state.watchId=null;state.gpsTimer=null;state.lastPosition=null;state.lastSentAt=0;state.sending=false;
 const button=$("#gps-toggle");
 if(button){button.textContent="Activar GPS";button.classList.remove("active");}
 if(clearMessage)msg("#gps-message","GPS detenido.");
}
function expireSession(){
 stopGps();if(state.pollTimer)clearInterval(state.pollTimer);state.pollTimer=null;
 state.token="";sessionStorage.removeItem("driver_trip_token");show();
 $("#connection").textContent="Desconectado";
}
async function load(){
 state.jobs=await api("/api/driver/trips");
 render();
 if(!state.jobs.length&&state.watchId!==null){
  stopGps();msg("#gps-message","No hay servicios activos asignados. El GPS se ha detenido.");
 }
}
function render(){
 $("#jobs").innerHTML=state.jobs.length?state.jobs.map(t=>
  '<article class="job"><p class="eyebrow">'+esc(t.folio)+' · VUELO '+esc(t.flight_number)+'</p>'+
  '<h3>'+esc(t.destination)+'</h3><p><b>'+esc(t.passenger_name)+'</b> · '+Number(t.passengers)+' pasajero(s)<br>'+
  'Recogida: '+esc(t.pickup)+'<br>Fecha: '+esc(formatCancunDate(t.scheduled_at))+'<br>Hora: '+esc(formatCancunTime(t.scheduled_at))+'</p>'+
  '<span class="pill">'+esc(STATUS[t.status]||t.status)+'</span>'+
  '<div class="field"><label>ACTUALIZAR ESTADO<select id="status-'+t.id+'">'+
  Object.entries(STATUS).filter(([k])=>k===t.status||(NEXT[t.status]||[]).includes(k)).map(([k,v])=>
   '<option value="'+k+'" '+(k===t.status?"selected":"")+'>'+esc(v)+'</option>').join("")+
  '</select></label></div><div class="field"><label>ETA EN MINUTOS<input id="eta-'+t.id+'" type="number" min="0" max="600" value="'+(t.eta_minutes??"")+'"></label></div>'+
  '<div class="actions"><button class="button primary" data-save="'+t.id+'">Guardar actualización</button></div></article>'
 ).join(""):'<article class="job"><h3>No tienes servicios activos</h3><p>Cuando operaciones te asigne un traslado, aparecerá aquí.</p></article>';
}
async function sendPosition(position,force=false){
 if(!state.token||state.watchId===null||state.sending)return;
 const now=Date.now();
 if(!force&&now-state.lastSentAt<30000)return;
 state.sending=true;
 try{
  const result=await api("/api/driver/location",{method:"POST",body:JSON.stringify({
   latitude:position.coords.latitude,longitude:position.coords.longitude
  })});
  state.lastSentAt=Date.now();
  const accuracy=Number.isFinite(position.coords.accuracy)?" · precisión ±"+Math.round(position.coords.accuracy)+" m":"";
  msg("#gps-message","Ubicación compartida con "+result.updated_services+" servicio(s) · "+formatCancunClock(state.lastSentAt)+accuracy);
 }catch(err){
  if(err.message.includes("siete horas")||err.message.includes("ventana de seguimiento")){
   msg("#gps-message","GPS activado. Se compartirá automáticamente al entrar en la ventana de siete horas del servicio.");
  }else if(err.message.includes("servicios asignados")){
   msg("#gps-message",err.message,true);
  }else{
   msg("#gps-message","No se pudo enviar la ubicación: "+err.message,true);
  }
 }finally{state.sending=false;}
}
function requestFreshPosition(force=true){
 if(!navigator.geolocation||state.watchId===null)return;
 navigator.geolocation.getCurrentPosition(
  position=>{state.lastPosition=position;sendPosition(position,force);},
  error=>{
   const reasons={1:"Permiso de ubicación denegado.",2:"No se pudo determinar la ubicación.",3:"La solicitud de ubicación agotó el tiempo."};
   msg("#gps-message",reasons[error.code]||error.message,true);
   if(error.code===1)stopGps();
  },
  {enableHighAccuracy:true,maximumAge:0,timeout:20000}
 );
}
function startGps(){
 if(!navigator.geolocation){msg("#gps-message","Este dispositivo no permite geolocalización.",true);return;}
 if(!state.jobs.length){msg("#gps-message","No tienes servicios asignados para compartir ubicación.",true);return;}
 if(!window.isSecureContext){msg("#gps-message","El GPS requiere una conexión HTTPS segura.",true);return;}
 $("#gps-toggle").textContent="Detener GPS";$("#gps-toggle").classList.add("active");
 state.watchId=navigator.geolocation.watchPosition(
  position=>{state.lastPosition=position;sendPosition(position,false);},
  error=>{
   const reasons={1:"Permiso de ubicación denegado.",2:"No se pudo determinar la ubicación.",3:"La solicitud de ubicación agotó el tiempo."};
   msg("#gps-message",reasons[error.code]||error.message,true);
   if(error.code===1)stopGps();
  },
  {enableHighAccuracy:true,maximumAge:10000,timeout:20000}
 );
 // WatchPosition may not emit while stationary. Send a fresh heartbeat every minute.
 requestFreshPosition(true);
 state.gpsTimer=setInterval(()=>requestFreshPosition(true),60000);
 msg("#gps-message","GPS activo. Mantén Driver Trip abierto para conservar el seguimiento.");
}
function live(){
 if(state.pollTimer)clearInterval(state.pollTimer);
 const ping=async()=>{
  if(!state.token)return;
  try{await load();$("#connection").textContent="Conectado · actualizado "+formatCancunClock(Date.now());}
  catch(err){$("#connection").textContent=err.message.includes("venció")?"Sesión vencida":"Sin conexión · reintentando";}
 };
 state.pollTimer=setInterval(ping,15000);
 $("#connection").textContent="Conectado";
}
$("#login-form").addEventListener("submit",async e=>{
 e.preventDefault();const d=Object.fromEntries(new FormData(e.target));
 try{
  const res=await api("/api/driver/login",{method:"POST",body:JSON.stringify(d)});
  state.token=res.access_token;sessionStorage.setItem("driver_trip_token",state.token);
  await load();show();live();
 }catch(err){msg("#login-message",err.message,true);}
});
$("#logout").addEventListener("click",async()=>{
 try{await api("/api/driver/logout",{method:"POST"});}catch{}
 expireSession();
});
$("#jobs").addEventListener("click",async e=>{
 const id=e.target.dataset.save;if(!id)return;
 const status=$("#status-"+id).value,eta=$("#eta-"+id).value;
 try{
  await api("/api/trips/"+id+"/status",{method:"PATCH",body:JSON.stringify({
   status,eta_minutes:eta===""?null:Number(eta)
  })});
  msg("#gps-message","Estado del servicio actualizado.");await load();
 }catch(err){msg("#gps-message",err.message,true);}
});
$("#gps-toggle").addEventListener("click",()=>{
 if(state.watchId!==null){stopGps(true);return;}
 startGps();
});
document.addEventListener("visibilitychange",()=>{
 if(document.visibilityState==="visible"&&state.watchId!==null)requestFreshPosition(true);
});
show();
if(state.token){
 load().then(()=>{show();live();}).catch(err=>{
  if(!state.token)return;
  $("#connection").textContent="Sin conexión · reintentando";
  msg("#login-message","No se pudo conectar con la API: "+err.message,true);
  show();live();
 });
}
})();