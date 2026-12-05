#!/usr/bin/env python3
"""Configure central SMTP interactively; never transmit a message here."""
import os,getpass,pathlib,subprocess,datetime,shutil,smtplib,ssl,time
if os.geteuid()!=0:raise SystemExit('Execute com sudo em terminal interativo.')
p=pathlib.Path('/etc/uai-printers/server.env')
if not p.is_file():raise SystemExit('Servidor não instalado.')
print('SMTP: mx1.uaitelecom.com.br:587; STARTTLS obrigatório; validação TLS habilitada.')
user=input('Usuário/remetente [relatorioimpressoras@uaitelecom.com.br]: ').strip() or 'relatorioimpressoras@uaitelecom.com.br'
if '@' not in user or any(c in user for c in '\r\n"\\ '):raise SystemExit('E-mail inválido.')
password=getpass.getpass('Senha SMTP (não será exibida): ')
if not password or any(c in password for c in '\r\n\0'):raise SystemExit('Senha inválida.')
if input('Habilitar envio manual e automático dos agendamentos? Digite HABILITAR: ')!='HABILITAR':raise SystemExit('Nenhuma alteração aplicada.')
print('Verificando certificado TLS e autenticação SMTP. Nenhuma mensagem será enviada...')
try:
 with smtplib.SMTP('mx1.uaitelecom.com.br',587,timeout=15) as smtp:
  smtp.ehlo();smtp.starttls(context=ssl.create_default_context());smtp.ehlo()
  smtp.login(user,password)
except smtplib.SMTPAuthenticationError:
 raise SystemExit('Usuário ou senha recusados pelo SMTP. Nenhuma configuração foi alterada.')
except Exception as e:
 raise SystemExit('Não foi possível validar o SMTP ('+type(e).__name__+'). Nenhuma configuração foi alterada.')
print('Certificado e autenticação SMTP confirmados.')
# Existing per-store monthly delivery must not accidentally become enabled.
r=subprocess.run(['runuser','-u','uai-printers','--','/usr/lib/postgresql/16/bin/psql','-h','/var/lib/uai-printers','-p','55440','-d','printers','-tAc','SELECT count(*) FROM store WHERE enabled'],check=True,capture_output=True,text=True)
if r.stdout.strip()!='0':raise SystemExit('Desative os agendamentos individuais das lojas antes de habilitar o SMTP consolidado.')
backup=pathlib.Path('/var/backups/uai-printers')/('smtp-'+datetime.datetime.now().strftime('%Y%m%d-%H%M%S'))
backup.mkdir(mode=0o700,parents=True);shutil.copy2(p,backup/'server.env')
keys={'SMTP_HOST','SMTP_PORT','SMTP_USER','SMTP_PASSWORD','MAIL_FROM','MAIL_ENABLED','UAI_LEGACY_MAIL_ENABLED'}
lines=[line for line in p.read_text().splitlines() if line.split('=',1)[0] not in keys]
def quote(v):return '"'+v.replace('\\','\\\\').replace('"','\\"')+'"'
lines+=['SMTP_HOST=mx1.uaitelecom.com.br','SMTP_PORT=587','SMTP_USER='+quote(user),'SMTP_PASSWORD='+quote(password),'MAIL_FROM='+quote(user),'MAIL_ENABLED=true','UAI_LEGACY_MAIL_ENABLED=false']
temp=p.with_name('server.env.smtp-new')
temp_created=False
stage='WRITE_ENV'
try:
 with open(temp,'x',opener=lambda path,flags:os.open(path,flags,0o600)) as f:
  temp_created=True
  f.write('\n'.join(lines)+'\n');f.flush();os.fsync(f.fileno())
 stage='REPLACE_ENV'
 os.replace(temp,p)
 stage='RESTART_SERVICE'
 subprocess.run(['systemctl','restart','uai-printers'],check=True)
 stage='CHECK_API'
 for _ in range(60):
  if subprocess.run(['curl','--noproxy','*','--fail','--silent','http://127.0.0.1:18081/api/csrf'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL).returncode==0:break
  time.sleep(1)
 else:raise RuntimeError('API_NOT_READY')
except Exception as e:
 print('SMTP_APPLY_FAILED stage='+stage+' type='+type(e).__name__+' errno='+str(getattr(e,'errno',None)))
 shutil.copy2(backup/'server.env',p)
 subprocess.run(['systemctl','restart','uai-printers'],check=False)
 raise SystemExit('Falha ao aplicar SMTP. Configuração anterior restaurada; consulte a TI.')
finally:
 if temp_created and temp.exists():temp.unlink()
print('SMTP configurado e API disponível. Nenhuma mensagem de teste enviada; valide depois pelo painel.')
