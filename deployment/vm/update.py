#!/usr/bin/env python3
"""Update only this application's jar and web assets; additive migrations via Flyway."""
import os, pathlib, subprocess, shutil, datetime, time, json, hashlib
P=pathlib.Path
root=P('/opt/uai-printers');bundle=P(__file__).resolve().parent
nginx=P('/etc/nginx/sites-available/uai-printers.conf')

def run(*args,**kw):return subprocess.run(args,check=True,**kw)
def ready():
 for _ in range(60):
  if subprocess.run(['curl','--noproxy','*','--fail','--silent','http://127.0.0.1:18081/api/csrf'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0:return True
  time.sleep(1)
 return False
if os.geteuid()!=0:raise SystemExit('Execute com sudo.')
if not (root/'server.jar').is_file():raise SystemExit('Instalação do servidor não encontrada.')
for name,h in json.loads((bundle/'manifest.json').read_text()).items():
 if hashlib.sha256((bundle/name).read_bytes()).hexdigest()!=h:raise SystemExit('Integridade inválida: '+name)
backup=P('/var/backups/uai-printers')/('update-'+datetime.datetime.now().strftime('%Y%m%d-%H%M%S'))
backup.mkdir(mode=0o700,parents=True)
shutil.copy2(root/'server.jar',backup/'server.jar');shutil.copytree(root/'web',backup/'web')
if (bundle/'nginx.conf').exists():
 if not nginx.is_file():raise SystemExit('Virtual host do projeto não encontrado; nenhuma alteração aplicada.')
 shutil.copy2(nginx,backup/'nginx.conf')
# Stop API so the DB snapshot and application backup refer to the same moment.
run('systemctl','stop','uai-printers')
try:
 with (backup/'database.dump').open('wb') as f:
  run('runuser','-u','uai-printers','--','/usr/lib/postgresql/16/bin/pg_dump','-h','/var/lib/uai-printers','-p','55440','-Fc','printers',stdout=f)
 shutil.copy2(bundle/'server.jar',root/'server.jar.new');os.replace(root/'server.jar.new',root/'server.jar')
 run('systemctl','start','uai-printers')
 if not ready():raise RuntimeError('API indisponível após atualizar.')
 shutil.copytree(bundle/'web/assets',root/'web/assets',dirs_exist_ok=True)
 shutil.copy2(bundle/'web/index.html',root/'web/index.html.new');os.replace(root/'web/index.html.new',root/'web/index.html')
 if (bundle/'nginx.conf').exists():
  shutil.copy2(bundle/'nginx.conf',nginx.with_suffix('.conf.new'));os.replace(nginx.with_suffix('.conf.new'),nginx)
  run('nginx','-t');run('systemctl','reload','nginx')
 run('curl','--noproxy','*','--fail','--silent','--show-error','--resolve','relatorioimpressoras.uaitelecom.com.br:443:127.0.0.1','https://relatorioimpressoras.uaitelecom.com.br/api/csrf',stdout=subprocess.DEVNULL)
 print('Atualização concluída. Backup:',backup)
 print('Configuração SMTP e agendamentos preservados. Nenhum envio de teste ou instalação Windows foi solicitado.')
except Exception:
 if (backup/'nginx.conf').exists():
  shutil.copy2(backup/'nginx.conf',nginx)
  run('nginx','-t');run('systemctl','reload','nginx')
 run('systemctl','stop','uai-printers');shutil.copy2(backup/'server.jar',root/'server.jar');shutil.copytree(backup/'web',root/'web',dirs_exist_ok=True);run('systemctl','start','uai-printers')
 print('Versão anterior restaurada. Migrações são aditivas; backup do banco preservado em',backup)
 print('API anterior disponível:',ready())
 raise SystemExit(1)
