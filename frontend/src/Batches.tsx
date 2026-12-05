import { useEffect, useState, useRef } from 'react';
type Task = {id:string;store_name:string;model:string;serial:string;status:string;error_code:string|null;counter:number|null;collected_at:string|null;warning:string|null};
type Batch = {id:string;created_at:string;deadline:string;status:string;recipient:string|null;sent_at:string|null;auto_send?:boolean;mail_error?:string|null;collection_status?:string;collection_error?:string|null;counter?:number|null;collected_at?:string|null;tasks?:Task[]};
const mailErrors:Record<string,string>={MAIL_DISABLED:'Envio automático aguardando configuração SMTP',PDF_FAILED:'Falha ao gerar o PDF para envio',DELIVERY_UNCERTAIN:'Entrega incerta — confira a caixa de destino antes de reenviar'};
const labels:Record<string,string>={COLLECTING:'Coletando',WAITING:'Aguardando coletor',DONE:'Concluída',FAILED:'Falha na coleta',UNAVAILABLE:'Sem coletor ativo',UNSUPPORTED:'Modelo ainda não validado',EXPIRED:'Sem resposta no prazo',READY:'Pronto para conferir',QUEUED:'Envio na fila',SENDING:'Enviando',SENT:'Enviado',UNKNOWN:'Entrega incerta — confira o destinatário'};
export function Batches({api,storeId,storeName}:{api:(path:string,method?:string,data?:unknown)=>Promise<any>;storeId?:string;storeName?:string}) {
 const [page,setPage]=useState(0);
 const listPath="batches?"+(storeId?"storeId="+encodeURIComponent(storeId):"sentOnly=true")+"&page="+page;
 const [items,setItems]=useState<Batch[]>([]),[selected,setSelected]=useState<Batch|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false),[recipient,setRecipient]=useState(''),[confirmed,setConfirmed]=useState(false);
 const [detailId,setDetailId]=useState<string|null>(null),[loadError,setLoadError]=useState('');
 const dialog=useRef<HTMLDialogElement>(null);
 const [mailEnabled,setMailEnabled]=useState<boolean|null>(null);
 useEffect(()=>{let live=true;api('mail/status').then(s=>{if(live)setMailEnabled(s.enabled)}).catch(()=>{if(live)setMailEnabled(null)});return()=>{live=false}},[]);
 function openDetail(id:string){setSelected(null);setError('');setLoadError('');setConfirmed(false);setRecipient('');setDetailId(id);}
 function closeDetail(){dialog.current?.close();setDetailId(null);setSelected(null);}
 useEffect(()=>{if(detailId)dialog.current?.showModal();},[detailId]);
 async function refresh(id?:string){setItems(await api(listPath));if(id)setSelected(await api('batches/'+id));}
 useEffect(()=>{
  let live=true,inFlight=false;
  const poll=async()=>{
   if(inFlight)return;inFlight=true;
   try{
    const [list,detail]=await Promise.all([api(listPath),detailId?api('batches/'+detailId):Promise.resolve(null)]);
    if(live){setItems(list);if(detail)setSelected(detail);setLoadError('');}
   }catch{if(live)setLoadError('Não foi possível carregar a coleta. Confira a conexão; uma nova tentativa será feita em alguns segundos.');}
   finally{inFlight=false;}
  };
  void poll();const timer=setInterval(()=>void poll(),5000);
  return()=>{live=false;clearInterval(timer);};
 },[detailId,listPath]);
 async function action(fn:()=>Promise<void>){setBusy(true);setError('');try{await fn();}catch(e){setError((e as Error).message);}finally{setBusy(false);}}
 const visible=storeId?items:items.filter(b=>b.status==='SENT');
 return <section aria-label={storeId?"Histórico da impressora":"Relatórios enviados"}>
  <h2>{storeId?`Histórico de coletas — ${storeName}`:"Relatórios enviados"}</h2>
  {!storeId&&<><p>Relatórios aceitos pelo servidor de e-mail para o destinatário. Consulte coletas e pendências em Gerenciar → Histórico de coletas, em cada impressora.</p>
  <div className="collection-toolbar"><button disabled={busy} onClick={()=>void action(async()=>{const b=await api('batches','POST');openDetail(b.id);await refresh();})}>Coletar todas as lojas agora</button></div></>}
  {!detailId&&(error||loadError)&&<p role="alert" className="error">{error||loadError}</p>}
  {visible.length===0?<p>{storeId?"Nenhuma coleta registrada nesta página.":"Nenhum relatório enviado nesta página."}</p>:<div className="table"><table><thead><tr><th>{storeId?"Solicitada em":"Enviado em"}</th>{storeId&&<><th>Coleta</th><th>Contador</th><th>E-mail</th></>}<th>Destinatário</th><th>Ação</th></tr></thead><tbody>{visible.map(b=><tr key={b.id}>
   <td>{new Date((storeId?b.created_at:b.sent_at)!).toLocaleString('pt-BR',{timeZone:'America/Sao_Paulo'})}</td>
   {storeId&&<><td>{labels[b.collection_status??'']??b.collection_status??'—'}{b.collection_error&&<small className="error">{b.collection_error}</small>}</td><td>{b.counter?.toLocaleString('pt-BR')??'—'}{b.collected_at&&<small>{new Date(b.collected_at).toLocaleString('pt-BR',{timeZone:'America/Sao_Paulo'})}</small>}</td><td>{labels[b.status]??b.status}{b.auto_send&&<small>Automático</small>}{b.mail_error&&<small className="error">{mailErrors[b.mail_error]??'Falha no envio'}</small>}</td></>}
   <td>{b.recipient||'Não definido'}</td><td><button disabled={busy} onClick={()=>openDetail(b.id)}>{storeId?'Ver coleta':'Ver envio'}</button></td>
  </tr>)}</tbody></table></div>}
  <footer aria-label="Paginação dos relatórios"><button className="quiet" disabled={page===0||busy} onClick={()=>setPage(p=>p-1)}>Anterior</button><span>Página {page+1}</span><button className="quiet" disabled={items.length<25||busy} onClick={()=>setPage(p=>p+1)}>Próxima</button></footer>
  {detailId&&<dialog ref={dialog} className="batch-dialog" aria-labelledby="batch-detail-title" onCancel={e=>{e.preventDefault();closeDetail();}}>
   <div className="batch-dialog-header"><h3 id="batch-detail-title">Resultado por loja</h3><button type="button" autoFocus onClick={closeDetail}>Fechar coleta</button></div>
   {(error||loadError)&&<p role="alert" className="error">{error||loadError}</p>}
   {!selected&&!loadError&&<p role="status">Carregando coleta…</p>}
   {selected&&<article>{selected.auto_send&&<p>Envio automático para {selected.recipient}. Lojas sem resposta são identificadas no PDF. Acompanhe abaixo o estado do envio.</p>}{selected.mail_error&&<p role="alert">{mailErrors[selected.mail_error]??"Falha no envio"}</p>}<p>{labels[selected.status]} · Prazo: {new Date(selected.deadline).toLocaleString('pt-BR', {timeZone:'America/Sao_Paulo'})}</p><div className="table"><table><thead><tr><th>Loja</th><th>Impressora</th><th>Estado</th><th>Contador</th><th>Coletado em</th></tr></thead><tbody>{selected.tasks?.map(t=><tr key={t.id}><td>{t.store_name}</td><td>{t.model}<br/>{t.serial}</td><td>{labels[t.status]}{t.warning?' — conferir contador':''}</td><td>{t.counter==null?'—':t.counter.toLocaleString('pt-BR')}</td><td>{t.collected_at?new Date(t.collected_at).toLocaleString('pt-BR', {timeZone:'America/Sao_Paulo'}):'Sem leitura'}</td></tr>)}</tbody></table></div>
   {selected.status!=='COLLECTING'&&<p><a href={'/api/batches/'+selected.id+'/pdf'}>Baixar PDF consolidado</a></p>}
   {selected.status==='READY'&&!selected.auto_send&&<form onSubmit={e=>{e.preventDefault();if(!confirm('Enviar um único PDF para '+recipient+'?'))return;void action(async()=>{await api('batches/'+selected.id+'/send','POST',{recipient,confirmIncomplete:confirmed});await refresh(selected.id);});}}><label>E-mail destinatário<input type="email" required maxLength={254} value={recipient} onChange={e=>setRecipient(e.target.value)}/></label><label><input type="checkbox" checked={confirmed} onChange={e=>setConfirmed(e.target.checked)}/>Autorizo enviar mesmo com lojas sem leitura ou alertas, identificados no PDF.</label><button disabled={busy || mailEnabled !== true}>Enviar PDF por e-mail</button><p role="status">{mailEnabled === true ? "Envio pelo servidor central habilitado. Confira o destinatário antes de enviar." : mailEnabled === false ? "Envio por e-mail desabilitado. A TI precisa configurar a conta SMTP na VM; não é necessário atualizar o app das lojas." : "Não foi possível confirmar a configuração de e-mail. Atualize a página ou consulte a TI."}</p></form>}
  </article>}</dialog>}
 </section>;
}
