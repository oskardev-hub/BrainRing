#!/bin/bash
# FirmwareBleLink: a negative acknowledgement that matches our nonce and sequence
# releases the lane and keeps the GATT session; only malformed frames reset it.
#   bash checks/run-ack-check.sh
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
mkdir -p "$T/src/com/quizbuzzer/kolyademo"
cp src/com/quizbuzzer/kolyademo/FirmwareAck.java checks/FirmwareAckCheck.java "$T/src/com/quizbuzzer/kolyademo/"
javac -d "$T/out" "$T"/src/com/quizbuzzer/kolyademo/*.java
java -cp "$T/out" com.quizbuzzer.kolyademo.FirmwareAckCheck
