#!/usr/bin/env python3
"""Run interactive SMTP setup; persist only fixed diagnostic codes, never terminal output."""
import builtins
import datetime
import getpass
import json
import os
from pathlib import Path
import runpy
import signal
import tempfile

if os.geteuid() != 0:
    raise SystemExit('Execute com sudo em terminal interativo.')
fd, name = tempfile.mkstemp(prefix='uai-smtp-diagnostico-', suffix='.json')
os.fchmod(fd, 0o644)  # Only fixed codes/time, safe for the operator to read.
events = []
def record(code):
    events.append({'at': datetime.datetime.now(datetime.timezone.utc).isoformat(), 'code': code})
    data = json.dumps(events, indent=2).encode()
    os.lseek(fd, 0, os.SEEK_SET)
    os.write(fd, data)
    os.ftruncate(fd, len(data))
    os.fsync(fd)

original_input, original_password, original_print = builtins.input, getpass.getpass, builtins.print

def ask(prompt=''):
    record('AWAITING_CONFIRMATION' if 'HABILITAR' in prompt else 'AWAITING_ACCOUNT')
    return original_input(prompt)

def password(prompt='Password: ', stream=None):
    record('AWAITING_SMTP_PASSWORD')
    return original_password(prompt, stream)

def output(*args, **kwargs):
    if args and isinstance(args[0], str):
        if args[0].startswith('Verificando certificado TLS'):
            record('SMTP_VALIDATION_STARTED')
        elif args[0] == 'Certificado e autenticação SMTP confirmados.':
            record('SMTP_AUTHENTICATION_OK')
    original_print(*args, **kwargs)

def interrupted(signum, frame):
    record('TERMINAL_INTERRUPTED')
    raise SystemExit(130)

codes = {
    'Nenhuma alteração aplicada.': 'CONFIRMATION_NOT_ACCEPTED',
    'E-mail inválido.': 'ACCOUNT_INVALID',
    'Senha inválida.': 'PASSWORD_INPUT_INVALID',
    'Servidor não instalado.': 'SERVER_NOT_INSTALLED',
    'Usuário ou senha recusados pelo SMTP. Nenhuma configuração foi alterada.': 'SMTP_AUTHENTICATION_REJECTED',
    'Desative os agendamentos individuais das lojas antes de habilitar o SMTP consolidado.': 'LEGACY_SCHEDULE_BLOCK',
    'Falha ao aplicar SMTP. Configuração anterior restaurada; consulte a TI.': 'APPLY_FAILED_ROLLED_BACK',
}
record('STARTED')
original_print('Diagnóstico sem senhas:', name)
signal.signal(signal.SIGHUP, interrupted)
signal.signal(signal.SIGTERM, interrupted)
builtins.input, getpass.getpass, builtins.print = ask, password, output
result = 1
try:
    runpy.run_path(str(Path(__file__).with_name('configure-mail.py')), run_name='__main__')
    record('CONFIGURATION_APPLIED')
    result = 0
except SystemExit as e:
    record(codes.get(str(e.code), 'CONFIGURATION_NOT_APPLIED'))
    original_print(e.code)
except (KeyboardInterrupt, EOFError):
    record('USER_CANCELLED')
    original_print('Configuração interrompida. Diagnóstico preservado.')
except Exception:
    record('UNEXPECTED_SETUP_FAILURE')
    original_print('A configuração falhou. Diagnóstico preservado; informe à TI.')
finally:
    builtins.input, getpass.getpass, builtins.print = original_input, original_password, original_print
    os.close(fd)
original_print('Resultado:', result, '| Diagnóstico:', name)
raise SystemExit(result)
