#!/usr/bin/env python3
"""Smoke the native UI fixture before the Android integration classes run."""
from pathlib import Path
import argparse
import select
import subprocess
import sys
import tempfile


def check(root: Path) -> None:
    children = []

    def spawn(name, *args):
        process = subprocess.Popen([str(root / "tests" / name), *map(str, args)],
                                   stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                   text=True, bufsize=1)
        children.append(process)
        return process

    def line(process):
        if not select.select([process.stdout], [], [], 10)[0]:
            raise RuntimeError("native fixture response timeout")
        result = process.stdout.readline().strip()
        if not result:
            raise RuntimeError("native fixture closed: " + str(process.poll()))
        return result

    def send(process, text):
        process.stdin.write(text + "\n")
        process.stdin.flush()

    lamp = spawn("lamp_bridge")

    def request(text):
        send(lamp, text)
        result = line(lamp)
        assert result != "ERROR", text
        return result

    sequence = 0

    def command(kind, data=0):
        nonlocal sequence
        packet = bytearray(20)
        packet[:4] = bytes([0x55, 4, kind, data])
        if kind != 4:
            snapshot = bytes.fromhex(request("READ 3"))
            packet[4:7] = bytes([snapshot[4], snapshot[2], snapshot[3]])
        sequence += 1
        packet[17:19] = sequence.to_bytes(2, "little")
        for byte in packet[:19]:
            packet[19] ^= byte
        reply = request("WRITE " + packet.hex())
        assert reply == bytes([0x41, 4, packet[17], packet[18]]).hex(), reply
        return packet

    packets = 0

    def pump(sender, slot, end):
        nonlocal packets
        last_down = None
        for _ in range(128):
            text = line(sender)
            if text.startswith(end):
                assert text == end + " 1", text
                return last_down
            assert text.startswith("PACKET "), text
            raw = text[7:]
            packet = bytes.fromhex(raw)
            if packet[3] == 2 and packet[17] == 1:
                last_down = raw
            send(sender, request(f"PACKET {slot} {raw}"))
            packets += 1
        raise RuntimeError("native sender exceeded the UI pump bound")

    try:
        # Transport rejection must be produced by Core, not fixture ACK literals.
        rejected = bytearray(20)
        rejected[0] = 0x55
        assert request("WRITE " + rejected.hex()).startswith("45")
        command(4, 1)
        buttons = [spawn("sender", slot) for slot in range(2)]
        for slot, button in enumerate(buttons):
            pump(button, slot, "READY")
        assert request("STATE") == "0 0 1 0 0 0"
        command(0)
        request("TIME 900")
        send(buttons[0], "PRESS")
        down = pump(buttons[0], 0, "DONE")
        assert down
        assert request("STATE") == "3 1 1 0 0 0"
        request("PACKET 0 " + down)
        assert request("STATE") == "3 1 1 0 0 0"
        send(buttons[1], "PRESS")
        pump(buttons[1], 1, "DONE")
        assert request("STATE") == "3 1 1 0 0 1"
        command(1)
        assert request("STATE") == "3 2 1 0 0 0"
        request("TIME 900")
        awarded = command(0)
        assert request("STATE") == "0 0 2 0 1 0"
        # Same real command and real DOWN duplicates cannot award twice or
        # revive a previous question after automatic advance.
        assert request("WRITE " + awarded.hex()).startswith("41")
        request("PACKET 0 " + down)
        assert request("STATE") == "0 0 2 0 1 0"
        print(f"PASS native UI bridge: real two-button handshake, GPIO press, duplicate, queue, wrong/correct, score, next question; {packets} actual radio frames")
    finally:
        for child in reversed(children):
            if child.poll() is None:
                try:
                    send(child, "QUIT")
                    child.wait(timeout=3)
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    child.kill()
                    child.wait(timeout=3)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path, nargs="?", help="existing native fixture; omit to build current sources with UBSan")
    args = parser.parse_args()
    if args.root:
        check(args.root.resolve())
    else:
        repo = Path(__file__).resolve().parents[1]
        with tempfile.TemporaryDirectory(prefix="brainring-native-ui-") as directory:
            fixture = Path(directory)
            subprocess.run([sys.executable, str(repo / "tools/build-native-ui-bridge.py"),
                            str(fixture), "--ubsan"], check=True)
            check(fixture)
