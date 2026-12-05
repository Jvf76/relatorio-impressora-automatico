import {chromium} from '../../frontend/node_modules/playwright/index.mjs';
import {createServer} from 'node:http';import {readFile} from 'node:fs/promises';import {resolve,extname} from 'node:path';import assert from 'node:assert/strict';
const root=resolve('frontend/dist');
const server=createServer(async(req,res)=>{try{const path=resolve(root,req.url==='/'?'index.html':req.url.slice(1));if(!path.startsWith(root+'/'))throw Error();res.setHeader('Content-Type',extname(path)==='.js'?'text/javascript':extname(path)==='.css'?'text/css':'text/html');res.end(await readFile(path));}catch{res.writeHead(404);res.end();}});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});
try {
 const page=await browser.newPage();const errors=[];page.on('pageerror',e=>errors.push(e.message));page.on('dialog',d=>d.accept());
 let sent=false,mailEnabled=true,failDetail=false,sends=0,scheduleBody=null,savedStore=null;const queried=[];
 const store={id:'store-1',name:'Loja sintética',printer_model:'Lexmark MX511de',printer_serial:'TEST',enabled:false,send_day:1,send_hour:9,send_minute:0,last_seen:new Date().toISOString(),counter:null,collected_at:null,revoked:false};
 const batch={id:'test-batch',created_at:'2026-12-05T11:00:00Z',deadline:'2026-12-05T11:05:00Z',status:'READY',recipient:null,sent_at:null,collection_status:'DONE',counter:123,collected_at:'2026-12-05T11:01:00Z'};
 const delivered={...batch,id:'sent-batch',status:'SENT',recipient:'recipient@example.org',sent_at:'2026-12-05T12:00:00Z'};
 await page.route('**/api/**',async route=>{
  const u=new URL(route.request().url()),p=u.pathname,m=route.request().method();let data={},status=200;
  if(p==='/api/me')data={name:'test'};
  else if(p==='/api/csrf')data={token:'synthetic',header:'X-CSRF-TOKEN'};
  else if(p==='/api/mail/status')data={enabled:mailEnabled};
  else if(p==='/api/stores'){if(m==='POST'){savedStore=route.request().postDataJSON();data={id:'new-store'}}else data=[store]}
  else if(p==='/api/batches'){
   if(m==='POST')data={id:batch.id};else{
    queried.push(u.search);
    if(u.searchParams.get('storeId')==='store-1')data=[batch,{...batch,id:'failed',collection_status:'EXPIRED',collection_error:'DEADLINE_EXCEEDED',counter:null,status:'UNKNOWN',mail_error:'DELIVERY_UNCERTAIN'}];
    else if(u.searchParams.get('sentOnly')==='true')data=sent?[delivered]:[];
    else throw Error('Expected server-side filter');
   }
  }
  else if(p==='/api/batches/test-batch'||p==='/api/batches/sent-batch'){
   await new Promise(r=>setTimeout(r,100));
   if(failDetail){status=500;data={}}else data={...(p.endsWith('sent-batch')?delivered:batch),tasks:[{id:'task',store_name:store.name,model:store.printer_model,serial:store.printer_serial,status:'DONE',counter:123,collected_at:batch.collected_at}]};
  }
  else if(p.endsWith('/send')){sends++;status=400;data={code:'MAIL_DISABLED'}}
  else if(p==='/api/stores/store-1/schedule'){if(m==='POST'){scheduleBody=route.request().postDataJSON();data={id:'schedule'}}else data=[]}
  else if(p.endsWith('/schedule/preview'))data=[{period:'2026-12',nominal:'2026-12-05',runAt:'2026-12-07T17:37:00Z',weekendAdjusted:true}];
  await route.fulfill({status,contentType:'application/json',body:JSON.stringify(data)});
 });
 const url='http://127.0.0.1:'+server.address().port;
 await page.goto(url);
 await page.getByRole('button',{name:'Cadastrar loja'}).click();
 await page.getByLabel('Nome da loja',{exact:true}).fill('Nova');await page.getByLabel('Modelo exato').fill('Lexmark MX511de');await page.getByLabel('Número de série').fill('NEW');
 assert.equal(await page.getByLabel('Leitura até (horas)').count(),0);
 await page.getByRole('button',{name:'Salvar',exact:true}).click();await page.getByRole('dialog').waitFor({state:'hidden'});assert.equal(savedStore.minute,0);
 const feed=page.getByRole('region',{name:'Relatórios enviados'});
 await feed.getByText('Nenhum relatório enviado nesta página.').waitFor();assert.equal(await feed.getByRole('columnheader',{name:'Solicitação'}).count(),0);
 await page.getByRole('button',{name:'Coletar todas as lojas agora'}).click();await page.getByRole('link',{name:'Baixar PDF consolidado'}).waitFor();
 await page.getByLabel('E-mail destinatário',{exact:true}).fill('test@example.org');await page.getByRole('button',{name:'Enviar PDF por e-mail'}).click();
 await page.getByText('O envio ainda está desativado no servidor. A TI precisa configurar o SMTP.').waitFor();assert.equal(sends,1);
 await page.getByRole('button',{name:'Fechar coleta'}).click();await feed.getByText('Nenhum relatório enviado nesta página.').waitFor();
 async function history(){await page.getByText('Gerenciar',{exact:true}).click();await page.getByRole('button',{name:'Histórico de coletas',exact:true}).click();await page.getByRole('dialog',{name:'Histórico de coletas',exact:true}).getByRole('button',{name:'Ver coleta'}).first().waitFor()}
 await history();const historyDialog=page.getByRole('dialog',{name:'Histórico de coletas',exact:true});
 await historyDialog.getByRole('cell').filter({hasText:'Sem resposta no prazo'}).waitFor();assert.equal(await feed.getByText('Sem resposta no prazo',{exact:true}).count(),0);
 await historyDialog.getByRole('button',{name:'Ver coleta'}).first().click();await page.getByRole('link',{name:'Baixar PDF consolidado'}).waitFor();
 const detail=page.getByRole('dialog',{name:'Resultado por loja'});assert.equal(await detail.evaluate(e=>e.matches(':modal')),true);
 await page.keyboard.press('Escape');await detail.waitFor({state:'hidden'});
 failDetail=true;await historyDialog.getByRole('button',{name:'Ver coleta'}).first().click();await detail.getByRole('alert').waitFor();await page.getByRole('button',{name:'Fechar coleta'}).click();failDetail=false;
 await page.setViewportSize({width:375,height:720});await historyDialog.getByRole('button',{name:'Ver coleta'}).first().click();await page.getByRole('link',{name:'Baixar PDF consolidado'}).waitFor();const bounds=await detail.boundingBox();assert(bounds.width<=375&&bounds.x>=0);
 await page.getByRole('button',{name:'Fechar coleta'}).click();await page.getByRole('button',{name:'Fechar histórico'}).click();
 await page.getByRole('button',{name:'Agendar coleta'}).click();await page.getByLabel('Dia do mês',{exact:true}).fill('5');await page.getByLabel('Hora (Brasília)').fill('14');await page.getByLabel('Minutos',{exact:true}).fill('37');await page.getByLabel('Destinatário do relatório automático').fill('test@example.org');await page.getByText('ajustada para segunda-feira',{exact:false}).waitFor();assert.equal(await page.locator('input[type=datetime-local]').count(),0);
 await page.getByRole('button',{name:'Salvar agendamento'}).click();await page.getByRole('dialog').waitFor({state:'hidden'});assert.deepEqual(scheduleBody,{day:5,hour:14,minute:37,recipient:'test@example.org'});
 sent=true;mailEnabled=false;await page.reload();await feed.getByRole('button',{name:'Ver envio'}).waitFor();
 assert.equal(await feed.getByRole('button',{name:'Ver coleta'}).count(),0);await feed.getByText('recipient@example.org',{exact:true}).waitFor();
 const toolbar=await feed.getByRole('button',{name:'Coletar todas as lojas agora'}).boundingBox(),table=await feed.locator('div.table').boundingBox();assert(table.y-toolbar.y-toolbar.height>=24);
 await history();await historyDialog.getByRole('button',{name:'Ver coleta'}).first().click();await page.getByRole('button',{name:'Enviar PDF por e-mail'}).waitFor();assert.equal(await page.getByRole('button',{name:'Enviar PDF por e-mail'}).isDisabled(),true);
 await page.getByRole('button',{name:'Fechar coleta'}).click();batch.auto_send=true;batch.mail_error='MAIL_DISABLED';batch.recipient='test@example.org';
 await historyDialog.getByRole('button',{name:'Ver coleta'}).first().click();await page.getByText('Envio automático para test@example.org.',{exact:false}).waitFor();assert.equal(await page.getByRole('button',{name:'Enviar PDF por e-mail'}).count(),0);
 assert(queried.some(q=>q.includes('storeId=store-1')));assert(queried.some(q=>q.includes('sentOnly=true')));assert.deepEqual(errors,[]);
 console.log('Browser passed: sent-only home, per-printer history/errors, collection/manual email, monthly automatic recipient, dialogs, mobile, spacing and disabled SMTP. Mock API; no email sent.');
}finally{await browser.close();await new Promise(r=>server.close(r))}
