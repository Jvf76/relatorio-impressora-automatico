import { chromium } from '../../frontend/node_modules/playwright/index.mjs';
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { resolve, extname } from 'node:path';
import assert from 'node:assert/strict';

const root = resolve('frontend/dist');
const server = createServer(async (req, res) => {
  try {
    const file = resolve(root, req.url === '/' ? 'index.html' : req.url.slice(1));
    if (!file.startsWith(root + '/')) throw Error();
    res.setHeader('Content-Type', extname(file) === '.js' ? 'text/javascript' : extname(file) === '.css' ? 'text/css' : 'text/html');
    res.end(await readFile(file));
  } catch { res.writeHead(404); res.end(); }
});
await new Promise(r => server.listen(0, '127.0.0.1', r));
const browser = await chromium.launch({ headless: true, executablePath: process.env.CHROMIUM_PATH });
try {
  const context = await browser.newContext();
  let authenticated = true, logoutFails = false, slowStores = false, releaseStores;
  const sensitiveStore = 'Private synthetic store';
  const activation = 'synthetic-activation-secret-not-a-real-token';
  await context.route('**/api/**', async route => {
    const p = new URL(route.request().url()).pathname;
    let status = 200, data = {};
    if (p === '/api/csrf') data = { token: 'synthetic-csrf', header: 'X-CSRF-TOKEN' };
    else if (p === '/api/login') { authenticated = true; status = 204; }
    else if (p === '/api/logout') { if (logoutFails) status = 503; else { authenticated = false; status = 204; } }
    else if (!authenticated) status = 401;
    else if (p === '/api/me') data = { name: 'synthetic-admin' };
    else if (p === '/api/stores') {
      data = [{ id: 'store-1', name: sensitiveStore, printer_model: 'Lexmark MX511de', printer_serial: 'PRIVATE-SERIAL', revoked: null }];
      if (slowStores) { slowStores = false; await new Promise(r => { releaseStores = r; }); }
    } else if (p.endsWith('/activation')) data = { token: activation };
    else if (p === '/api/mail/status') data = { enabled: false };
    else data = [];
    await route.fulfill({ status, contentType: 'application/json', body: status === 204 ? '' : JSON.stringify(data) });
  });
  const url = 'http://127.0.0.1:' + server.address().port;
  const page = await context.newPage();
  await page.goto(url);
  await page.getByText(sensitiveStore, { exact: true }).waitFor();
  await page.getByText('Gerenciar', { exact: true }).click();
  await page.getByRole('button', { name: 'Gerar ativação', exact: true }).click();
  await page.getByLabel('Token temporário').waitFor();
  authenticated = false;
  // Real app polling must discard protected UI after an API rejects the session.
  await page.getByRole('heading', { name: 'Acesso administrativo' }).waitFor({ timeout: 9000 });
  assert.equal(await page.getByLabel('Token temporário').count(), 0);
  assert.equal(await page.getByText(sensitiveStore, { exact: true }).count(), 0);
  assert.equal((await page.content()).includes(activation), false);

  authenticated = true; await page.reload();
  await page.getByText(sensitiveStore, { exact: true }).waitFor();
  const other = await context.newPage(); await other.goto(url);
  await other.getByText(sensitiveStore, { exact: true }).waitFor();
  await page.getByRole('button', { name: 'Sair', exact: true }).click();
  await other.getByRole('heading', { name: 'Acesso administrativo' }).waitFor({ timeout: 2000 });
  assert.equal(await other.getByText(sensitiveStore, { exact: true }).count(), 0);

  authenticated = true; logoutFails = true; await page.reload();
  await page.getByText(sensitiveStore, { exact: true }).waitFor();
  await page.getByRole('button', { name: 'Sair', exact: true }).click();
  await page.getByRole('heading', { name: 'Acesso administrativo' }).waitFor();
  await page.getByText('Não foi possível confirmar a saída no servidor', { exact: false }).waitFor();
  assert.equal(await page.getByText(sensitiveStore, { exact: true }).count(), 0);

  logoutFails = false; authenticated = true; slowStores = true; await page.reload();
  await page.getByRole('button', { name: 'Sair', exact: true }).waitFor();
  await page.waitForFunction(() => document.querySelector('header') !== null);
  for (let i=0; !releaseStores && i<100; i++) await new Promise(r=>setTimeout(r,10));
  assert(releaseStores);
  await page.getByRole('button', { name: 'Sair', exact: true }).click();
  releaseStores();
  await page.getByRole('heading', { name: 'Acesso administrativo' }).waitFor();
  assert.equal(await page.getByText(sensitiveStore, { exact: true }).count(), 0);
  console.log('PASS: 401 clears inventory/token; cross-tab logout; failed logout clears local UI with warning; late response cannot restore protected UI. Synthetic API only.');
} finally { await browser.close(); await new Promise(r => server.close(r)); }
