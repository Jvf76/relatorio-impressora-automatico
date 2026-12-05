"""Validate the real vhost in an isolated, unprivileged Nginx with synthetic files."""
import http.server
import pathlib
import socket
import ssl
import subprocess
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[1]

def port():
    with socket.socket() as sock:
        sock.bind(('127.0.0.1', 0))
        return sock.getsockname()[1]

class Api(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(401)
        self.end_headers()
    def log_message(self, *_):
        pass

class NginxSecurityTest(unittest.TestCase):
    def test_sensitive_files_blocked_and_tls_headers_preserved(self):
        with tempfile.TemporaryDirectory(prefix='printer-nginx-test-') as temporary:
            base = pathlib.Path(temporary)
            web = base / 'web'
            (web / 'assets').mkdir(parents=True)
            (web / '.git').mkdir()
            (web / 'index.html').write_text('Synthetic login')
            (web / 'assets/app.js').write_text('/* synthetic public JS */')
            forbidden = ['.env', '.git/config', 'backup.sql', 'server.jar', 'assets/app.js.map', 'assets/debug.log']
            for name in forbidden:
                (web / name).write_text('SYNTHETIC_SECRET_MUST_NOT_BE_SERVED')
            subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1', '-subj', '/CN=localhost', '-addext', 'subjectAltName=IP:127.0.0.1', '-keyout', str(base/'key.pem'), '-out', str(base/'cert.pem')], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            api = http.server.ThreadingHTTPServer(('127.0.0.1', 0), Api)
            threading.Thread(target=api.serve_forever, daemon=True).start()
            tls_port = port()
            config = (ROOT/'deployment/vm/nginx.conf').read_text()
            config = config.replace('listen 80;', f'listen 127.0.0.1:{port()};').replace('listen 443 ssl;', f'listen 127.0.0.1:{tls_port} ssl;')
            config = config.replace('/opt/uai-printers/web', str(web)).replace('/etc/letsencrypt/live/relatorioimpressoras.uaitelecom.com.br/fullchain.pem', str(base/'cert.pem')).replace('/etc/letsencrypt/live/relatorioimpressoras.uaitelecom.com.br/privkey.pem', str(base/'key.pem'))
            config = config.replace('/var/log/nginx/uai-printers-error.log', str(base/'error.log')).replace('127.0.0.1:18081', f'127.0.0.1:{api.server_port}')
            (base/'nginx.conf').write_text(f'pid {base}/nginx.pid; error_log {base}/error.log; events {{ worker_connections 64; }} http {{ access_log off; include /etc/nginx/mime.types; {config} }}')
            subprocess.run(['nginx', '-p', str(base)+'/', '-c', str(base/'nginx.conf'), '-t'], check=True, capture_output=True)
            process = subprocess.Popen(['nginx', '-p', str(base)+'/', '-c', str(base/'nginx.conf'), '-g', 'daemon off;'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), urllib.request.HTTPSHandler(context=ssl.create_default_context(cafile=str(base/'cert.pem'))))
            def get(path):
                try:
                    with opener.open(f'https://127.0.0.1:{tls_port}'+path, timeout=2) as response:
                        return response.status, response.headers, response.read()
                except urllib.error.HTTPError as response:
                    return response.code, response.headers, response.read()
            try:
                for _ in range(60):
                    try:
                        status, headers, body = get('/')
                        break
                    except urllib.error.URLError:
                        time.sleep(.05)
                else:
                    self.fail('Isolated Nginx did not start')
                self.assertEqual(status, 200)
                self.assertIn(b'Synthetic login', body)
                self.assertEqual(headers['X-Frame-Options'], 'DENY')
                self.assertEqual(headers['Referrer-Policy'], 'same-origin')
                self.assertIn("form-action 'self'", headers['Content-Security-Policy'])
                self.assertNotIn('/', headers['Server'])
                self.assertEqual(get('/assets/app.js')[0], 200)
                for path in forbidden+['admin', 'actuator/env', 'unknown', 'assets/missing.js']:
                    status, _, body = get('/'+path)
                    self.assertEqual(status, 404, path)
                    self.assertNotIn(b'SYNTHETIC_SECRET', body)
                self.assertEqual(get('/api/stores')[0], 401)
            finally:
                process.terminate()
                process.wait(timeout=5)
                api.shutdown()
                api.server_close()

if __name__ == '__main__':
    unittest.main()
