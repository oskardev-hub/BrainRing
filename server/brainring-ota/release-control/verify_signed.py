"""Verify an existing approved release with the public key, no signing or publication."""
import argparse,sys
from pathlib import Path
BASE=Path(__file__).resolve().parent.parent
sys.path.insert(0,str(BASE))
import release_gate as gate
def verify(folder,seq):
    f=Path(folder)
    raw=(f/'manifest.bin').read_bytes()
    m=gate.verify(raw,BASE/'approval-public.pem')
    lamp=gate.image(f/'lamp.bin','LAMP')
    button=gate.image(f/'button.bin','BUTTON')
    if (m['release'],m['lamp_size'],m['button_size'],m['lamp_hash'],m['button_hash'],m['evidence_hash'])!=(seq,len(lamp),len(button),gate.digest(lamp),gate.digest(button),gate.digest((f/'evidence.json').read_bytes())):
        raise ValueError('Signed release does not match exact files')
    return raw+lamp+button
if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('folder',type=Path);p.add_argument('sequence',type=int);p.add_argument('--bundle',type=Path);a=p.parse_args()
    data=verify(a.folder,a.sequence)
    if a.bundle:
        with a.bundle.open('xb') as out:out.write(data)
    print(f'BrainRing {a.sequence}: signed LAMP + BUTTON verified, {len(data)} bytes')
