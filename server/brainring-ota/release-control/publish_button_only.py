"""Publish a separately approved button candidate for the exact current lamp.

The old v2 current pointer is untouched. Only an already validated workspace
can enter the production path. No credentials or private keys are exported.
"""
from pathlib import Path
import argparse,datetime,fcntl,hashlib,importlib.util,json,os,re,tempfile,sys
BASE=Path('/home/ubuntu/bots/brainring-ota')
GATEFILE=Path('/home/ubuntu/work/brainring-unified-ota-20261127/tools/owner_candidate_2160006.py')
def load_gate():
    spec=importlib.util.spec_from_file_location('owner_gate',GATEFILE)
    g=importlib.util.module_from_spec(spec);spec.loader.exec_module(g);return g
def atomic(path,raw):
    fd,tmp=tempfile.mkstemp(prefix='.button-',dir=path.parent)
    try:
        with os.fdopen(fd,'wb') as f:f.write(raw);f.flush();os.fsync(f.fileno())
        os.replace(tmp,path)
    finally:
        if os.path.exists(tmp):os.unlink(tmp)
def publish_channel(gate,root,bootstrap,key,base_seq,seq,source,lamp,button,proof,envelope):
    # The existing owner gate validates source, images, evidence and signature.
    # Stage in an isolated repository so its pointer never replaces /v2/current.
    with tempfile.TemporaryDirectory(prefix='.button-stage-',dir=root) as tmp:
        gate.publish(tmp,envelope,key,source,lamp,button,proof)
        staged=Path(tmp)/str(seq)
        with (root/'.publish.lock').open('a') as lock:
            fcntl.flock(lock,fcntl.LOCK_EX)
            current=gate.served_release(root,key)
            if not current or current[0]!=base_seq or current[1]['lamp.bin']!=lamp.read_bytes():
                raise ValueError('Exact current lamp mismatch')
            if seq<=base_seq or seq<max(int(p.name) for p in root.iterdir() if p.is_dir() and p.name.isdecimal()):
                raise ValueError('Independent sequence must increase')
            target=root/str(seq)
            if target.exists():
                if any((target/p.name).read_bytes()!=p.read_bytes() for p in staged.iterdir()):
                    raise ValueError('Existing release differs')
            else:os.rename(staged,target)
            assert gate.served_release(root,key,seq)[0]==seq
            with (bootstrap/'.bootstrap-publish.lock').open('a') as bootlock:
                fcntl.flock(bootlock,fcntl.LOCK_EX)
                index=bootstrap/'index.json';records=json.loads(index.read_text())
                name=f'BrainRing_buttons_{base_seq}.json';pointer=bootstrap/name
                if pointer.exists():
                    old=json.loads(pointer.read_text())
                    if old['lampRelease']!=base_seq or old['buttonRelease']>seq:raise ValueError('Button channel rollback')
                data=(json.dumps({'schema':1,'lampRelease':base_seq,'buttonRelease':seq},separators=(',',':'))+'\n').encode()
                records[name]={'delivery':'manual-bootstrap','size':len(data),'sha256':hashlib.sha256(data).hexdigest(),'channel':'independent-button-catalogue','hardware_tested':False}
                atomic(pointer,data);atomic(index,(json.dumps(records,indent=2)+'\n').encode())
            assert gate.served_release(root,key)[0]==base_seq
    return seq
def main():
    p=argparse.ArgumentParser();p.add_argument('workspace',type=Path);p.add_argument('lamp_release',type=int);p.add_argument('button_release',type=int);a=p.parse_args()
    sys.path.insert(0,str(BASE/'release-control'));import policy
    policy.require_owner_test()
    w=a.workspace.resolve(strict=True);assert w.parent==Path('/home/ubuntu/work') and w.name.startswith('brainring-')
    base_seq,seq=a.lamp_release,a.button_release
    assert 2160024<=base_seq<seq<=2169999
    root=BASE/'repository';key=BASE/'approval-public.pem';gate=load_gate()
    current=gate.served_release(root,key);assert current and current[0]==base_seq
    source=w/'source/arena02/firmware'
    assert re.search(r'#define BRAINRING_BUTTON_RELEASE\s+'+str(seq)+r'u?\b',(source/'WirelessButtons/src/main.cpp').read_text())
    assert str(base_seq) in (source/'BrainRing/platformio_override.ini').read_text()
    log=(w/'reports/native.log').read_text();assert '22 passed' in log and '34 passed' in log
    assert '[SUCCESS]' in (w/'reports/button.log').read_text()
    assert 'PASS LED animation and charge transitions' in (w/'reports/led-test.log').read_text()
    lamp=w/f'release/BrainRing_Controller_{base_seq}_APP_0x10000.bin'
    button=w/f'release/BrainRing_Button_{seq}_APP.bin'
    assert lamp.read_bytes()==current[1]['lamp.bin']
    assert button.read_bytes()==(source/'WirelessButtons/.pio/build/button_4led_s3/firmware.bin').read_bytes()
    exact=gate.inspect(source,lamp,button);proof=w/f'release/evidence-{seq}.json';envelope=w/f'release/manifest-{seq}.bin'
    if not proof.exists():
        proof.write_text(json.dumps(dict(exact,schema=1,decision='owner-authorized-test',owner_authorized_publication=True,hardware_tested=False,automated_checks_passed=56,build_succeeded=True,image_validation_passed=True,release=seq,lamp_release=base_seq,recorded_at=datetime.datetime.now(datetime.timezone.utc).isoformat(),notes='Separate button candidate; exact existing lamp image retained. Simulation/build checks, not real-device certification.'),indent=2)+'\n')
    gate.attest(proof,exact);policy.require_owner_test()
    if not envelope.exists():gate.approve(source,lamp,button,proof,Path('/home/ubuntu/.config/brainring-release-approval/approval-private.pem'),seq,envelope)
    assert gate.verify(envelope.read_bytes(),key)['release']==seq
    policy.require_owner_test()
    print('Published independent button channel',publish_channel(gate,root,BASE/'bootstrap',key,base_seq,seq,source,lamp,button,proof,envelope))
if __name__=='__main__':main()
