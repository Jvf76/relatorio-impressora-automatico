import { useEffect, useState } from "react";
type Entry = {id:string;run_at:string;status:string;monthly_day:number|null;monthly_hour:number|null;monthly_minute:number|null;auto_recipient?:string|null};
type Preview = {period:string;nominal:string;runAt:string;weekendAdjusted:boolean};
const labels:Record<string,string>={SCHEDULED:"Agendada",DISPATCHED:"Solicitada — confira o resultado em Coletas",MISSED:"Não realizada: servidor indisponível no horário",CANCELLED:"Cancelada"};
const date=(v:string)=>new Date(v).toLocaleString("pt-BR",{timeZone:"America/Sao_Paulo",weekday:"long",year:"numeric",month:"2-digit",day:"2-digit",hour:"2-digit",minute:"2-digit"});
export function CollectionSchedule({store,api,close,changed}:{store:{id:string;name:string;recipient?:string};api:(p:string,m?:string,d?:unknown)=>Promise<any>;close:()=>void;changed:()=>Promise<void>}) {
 const [rows,setRows]=useState<Entry[]>([]),[error,setError]=useState(""),[busy,setBusy]=useState(true);
 const [day,setDay]=useState(5),[hour,setHour]=useState(9),[minute,setMinute]=useState(0);
 const [recipient,setRecipient]=useState(store.recipient??"");
 const [preview,setPreview]=useState<Preview[]>([]),[previewError,setPreviewError]=useState("");
 const [loaded,setLoaded]=useState(false);
 const path="stores/"+store.id+"/schedule";
 useEffect(()=>{let active=true;api(path).then((r:Entry[])=>{
   if(!active)return;setRows(r);const pending=r.find(e=>e.status==="SCHEDULED"&&e.monthly_day!=null);
   if(pending){setDay(pending.monthly_day!);setHour(pending.monthly_hour!);setMinute(pending.monthly_minute!);setRecipient(pending.auto_recipient??store.recipient??"")}setLoaded(true);
 }).catch(()=>{if(active)setError("Não foi possível consultar os agendamentos. Feche e tente novamente.")}).finally(()=>{if(active)setBusy(false)});return()=>{active=false}},[path]);
 useEffect(()=>{
   if(!loaded)return;let active=true;setPreview([]);setPreviewError("");
   if(!Number.isInteger(day)||day<1||day>31||!Number.isInteger(hour)||hour<0||hour>23||!Number.isInteger(minute)||minute<0||minute>59){setPreviewError("Confira o dia, a hora e os minutos.");return}
   const timer=setTimeout(()=>{api(path+"/preview","POST",{day,hour,minute}).then(r=>{if(active)setPreview(r)}).catch(()=>{if(active)setPreviewError("Não foi possível calcular as próximas coletas.")})},300);
   return()=>{active=false;clearTimeout(timer)};
 },[loaded,path,day,hour,minute]);
 async function save(method:string){setBusy(true);setError("");try{await api(path,method,method==="POST"?{day,hour,minute,recipient}:undefined);await changed();close()}catch(e){setError(e instanceof Error?e.message:"Não foi possível salvar.")}finally{setBusy(false)}}
 return <div className="overlay"><section className="dialog" role="dialog" aria-modal="true" aria-label="Agendar coleta">
  <h2>Coleta e envio mensal</h2><p>{store.name}</p>
  <p>Repete todos os meses, no horário de Brasília. Quando cair no sábado ou domingo, passa para a segunda-feira seguinte, no mesmo horário.</p>
  {rows.some(r=>r.status==="SCHEDULED"&&r.monthly_day==null)&&<p>Há uma coleta única anterior. Salvar aqui a substituirá por uma coleta mensal.</p>}
  <form onSubmit={e=>{e.preventDefault();void save("POST")}}>
   <div className="columns">
    <label>Dia do mês<input type="number" min="1" max="31" step="1" required value={day||""} onChange={e=>setDay(e.target.valueAsNumber)}/></label>
    <label>Hora (Brasília)<input type="number" min="0" max="23" step="1" required value={Number.isNaN(hour)?"":hour} onChange={e=>setHour(e.target.valueAsNumber)}/></label>
    <label>Minutos<input type="number" min="0" max="59" step="1" required value={Number.isNaN(minute)?"":minute} onChange={e=>setMinute(e.target.valueAsNumber)}/></label>
   </div>
   <p>Se o dia não existir no mês, usa o último dia e aplica o ajuste de fim de semana. Feriados não são considerados. PC e impressora precisam estar ligados. Ao concluir a coleta, o PDF será enviado automaticamente. Lojas sem resposta serão identificadas como pendentes, sem usar dados antigos.</p>
   <label>Destinatário do relatório automático<input type="email" required maxLength={254} value={recipient} onChange={e=>setRecipient(e.target.value)}/></label>
   <p>Coletas no mesmo horário e para o mesmo destinatário serão agrupadas em um PDF. É necessário configurar a conta SMTP na VM.</p>
   <h3>Próximas 6 coletas</h3>
   {previewError?<p role="alert">{previewError}</p>:!preview.length?<p role="status">Calculando próximas datas…</p>:<ul>{preview.map(p=><li key={p.period}>{date(p.runAt)}{p.weekendAdjusted?" — ajustada para segunda-feira":""}</li>)}</ul>}
   {error&&<p role="alert">{error}</p>}
   <button disabled={busy||!loaded||preview.length===0}>Salvar agendamento</button>
   <button type="button" disabled={busy||!rows.some(r=>r.status==="SCHEDULED")} onClick={()=>void save("DELETE")}>Cancelar agendamento</button>
   <button type="button" disabled={busy} onClick={close}>Fechar</button>
  </form>
  <h3>Últimos agendamentos</h3>
  {!busy&&!rows.length&&<p>Nenhuma coleta agendada.</p>}
  {rows.map(r=><p key={r.id}>{date(r.run_at)} — {labels[r.status]??r.status}{r.status==="SCHEDULED"&&r.monthly_day!=null?` · todo mês, dia ${r.monthly_day}`:""}</p>)}
 </section></div>
}
