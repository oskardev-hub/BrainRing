"""Keep current + three preceding signed releases and Android APKs.
Use the same locks as the publishers. Only numbered OTA release directories
and canonical Android release files are in scope; no source or bootstrap USB data."""
from pathlib import Path
import fcntl,json,re,shutil,os,tempfile
BASE=Path(__file__).resolve().parent.parent
def atomic(p,data):
    fd,tmp=tempfile.mkstemp(prefix='.retention-',dir=p.parent)
    try:
        with os.fdopen(fd,'w') as f:json.dump(data,f,indent=2);f.write('\n');f.flush();os.fsync(f.fileno())
        os.replace(tmp,p)
    finally:
        if os.path.exists(tmp):os.unlink(tmp)
def run():
    root=BASE/'repository';b=BASE/'bootstrap'
    with (root/'.publish.lock').open('a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX)
        current=json.loads((root/'current.json').read_text())['release']
        dirs=sorted((int(p.name),p) for p in root.iterdir() if p.is_dir() and not p.is_symlink() and re.fullmatch(r'[1-9][0-9]{0,9}',p.name) and int(p.name)<=current)
        keep=dirs[-4:]
        assert keep and keep[-1][0]==current
        import sys;sys.path.insert(0,str(BASE))
        from release_gate import served_release
        for seq,p in keep:assert served_release(root,BASE/'approval-public.pem',seq)[0]==seq
        for seq,p in dirs[:-4]:shutil.rmtree(p);print('Removed old OTA',seq)
        print('Retained OTA:',[seq for seq,p in keep])
    with (b/'.bootstrap-publish.lock').open('a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX)
        latest=json.loads((b/'BrainRing_Android_latest.json').read_text())
        index=b/'index.json';records=json.loads(index.read_text())
        files=[]
        for name,r in records.items():
            match=re.fullmatch(r'BrainRing_[0-9]+\.[0-9]+\.[0-9]+_Android([0-9]+)\.apk',name)
            if match and int(match[1])<=latest['versionCode'] and r.get('channel')=='manual-app-release':
                p=b/name
                if p.is_file() and not p.is_symlink():files.append((int(match[1]),p))
        files.sort();keep=files[-4:]
        assert keep and keep[-1][1].name==latest['path'].split('/')[-1]
        from hashlib import sha256
        for _,p in keep:assert sha256(p.read_bytes()).hexdigest()==records[p.name]['sha256']
        for _,p in files[:-4]:records.pop(p.name)
        atomic(index,records)
        for code,p in files[:-4]:p.unlink();print('Removed old APK',code)
        print('Retained APK:',[code for code,p in keep])
if __name__=='__main__':run()
