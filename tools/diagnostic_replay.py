"""Correlate exported BRD1 records locally, without guessing from device clocks."""
from collections import defaultdict, namedtuple
import json
import re
import sys

Event = namedtuple("Event", "source role boot ms epoch seq code a b c")
RECORD = re.compile(r"(?:^|\s)BRD1 ([ALB]) ((?:-?[0-9]{1,19} ){7}-?[0-9]{1,19})\s*$")


def parse(lines, source):
    for line in lines:
        match = RECORD.search(line)
        if not match:
            continue
        event = Event(source, match[1], *map(int, match[2].split()))
        if min(event.boot, event.ms, event.epoch, event.seq) < 0 or not 0 < event.code <= 255:
            continue
        if any(not -(2**31) <= n < 2**31 for n in event[-3:]):
            continue
        yield event


def analyze(events):
    radio, commands, links, wire = defaultdict(set), {}, defaultdict(set), defaultdict(set)
    for e in events:
        session = e.role, e.boot, e.epoch
        if e.role in ('B', 'L') and e.code in (6, 14):
            radio[e.epoch, e.seq, e.a].add(e.role)
        if e.role == 'A' and e.code == 15 and e.a == 100:
            links[session].add((e.seq, e.b & 0xffffffff))
        if e.code in (2, 3):
            key = (*session, e.seq, e.a)
            commands.setdefault(key, set()).add(e.code)
            if e.role == 'L':
                wire[e.boot, e.epoch, e.seq, e.a].add('L')
    seen, paired = [], []
    for (role, boot, epoch, seq, op), codes in commands.items():
        if 2 not in codes:
            continue
        seen.append(dict(role=role, boot=boot, epoch=epoch, seq=seq, op=op, observed_result=3 in codes))
        peers = links.get((role, boot, epoch), set())
        if len(peers) == 1:
            remote, generation = next(iter(peers))
            if (remote, generation, seq, op) in wire:
                paired.append(dict(phone_boot=boot, lamp_boot=remote, epoch=generation,
                                   seq=seq, op=op, roles=['A', 'L']))
    return dict(commands=seen, ble_correlations=paired,
                radio=[dict(epoch=k[0], seq=k[1], peer=k[2], roles=sorted(v))
                       for k, v in radio.items()])


if __name__ == '__main__':
    records = []
    for path in sys.argv[1:]:
        with open(path, encoding='utf-8', errors='replace') as stream:
            records.extend(parse(stream, path))
    print(json.dumps(analyze(records), indent=2))
