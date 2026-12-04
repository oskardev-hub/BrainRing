"""Local BrainRing release policy. The trusted build publisher calls this before publication.
No uploaded source or Telegram message is ever executed."""
import datetime,json,argparse,os,tempfile
from pathlib import Path
ROOT=Path(__file__).resolve().parent
FILE=ROOT/'policy.json'
def mode(policy,now=None):
    now=now or datetime.datetime.now(datetime.timezone.utc)
    expiry=datetime.datetime.fromisoformat(policy['auto_until'])
    if policy.get('firmware_mode')=='owner-authorized-test' and now<expiry:
        return 'owner-authorized-test'
    return 'device-tested'
def load():
    return json.loads(FILE.read_text())
def require_owner_test():
    if mode(load())!='owner-authorized-test':
        raise RuntimeError('Requires actual owner hardware-test approval; automatic test publication expired or disabled')
def manual():
    p=load();p['firmware_mode']='device-tested'
    fd,tmp=tempfile.mkstemp(dir=ROOT,prefix='.policy-')
    try:
        with os.fdopen(fd,'w') as f:json.dump(p,f,indent=2);f.write('\n');f.flush();os.fsync(f.fileno())
        os.replace(tmp,FILE)
    finally:
        if os.path.exists(tmp):os.unlink(tmp)
if __name__=='__main__':
    a=argparse.ArgumentParser();a.add_argument('command',choices=['status','manual','check-owner-test']);args=a.parse_args()
    if args.command=='manual':manual()
    if args.command=='check-owner-test':require_owner_test()
    print(mode(load()))
