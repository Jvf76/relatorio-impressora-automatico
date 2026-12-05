import {chromium} from '../../frontend/node_modules/playwright/index.mjs';
import {createServer} from 'node:http';import {readFile} from 'node:fs/promises';import {resolve,extname} from 'node:path';import assert from 'node:assert/strict';
const root=resolve('frontend/dist');
const server=createServer(async(req,res)=>{try{const name=req.url==='/'?'index.html':req.url.slice(1);const path=resolve(root,name);if(!path.startsWith(root+'/'))throw Error();const data=await readFile(path);res.setHeader('Content-Type',extname(path)==='.js'?'text/javascript':extname(path)==='.css'?'text/css':'text/html');res.end(data);}catch{res.writeHead(404);res.end();}});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});
try{
 const page=await browser.newPage();let created=false;let failDetail=false;let savedStore=null;let sends=0;const errors=[];page.on('pageerror',e=>errors.push(e.message));
 const batch={id:'test-batch',created_at:new Date().toISOString(),deadline:new Date(Date.now()+300000).toISOString(),status:'READY',recipient:null,sent_at:null};
 await page.route('**/api/**',async route=>{const p=new URL(route.request().url()).pathname;let data={};let status=200;
 if(p==='/api/me')data={name:'test'};
 else if(p==='/api/csrf')data={token:'synthetic',header:'X-CSRF-TOKEN'};
 else if(p==='/api/stores'){if(route.request().method()==='POST'){savedStore=route.request().postDataJSON();data={id:'test-store'};}else data=[];}
 else if(p==='/api/batches') {if(route.request().method()==='POST'){created=true;data={id:batch.id};}else data=created?[batch,...Array.from({length:49},(_,i)=>({...batch,id:"other-"+i}))]:[];}
 else if(p==='/api/batches/test-batch'){await new Promise(r=>setTimeout(r,250));if(failDetail){status=500;data={};}else data={...batch,tasks:[{id:'task',store_name:'Loja sintética',model:'Lexmark MX511de',serial:'TEST',status:'DONE',counter:123,collected_at:batch.created_at}]};}
 else if(p.endsWith('/send')){sends++;status=400;data={code:'MAIL_DISABLED'};}
 await route.fulfill({status,contentType:'application/json',body:JSON.stringify(data)});
 });
 await page.goto('http://127.0.0.1:'+server.address().port);
 await page.getByRole('button',{name:'Cadastrar loja'}).click();
 await page.getByLabel('Nome da loja',{exact:true}).fill('Loja sintética');
 await page.getByLabel('Modelo exato',{exact:true}).fill('Lexmark MX511de');
 await page.getByLabel('Número de série',{exact:true}).fill('TEST');
 assert.equal(await page.getByLabel('Leitura até (horas)').count(),0);
 await page.getByRole('button',{name:'Salvar',exact:true}).click();
 await page.getByRole('dialog').waitFor({state:'hidden'});
 assert.equal(savedStore.minute,0);
 await page.getByRole('button',{name:'Coletar todas as lojas agora'}).click();
 await page.getByRole('link',{name:'Baixar PDF consolidado'}).waitFor();
 assert.equal(await page.getByText('Loja sintética',{exact:true}).count(),1);
 assert.equal(await page.getByRole('button',{name:'Atualizações do app'}).count(),0);
 await page.getByLabel('E-mail destinatário',{exact:true}).fill('test@example.org');
 page.on('dialog',d=>d.accept());await page.getByRole('button',{name:'Enviar PDF por e-mail'}).click();
 await page.getByText('O envio ainda está desativado no servidor. A TI precisa configurar o SMTP.').waitFor();
 assert.equal(sends,1);
 await page.getByRole('button',{name:'Fechar coleta',exact:true}).click();
 await page.getByRole('dialog').waitFor({state:'hidden'});
 await page.getByRole('button',{name:'Ver coleta',exact:true}).first().click();
 await page.getByText('Carregando coleta…',{exact:true}).waitFor();
 await page.getByRole('link',{name:'Baixar PDF consolidado'}).waitFor();
 const dialog=page.getByRole('dialog',{name:'Resultado por loja'});
 assert.equal(await dialog.evaluate(el=>el.matches(':modal')),true);
 let bounds=await dialog.boundingBox();assert(bounds.y>=0&&bounds.y<720);
 await page.keyboard.press('Escape');await dialog.waitFor({state:'hidden'});
 failDetail=true;
 await page.getByRole('button',{name:'Ver coleta',exact:true}).first().click();
 await dialog.getByRole('alert').waitFor();
 assert.match(await dialog.getByRole('alert').innerText(),/Não foi possível carregar/);
 await page.getByRole('button',{name:'Fechar coleta',exact:true}).click();
 failDetail=false;await page.setViewportSize({width:375,height:720});
 await page.getByRole('button',{name:'Ver coleta',exact:true}).first().click();
 await page.getByRole('link',{name:'Baixar PDF consolidado'}).waitFor();
 bounds=await dialog.boundingBox();assert(bounds.x>=0&&bounds.width<=375&&bounds.y>=0);
 await page.getByRole('button',{name:'Fechar coleta',exact:true}).click();
 await page.route('**/api/stores*',route=>route.fulfill({contentType:'application/json',body:JSON.stringify([{id:'linked-store',name:'Loja vinculada',printer_model:'Lexmark MX511de',printer_serial:'TEST',enabled:false,send_day:1,send_hour:9,send_minute:0,last_seen:new Date().toISOString(),counter:null,collected_at:null,revoked:false}])}));
 await page.reload();await page.getByText('Gerenciar',{exact:true}).click();
 assert.equal(await page.getByRole('button',{name:'Coletor já vinculado'}).isDisabled(),true);
 await page.unroute('**/api/stores*');
 let scheduleBody;
 await page.route('**/api/stores/linked-store/schedule',async route=>{if(route.request().method()==='POST')scheduleBody=route.request().postDataJSON();await route.fulfill({contentType:'application/json',body:JSON.stringify(route.request().method()==='GET'?[]:{id:'schedule'})})});
 await page.getByRole('button',{name:'Agendar coleta',exact:true}).click();
 await page.getByLabel('Data e horário da coleta (Brasília)').fill('2026-12-20T14:37');
 await page.getByRole('button',{name:'Salvar agendamento'}).click();
 await page.getByRole('dialog').waitFor({state:'hidden'});
 assert.equal(scheduleBody.localTime,'2026-12-20T14:37');
 assert.deepEqual(errors,[]);
 console.log('Browser UI passed: request, minutes form, 50-row view button, immediate loading, visible dialog, API failure, Escape, mobile, PDF link and disabled SMTP; mocked API only.');
}finally{await browser.close();await new Promise(r=>server.close(r));}
