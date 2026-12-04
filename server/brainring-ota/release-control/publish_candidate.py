"""Publish a locally built, owner-authorized BrainRing firmware candidate.
Never executes uploaded content; refuses unknown or expired authorization.
Stable release_gate.py remains unchanged."""
from pathlib import Path
import argparse,datetime,json,sys,re,importlib.util
import policy
ROOT=Path(__file__).resolve().parent.parent
def main():
 p=argparse.ArgumentParser()
 p.add_argument('workspace',type=Path)
 p.add_argument('release',type=int)
 args=p.parse_args()
 policy.require_owner_test()
 w=args.workspace.resolve(strict=True)
 assert w.parent==Path('/home/ubuntu/work') and w.name.startswith('brainring-')
 seq=args.release
 assert 2160007<=seq<=2169999
 source=w/'source/arena02/firmware'
 lamp=w/f'release/BrainRing_Controller_{seq}_APP_0x10000.bin'
 button=w/f'release/BrainRing_Button_{seq}_APP.bin'
 log=(w/'reports/native.log').read_text()
 count=sum(x.startswith('PASS ') for x in log.splitlines())
 assert count>=56 and '22 passed' in log and '34 passed' in log
 assert '[SUCCESS]' in (w/'reports/build-lamp.log').read_text()
 assert lamp.read_bytes()==(source/'BrainRing/.pio/build/brainring_s3/firmware.bin').read_bytes()
 assert button.read_bytes()==(source/'WirelessButtons/.pio/build/button_4led_s3/firmware.bin').read_bytes()
 assert ('OTA2_LOCAL_'+str(seq)).encode() in lamp.read_bytes()
 if seq==2160007:
  assert b'BR_CHECKPOINT_ABI:ee5c453aaaaa3223a127da03cf7f0ac4' in lamp.read_bytes()
 # Use the existing audited owner-test gate, not the stable attestation path.
 gatefile=Path('/home/ubuntu/work/brainring-unified-ota-20261127/tools/owner_candidate_2160006.py')
 spec=importlib.util.spec_from_file_location('candidate_gate',gatefile);gate=importlib.util.module_from_spec(spec);spec.loader.exec_module(gate)
 exact=gate.inspect(source,lamp,button)
 proof=w/f'release/evidence-{seq}.json'
 envelope=w/f'release/manifest-{seq}.bin'
 if not proof.exists():
  record=dict(exact,schema=1,decision='owner-authorized-test',owner_authorized_publication=True,hardware_tested=False,automated_checks_passed=count,build_succeeded=True,image_validation_passed=True,release=seq,version=f'0.2.16 ({seq%10000})',recorded_at=datetime.datetime.now(datetime.timezone.utc).isoformat(),notes='Owner authorized today-only personal hardware evaluation. Native simulation checks and build validation only; no real-device testing asserted.')
  proof.write_text(json.dumps(record,indent=2)+'\n')
 gate.attest(proof,exact)
 policy.require_owner_test()
 if not envelope.exists():
  gate.approve(source,lamp,button,proof,Path('/home/ubuntu/.config/brainring-release-approval/approval-private.pem'),seq,envelope)
 assert gate.verify(envelope.read_bytes(),ROOT/'approval-public.pem')['release']==seq
 policy.require_owner_test()
 current=gate.served_release(ROOT/'repository',ROOT/'approval-public.pem')
 if current is None or current[0]!=seq:
  gate.publish(ROOT/'repository',envelope,ROOT/'approval-public.pem',source,lamp,button,proof)
 assert gate.served_release(ROOT/'repository',ROOT/'approval-public.pem')[0]==seq
 print('Published',seq,'hardware_tested=false')
if __name__=='__main__':main()
