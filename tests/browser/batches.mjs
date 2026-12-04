import {chromium} from '../../frontend/node_modules/playwright/index.mjs';
import {createServer} from 'node:http';import {readFile} from 'node:fs/promises';import {resolve,extname} from 'node:path';import assert from 'node:assert/strict';
const root=resolve('frontend/dist');
const server=createServer(async(req,res)=>{try{const name=req.url==='/'?'index.html':req.url.slice(1);const path=resolve(root,name);if(!path.startsWith(root+'/'))throw Error();const data=await readFile(path);res.setHeader('Content-Type',extname(path)==='.js'?'text/javascript':extname(path)==='.css'?'text/css':'text/html');res.end(data);}catch{res.writeHead(404);res.end();}});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});
try{
 const page=await browser.newPage();let created=false;let savedStore=null;let sends=0;const errors=[];page.on('pageerror',e=>errors.push(e.message));
 const batch={id:'test-batch',created_at:new Date().toISOString(),deadline:new Date(Date.now()+300000).toISOString(),status:'READY',recipient:null,sent_at:null};
 await page.route('**/api/**',async route=>{const p=new URL(route.request().url()).pathname;let data={};let status=200;
 if(p==='/api/me')data={name:'test'};
 else if(p==='/api/csrf')data={token:'synthetic',header:'X-CSRF-TOKEN'};
 else if(p==='/api/stores'){if(route.request().method()==='POST'){savedStore=route.request().postDataJSON();data={id:'test-store'};}else data=[];}
 else if(p==='/api/batches') {if(route.request().method()==='POST'){created=true;data={id:batch.id};}else data=created?[batch]:[];}
 else if(p==='/api/batches/test-batch')data={...batch,tasks:[{id:'task',store_name:'Loja sintética',model:'Lexmark MX511de',serial:'TEST',status:'DONE',counter:123,collected_at:batch.created_at}]};
 else if(p.endsWith('/send')){sends++;status=400;data={code:'MAIL_DISABLED'};}
 await route.fulfill({status,contentType:'application/json',body:JSON.stringify(data)});
 });
 await page.goto('http://127.0.0.1:'+server.address().port);
 await page.getByRole('button',{name:'Cadastrar loja'}).click();
 await page.getByLabel('Nome da loja',{exact:true}).fill('Loja sintética');
 await page.getByLabel('Modelo exato',{exact:true}).fill('Lexmark MX511de');
 await page.getByLabel('Número de série',{exact:true}).fill('TEST');
 await page.getByLabel('Minutos',{exact:true}).fill('30');
 await page.getByRole('button',{name:'Salvar',exact:true}).click();
 await page.getByRole('dialog').waitFor({state:'hidden'});
 assert.equal(savedStore.minute,30);
 await page.getByRole('button',{name:'Coletar todas as lojas agora'}).click();
 await page.getByRole('link',{name:'Baixar PDF consolidado'}).waitFor();
 assert.equal(await page.getByText('Loja sintética',{exact:true}).count(),1);
 assert.equal(await page.getByRole('button',{name:'Atualizações do app'}).count(),0);
 await page.getByLabel('E-mail destinatário',{exact:true}).fill('test@example.org');
 page.on('dialog',d=>d.accept());await page.getByRole('button',{name:'Enviar PDF por e-mail'}).click();
 await page.getByText('O envio ainda está desativado no servidor. A TI precisa configurar o SMTP.').waitFor();
 assert.equal(sends,1);assert.deepEqual(errors,[]);
 console.log('Browser UI passed: request, per-store result, PDF link, disabled-mail feedback; mocked API only, no SMTP.');
}finally{await browser.close();await new Promise(r=>server.close(r));}
