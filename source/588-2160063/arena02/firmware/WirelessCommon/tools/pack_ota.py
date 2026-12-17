#!/usr/bin/env python3
"""Legacy BRUPD001 only (button APP + lamp APP). Not .brota; current signed updater rejects this format."""
import argparse,hashlib,struct
from pathlib import Path
p=argparse.ArgumentParser();p.add_argument('lamp',type=Path);p.add_argument('button',type=Path);p.add_argument('output',type=Path);p.add_argument('--build',type=int,default=36400);a=p.parse_args()
lamp=a.lamp.read_bytes();button=a.button.read_bytes()
for image,role,limit in [(lamp,'LAMP',0x1b0000),(button,'BUTTON',0x140000)]:
 if not 65536<=len(image)<=limit or image[0]!=0xe9 or struct.unpack_from('<H',image,12)[0]!=9 or ('BR_FIRMWARE_ROLE_V2:'+role).encode() not in image or ('BR_FIRMWARE_ROLE_V2:'+('LAMP' if role=='BUTTON' else 'BUTTON')).encode() in image:raise SystemExit('Wrong '+role+' APP image or size; FULL 0x0 files are not OTA payloads')
header=bytearray(160);header[:8]=b'BRUPD001';struct.pack_into('<4I',header,8,160,len(lamp),len(button),a.build);header[24:56]=hashlib.sha256(lamp).digest();header[56:88]=hashlib.sha256(button).digest();struct.pack_into('<2I',header,88,9,1);header[128:]=hashlib.sha256(header[:128]).digest();a.output.write_bytes(header+button+lamp)
print(a.output.name,len(header)+len(button)+len(lamp),hashlib.sha256(header+button+lamp).hexdigest())
