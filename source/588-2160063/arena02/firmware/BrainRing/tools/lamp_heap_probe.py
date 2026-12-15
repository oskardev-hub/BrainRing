#!/usr/bin/env python3
"""Measure the lamp's internal heap over the operator API (no USB cable needed).

The lamp (firmware with the browser console) reports in /arena/api/v2/state:
  heap.free     internal heap free now (bytes)
  heap.largest  largest contiguous free block (bytes) - what a big allocation can get
  heap.min      lowest free heap since boot (bytes)
  heap.psram    external PSRAM free now (bytes; firmware with the tournament and later)
  heap.psramLargest  largest free PSRAM block

Stages for a report (one run per stage, the same --label names):
  boot         right after power-up, nothing connected
  wifi+ble     Wi-Fi on the venue network and the Android app connected over BLE
  consoles     two consoles (PC Chrome + Android) and the projector page open, tournament running
  ota          during an OTA update (the lamp answers "busy" for commands, state keeps coming)
Then: python3 tools/lamp_heap_probe.py --report heap_boot.csv heap_wifi+ble.csv heap_consoles.csv heap_ota.csv

Run the same scenarios on the old and the new firmware and compare the CSVs:

  python3 tools/lamp_heap_probe.py --lamp 192.168.1.50 --code 1234 --label boot      --seconds 30
  python3 tools/lamp_heap_probe.py --lamp 192.168.1.50 --code 1234 --label ble+wifi  --seconds 60
  python3 tools/lamp_heap_probe.py --lamp 192.168.1.50 --code 1234 --label console+projector --seconds 300
  python3 tools/lamp_heap_probe.py ... --label cycles --seconds 600   (connect/disconnect Android, close/open the console)

The pairing code is the one shown in the Android app (Налаштування -> Wi-Fi).
Standard library only. Writes heap_<label>.csv next to the current directory.
"""
import argparse, csv, json, ssl, statistics, sys, time, urllib.request


def call(base, path, token=None, body=None, tls=None):
    headers = {"X-BrainRing": "1"}
    if token:
        headers["X-BR-Token"] = token
    data = body.encode() if body else None
    if data:
        headers["Content-Type"] = "application/x-www-form-urlencoded"
    req = urllib.request.Request(base + path, data=data, headers=headers, method="POST" if data else "GET")
    with urllib.request.urlopen(req, timeout=4, context=tls) as r:
        return json.loads(r.read().decode())


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--report", nargs="+", help="summarise CSV files from earlier runs (no lamp needed)")
    ap.add_argument("--lamp", help="lamp IP address or brainring.local")
    ap.add_argument("--ca", help="public root CA PEM for HTTPS")
    ap.add_argument("--code", help="4-digit pairing code from the Android app")
    ap.add_argument("--label", default="run")
    ap.add_argument("--seconds", type=int, default=60)
    ap.add_argument("--interval", type=float, default=1.0)
    a = ap.parse_args()
    if a.report:
        return report(a.report)
    if not a.lamp or not a.code:
        ap.error("--lamp and --code are required for a measurement")
    origin = a.lamp if a.lamp.startswith(("http://", "https://")) else "http://" + a.lamp
    tls = ssl.create_default_context(cafile=a.ca) if origin.startswith("https://") else None
    if a.ca and not tls:
        ap.error("--ca requires an https:// lamp address")
    base = origin.rstrip("/") + "/arena/api/v2/"
    token = call(base, "pair", body="code=" + a.code, tls=tls).get("token")
    if not token:
        sys.exit("pairing failed: check the code")
    rows, end = [], time.time() + a.seconds
    try:
        while time.time() < end:
            try:
                s = call(base, "state", token, tls=tls)
            except Exception as e:  # keep measuring through short outages
                print("no reply:", e)
                time.sleep(a.interval)
                continue
            h = s.get("heap")
            if not h:
                sys.exit("this firmware does not report heap (old version): use the serial log 'DBG HEALTH internal=... largest=...'")
            rows.append((round(time.time(), 1), h["free"], h["largest"], h["min"], h.get("psram", ""), h.get("psramLargest", ""),
                         s.get("phase"), int(bool(s.get("maintenance")))))
            print("free %6d  largest %6d  min %6d  psram %8s  psram block %8s  phase %s  ota %d" % rows[-1][1:])
            time.sleep(a.interval)
    finally:
        try:
            call(base, "logout", token, "x=1", tls=tls)
        except Exception:
            pass
    if not rows:
        sys.exit("no samples")
    name = "heap_%s.csv" % a.label.replace("/", "_")
    with open(name, "w", newline="") as f:
        w = csv.writer(f)
        w.writerow(["time", "free", "largest", "min_since_boot", "psram", "psram_largest", "phase", "maintenance"])
        w.writerows(rows)
    free = [r[1] for r in rows]
    largest = [r[2] for r in rows]
    print("\n%s: %d samples  free min/median %d/%d  largest min/median %d/%d  min since boot %d  -> %s" % (
        a.label, len(rows), min(free), statistics.median(free), min(largest), statistics.median(largest), rows[-1][3], name))


def report(files):
    """One line per stage: the worst (minimum) and the median of each column."""
    print("%-14s %7s %16s %16s %12s %16s %16s" % ("stage", "samples", "internal min/med", "block min/med", "min since boot", "PSRAM min/med", "PSRAM block min"))
    for name in files:
        with open(name, newline="") as f:
            rows = list(csv.DictReader(f))
        if not rows:
            print("%-14s no samples" % name); continue
        col = lambda k: [int(r[k]) for r in rows if r.get(k) not in (None, "")]
        kb = lambda v: "%d" % round(v / 1024) if v is not None else "-"
        pair = lambda v: "%s/%s KB" % (kb(min(v)), kb(statistics.median(v))) if v else "-"
        stage = name.rsplit("/", 1)[-1].replace("heap_", "").replace(".csv", "")
        ps, pl = col("psram"), col("psram_largest")
        print("%-14s %7d %16s %16s %9s KB %16s %13s KB" % (stage, len(rows), pair(col("free")), pair(col("largest")),
              kb(min(col("min_since_boot"))), pair(ps), kb(min(pl)) if pl else "-"))


if __name__ == "__main__":
    main()
