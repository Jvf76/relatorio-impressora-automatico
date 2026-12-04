#!/usr/bin/env python3
"""First VM installation only; never changes existing Uai Suporte services."""
import datetime, getpass, hashlib, json, os, pathlib, shutil, socket, subprocess, sys, tempfile, time, pwd
P=pathlib.Path
DOMAIN='relatorioimpressoras.uaitelecom.com.br'
BASE=P('/opt/uai-printers'); DATA=P('/var/lib/uai-printers'); CONF=P('/etc/uai-printers')
NG=P('/etc/nginx/sites-available/uai-printers.conf'); LINK=P('/etc/nginx/sites-enabled/uai-printers.conf')
PG='/usr/lib/postgresql/16/bin/'
def run(*args, **kw): return subprocess.run(args,check=True,**kw)
def write(p,s,mode=0o644): p.write_text(s);p.chmod(mode)
def nginx_reload(): run('nginx','-t');run('systemctl','reload','nginx')
def port_free(port):
    with socket.socket() as s: s.bind(('127.0.0.1',port))
def http_config():
    return f'''server {{
 listen 80;
 server_name {DOMAIN};
 location ^~ /.well-known/acme-challenge/ {{ root /var/lib/uai-printers/acme; }}
 location / {{ return 404; }}
}}
'''
def main():
    if os.geteuid()!=0: sys.exit('Execute este instalador com sudo em terminal interativo.')
    bundle=P(__file__).resolve().parent
    if not sys.stdin.isatty(): sys.exit('Use um terminal interativo para digitar a senha com segurança.')
    for executable in ['nginx','certbot','systemctl','runuser','useradd','curl',PG+'initdb']:
        if not shutil.which(executable): sys.exit('Dependência ausente: '+executable)
    try: pwd.getpwnam('uai-printers')
    except KeyError: pass
    else: sys.exit('Conta uai-printers já existe. Revise a instalação anterior.')
    if shutil.disk_usage('/opt').free < 2*1024**3: sys.exit('Libere pelo menos 2 GiB antes da instalação.')
    for name,h in json.loads((bundle/'manifest.json').read_text()).items():
        if hashlib.sha256((bundle/name).read_bytes()).hexdigest()!=h: sys.exit('Integridade inválida: '+name)
    for p in [BASE,DATA,CONF,NG,LINK,P('/etc/systemd/system/uai-printers.service'),P('/etc/systemd/system/uai-printers-db.service'),P('/etc/letsencrypt/renewal-hooks/deploy/uai-printers-nginx')]:
        if p.exists() or p.is_symlink(): sys.exit('Instalação anterior/resíduo encontrado: '+str(p)+'. Não será sobrescrito.')
    if '131.0.112.23' not in socket.gethostbyname_ex(DOMAIN)[2]: sys.exit('Confira o DNS antes de instalar.')
    port_free(18081);port_free(55440)
    run('nginx','-t')
    email=input('E-mail administrativo para o certificado HTTPS: ').strip()
    if '@' not in email or any(c.isspace() for c in email): sys.exit('E-mail inválido.')
    password=getpass.getpass('Defina a senha do painel (mínimo 12 caracteres): ')
    if len(password)<12 or password!=getpass.getpass('Repita a senha: '): sys.exit('Senha inválida ou confirmação diferente.')
    backup=P('/var/backups/uai-printers')/datetime.datetime.now().strftime('%Y%m%d-%H%M%S')
    backup.mkdir(parents=True,mode=0o700)
    shutil.copytree('/etc/nginx',backup/'nginx',symlinks=True)
    print('Backup Nginx:',backup/'nginx')
    run('useradd','--system','--home-dir',str(DATA),'--shell','/usr/sbin/nologin','uai-printers')
    BASE.mkdir(); DATA.mkdir(mode=0o750);CONF.mkdir(mode=0o700)
    run('chown','uai-printers:uai-printers',str(DATA))
    shutil.copytree(bundle/'java',BASE/'java');shutil.copytree(bundle/'web',BASE/'web')
    shutil.copy2(bundle/'server.jar',BASE/'server.jar')
    # Hash password through stdin, never argv, environment, logs or plaintext files.
    with tempfile.TemporaryDirectory() as td:
        import zipfile
        with zipfile.ZipFile(BASE/'server.jar') as z:
            libs=[n for n in z.namelist() if n.startswith('BOOT-INF/lib/') and n.endswith('.jar')]
            for n in libs: z.extract(n,td)
        result=run(str(BASE/'java/bin/java'),'--class-path',td+'/BOOT-INF/lib/*',str(bundle/'HashStdin.java'),input=password+'\n',text=True,stdout=subprocess.PIPE)
        admin_hash=result.stdout.strip()
    del password
    if not admin_hash.startswith('$2') or len(admin_hash)!=60: sys.exit('Falha ao gerar hash.')
    import secrets
    dbpass=secrets.token_urlsafe(40)
    write(CONF/'server.env',f'''BIND_ADDRESS=127.0.0.1
PORT=18081
DATABASE_URL=jdbc:postgresql://127.0.0.1:55440/printers
POSTGRES_USER=uai-printers
POSTGRES_PASSWORD={dbpass}
ADMIN_LOGIN=admin
ADMIN_PASSWORD_HASH={admin_hash}
COOKIE_SECURE=true
MAIL_ENABLED=false
''',0o600)
    pw=DATA/'.pg-password';write(pw,dbpass+'\n',0o600);run('chown','uai-printers:uai-printers',str(pw))
    try: run('runuser','-u','uai-printers','--',PG+'initdb','-D',str(DATA/'postgres'),'--auth-local=peer','--auth-host=scram-sha-256','--pwfile='+str(pw))
    finally: pw.unlink(missing_ok=True)
    with (DATA/'postgres/postgresql.conf').open('a') as f: f.write("\nlisten_addresses='127.0.0.1'\nport=55440\nunix_socket_directories='/var/lib/uai-printers'\nshared_buffers='64MB'\nmax_connections=30\n")
    write(P('/etc/systemd/system/uai-printers-db.service'),f'''[Unit]
Description=Uai printer reports isolated PostgreSQL
After=network.target
[Service]
User=uai-printers
ExecStart={PG}postgres -D {DATA}/postgres
Restart=on-failure
MemoryMax=384M
NoNewPrivileges=true
ProtectSystem=strict
ReadWritePaths={DATA}
ProtectHome=true
[Install]
WantedBy=multi-user.target
''')
    write(P('/etc/systemd/system/uai-printers.service'),f'''[Unit]
Description=Uai printer reports API
After=network.target uai-printers-db.service
Requires=uai-printers-db.service
[Service]
User=uai-printers
WorkingDirectory={DATA}
EnvironmentFile={CONF}/server.env
ExecStart={BASE}/java/bin/java -Xms64m -Xmx384m -jar {BASE}/server.jar
Restart=on-failure
RestartSec=10
MemoryMax=768M
CPUQuota=100%
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectHome=true
ProtectSystem=strict
ReadWritePaths={DATA}
[Install]
WantedBy=multi-user.target
''')
    run('systemctl','daemon-reload');run('systemctl','enable','--now','uai-printers-db')
    for i in range(30):
        if subprocess.run([PG+'pg_isready','-h','127.0.0.1','-p','55440'],stdout=subprocess.DEVNULL).returncode==0: break
        time.sleep(1)
    run('runuser','-u','uai-printers','--',PG+'createdb','-h',str(DATA),'-p','55440','printers')
    run('systemctl','enable','--now','uai-printers')
    for i in range(60):
        check=subprocess.run(['curl','--fail','--silent','http://127.0.0.1:18081/api/csrf'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        if check.returncode==0: break
        time.sleep(1)
    else: raise RuntimeError('API não ficou disponível; confira journalctl -u uai-printers.')
    (DATA/'acme').mkdir(mode=0o755);DATA.chmod(0o751)
    write(NG,http_config());LINK.symlink_to(NG)
    try: nginx_reload()
    except Exception:
        LINK.unlink();NG.unlink();raise
    # Webroot certbot does not edit other virtual hosts. HTTP validation requires external TCP 80.
    run('certbot','certonly','--webroot','-w',str(DATA/'acme'),'-d',DOMAIN,'--non-interactive','--agree-tos','--email',email)
    tls=(bundle/'nginx.conf').read_text()
    write(NG,tls)
    try: nginx_reload()
    except Exception:
        write(NG,http_config());nginx_reload();raise
    hook=P('/etc/letsencrypt/renewal-hooks/deploy/uai-printers-nginx')
    hook.parent.mkdir(parents=True,exist_ok=True)
    write(hook,'#!/bin/sh\n/usr/sbin/nginx -t && /bin/systemctl reload nginx\n',0o755)
    run('curl','--fail','--silent','--show-error','--resolve',DOMAIN+':443:127.0.0.1','https://'+DOMAIN+'/api/csrf',stdout=subprocess.DEVNULL)
    print('HTTPS validado. Painel: https://'+DOMAIN+' | usuário: admin | e-mail desativado.')
    print('Logs: sudo journalctl -u uai-printers -u uai-printers-db. Configuração protegida em /etc/uai-printers/server.env')
if __name__=='__main__':
    try: main()
    except Exception as error:
        print('Etapa interrompida: '+type(error).__name__,file=sys.stderr)
        print('Preparação interrompida. Não repita sem revisar o estado. Os sites anteriores não foram substituídos.',file=sys.stderr)
        raise SystemExit(1)
