#!/usr/bin/env python3
"""Configure central SMTP interactively; never transmit a message here."""
import os,getpass,pathlib,subprocess,datetime,shutil
if os.geteuid()!=0:raise SystemExit('Execute com sudo em terminal interativo.')
p=pathlib.Path('/etc/uai-printers/server.env')
if not p.is_file():raise SystemExit('Servidor não instalado.')
print('SMTP: mx1.uaitelecom.com.br:587; STARTTLS obrigatório; validação TLS habilitada.')
user=input('Usuário/remetente [uaisuporte@uaitelecom.com.br]: ').strip() or 'uaisuporte@uaitelecom.com.br'
if '@' not in user or any(c in user for c in '\r\n"\\ '):raise SystemExit('E-mail inválido.')
password=getpass.getpass('Senha SMTP (não será exibida): ')
if not password or any(c in password for c in '\r\n\0'):raise SystemExit('Senha inválida.')
if input('Habilitar o envio manual pelo painel? Digite HABILITAR: ')!='HABILITAR':raise SystemExit('Nenhuma alteração aplicada.')
# Existing per-store monthly delivery must not accidentally become enabled.
r=subprocess.run(['runuser','-u','uai-printers','--','/usr/lib/postgresql/16/bin/psql','-h','/var/lib/uai-printers','-p','55440','-d','printers','-tAc','SELECT count(*) FROM store WHERE enabled'],check=True,capture_output=True,text=True)
if r.stdout.strip()!='0':raise SystemExit('Desative os agendamentos individuais das lojas antes de habilitar o SMTP consolidado.')
backup=pathlib.Path('/var/backups/uai-printers')/('smtp-'+datetime.datetime.now().strftime('%Y%m%d-%H%M%S'))
backup.mkdir(mode=0o700,parents=True);shutil.copy2(p,backup/'server.env')
keys={'SMTP_HOST','SMTP_PORT','SMTP_USER','SMTP_PASSWORD','MAIL_FROM','MAIL_ENABLED'}
lines=[line for line in p.read_text().splitlines() if line.split('=',1)[0] not in keys]
def quote(v):return '"'+v.replace('\\','\\\\').replace('"','\\"').replace('$','\\$').replace('`','\\`')+'"'
lines+=['SMTP_HOST=mx1.uaitelecom.com.br','SMTP_PORT=587','SMTP_USER='+quote(user),'SMTP_PASSWORD='+quote(password),'MAIL_FROM='+quote(user),'MAIL_ENABLED=true']
p.write_text('\n'.join(lines)+'\n');p.chmod(0o600)
subprocess.run(['systemctl','restart','uai-printers'],check=True)
print('SMTP configurado. Nenhuma mensagem enviada por este procedimento; valide depois pelo painel.')
