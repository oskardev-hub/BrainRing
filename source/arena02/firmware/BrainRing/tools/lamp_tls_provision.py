#!/usr/bin/env python3
"""Install a lamp-specific TLS identity via the ESP32-S3's wired USB CDC port."""
import argparse
from pathlib import Path
import struct
import subprocess
import time


def openssl(*args, capture=False):
    return subprocess.run(["openssl", *args], check=True, stderr=subprocess.DEVNULL,
                          stdout=subprocess.PIPE if capture else subprocess.DEVNULL).stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", required=True, help="USB port of the idle lamp")
    parser.add_argument("--root", required=True, help="public local CA file in PEM format")
    parser.add_argument("--cert", required=True, help="lamp certificate in PEM format")
    parser.add_argument("--key", required=True, help="lamp-specific unencrypted PEM key")
    args = parser.parse_args()

    try:
        # Require the DNS SAN explicitly. OpenSSL's hostname verification alone can fall back to CN.
        names = openssl("x509", "-in", args.cert, "-noout", "-ext", "subjectAltName", capture=True)
        if b"DNS:brainring.local" not in [item.strip() for item in names.splitlines()[-1].split(b",")]:
            parser.exit(1, "Certificate lacks DNS SAN brainring.local.\n")
        openssl("verify", "-purpose", "sslserver", "-verify_hostname", "brainring.local",
                "-CAfile", args.root, args.cert)
        cert_key = openssl("x509", "-in", args.cert, "-pubkey", "-noout", capture=True)
        file_key = openssl("pkey", "-in", args.key, "-passin", "pass:", "-pubout", capture=True)
    except (OSError, subprocess.CalledProcessError, IndexError):
        parser.exit(1, "Could not verify TLS identity with OpenSSL.\n")
    if cert_key != file_key:
        parser.exit(1, "The lamp certificate and key do not match.\n")

    cert = Path(args.cert).read_bytes() + b"\0"
    key = Path(args.key).read_bytes() + b"\0"
    if len(cert) > 3072 or len(key) > 1536:
        parser.exit(1, "Identity exceeds the lamp's PEM limits.\n")
    try:
        import serial
    except ImportError:
        parser.exit(1, "Install pyserial on the provisioning computer.\n")

    frame = b"BR-TLS1\n" + struct.pack("<HH", len(cert), len(key)) + cert + key
    try:
        # Do not assert DTR/RTS. Some USB interfaces use them to reset the lamp.
        wire = serial.Serial(None, 115200, timeout=0.25, write_timeout=2, exclusive=True)
        wire.dtr = wire.rts = False
        wire.port = args.port
        wire.open()
        with wire:
            wire.reset_input_buffer()
            for start in range(0, len(frame), 48):
                wire.write(frame[start:start+48])
                time.sleep(0.02)
            wire.flush()
            deadline = time.monotonic() + 8
            while time.monotonic() < deadline:
                line = wire.readline().strip()
                if line.endswith(b"BR-TLS OK REBOOT"):
                    print("TLS identity saved. Restart the lamp to enable HTTPS.")
                    return
                if line.endswith((b"BR-TLS ERROR", b"BR-TLS BUSY")):
                    parser.exit(1, "The lamp rejected provisioning. Check that the game is idle.\n")
    except serial.SerialException:
        parser.exit(1, "Could not use the lamp USB port.\n")
    parser.exit(1, "No lamp acknowledgement. Check the USB port and firmware before retrying.\n")


if __name__ == "__main__":
    main()
