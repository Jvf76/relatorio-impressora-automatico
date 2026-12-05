"""Exercise exact configuration-write block with synthetic secrets, without root/SMTP/services."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from types import SimpleNamespace
from contextlib import redirect_stdout
import io

SOURCE=Path(__file__).resolve().parents[1]/'deployment/vm/configure-mail.py'
BLOCK=SOURCE.read_text().split("temp=p.with_name('server.env.smtp-new')",1)[1]
BLOCK="temp=p.with_name('server.env.smtp-new')"+BLOCK
class ConfigurationTests(unittest.TestCase):
 def apply(self, directory, fail=False, stale=False):
  root=Path(directory);p=root/'server.env';p.write_text('MAIL_ENABLED=false\n');p.chmod(0o600)
  backup=root/'backup';backup.mkdir();shutil.copy2(p,backup/'server.env')
  if stale:(root/'server.env.smtp-new').write_text('existing temporary file')
  calls=[]
  def run(args,**kw):
   calls.append(args)
   if fail and args[:2]==['systemctl','restart'] and kw.get('check'):raise subprocess.CalledProcessError(1,args)
   return SimpleNamespace(returncode=0)
  env={'p':p,'backup':backup,'os':os,'shutil':shutil,'subprocess':SimpleNamespace(run=run,DEVNULL=subprocess.DEVNULL),'time':SimpleNamespace(sleep=lambda _:None),'lines':['MAIL_ENABLED=true','SMTP_PASSWORD="synthetic-not-a-real-password"']}
  output=io.StringIO()
  with redirect_stdout(output):
   try:exec(compile(BLOCK,str(SOURCE),'exec'),env);result=True
   except SystemExit:result=False
  self.assertNotIn('synthetic-not-a-real-password',output.getvalue())
  return p,calls,result,output.getvalue()
 def test_success_permissions_and_restart(self):
  with tempfile.TemporaryDirectory() as d:
   p,calls,ok,_=self.apply(d)
   self.assertTrue(ok);self.assertIn('MAIL_ENABLED=true',p.read_text());self.assertEqual(p.stat().st_mode&0o777,0o600)
   self.assertFalse(p.with_name('server.env.smtp-new').exists());self.assertEqual(calls[0],['systemctl','restart','uai-printers'])
 def test_failure_restores_previous_configuration(self):
  with tempfile.TemporaryDirectory() as d:
   p,_,ok,out=self.apply(d,fail=True)
   self.assertFalse(ok);self.assertEqual(p.read_text(),'MAIL_ENABLED=false\n');self.assertIn('stage=RESTART_SERVICE',out)
 def test_existing_temporary_file_is_preserved(self):
  with tempfile.TemporaryDirectory() as d:
   p,_,ok,out=self.apply(d,stale=True)
   self.assertFalse(ok);self.assertEqual(p.with_name('server.env.smtp-new').read_text(),'existing temporary file');self.assertIn('stage=WRITE_ENV',out)
if __name__=='__main__':unittest.main()
