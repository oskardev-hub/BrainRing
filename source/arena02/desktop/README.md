# Classic operator link

`classic-console.mjs` provides a PC terminal operator for the lamp's classic game. It requires Node.js 20+ and the IPv4 address of a compatible controller on the configured LAN.

```sh
node source/arena02/desktop/classic-console.mjs <controller-ip>
```

`status` refreshes the active question, team and timer. Actions are `open`, `correct`, `wrong`, `next`, `skip`, `finish` and `restart`. Enter game mode through the controller or Android before using this console. A stale operation returns the new state so the operator can decide again. The link keeps the existing UDP transport session alive. The lamp executes the same core transitions as the physical host and Android.

## Wire extension v1

UDP port 48539 reuses the 64-byte `BRTST002` envelope, XOR checksum at 63, existing session acquisition, and current peer association. A classic peer uses request kind 1 with opcode 14 for state and 15 for actions. Sequence and session remain at 12 and 16, little-endian. Byte 31 is the version.

| Action request field | Offset | Size |
| --- | ---: | ---: |
| Expected controller generation | 20 | 4 |
| Expected question | 24 | 2 |
| Expected phase | 26 | 1 |
| Expected actor | 27 | 1 |
| Action (open, correct, wrong, next, skip, finish, restart) | 28 | 1 |
| Expected round token | 29 | 1 |
| Controller boot identifier | 32 | 4 |

The reply uses kind 3, with version at 9, result at 10, echoed opcode at 11 and the echoed sequence and session at 12 and 16. At 20 are the 4-byte boot identifier and 4-byte generation, followed by a 2-byte question, 1-byte token, phase, actor and flags. The flags indicate light mode, legacy desktop control and checkpoint hold, in bits 0–2. The 20-byte controller snapshot starts at 34.

Result values in order are accepted, stale, unavailable, invalid, conflicting reuse of the sequence, and out of order. Receipts retain the most recent result for the current network session until a newer action arrives. A replay returns that result plus the current snapshot. If a receipt is missing, the client retransmits the exact same datagram. After a timeout the operator can refresh and decide again. A verdict may cross the answer deadline for the same attempt. The existing legacy desktop application continues using its original control mode.

## Browser-first desktop

The owner chose the local web client as the primary desktop. On a compatible
lamp connected to the organizers’ existing LAN, try
`http://brainring.local/` or open the numeric address shown in the Android Wi-Fi settings,
`http://<controller-ip>/arena/public` in a browser. No Node/Electron installation
is needed for this page. It is currently the classic public projector only:
no operator controls, scenario/media editor or Arena reveal flow yet. It
uses the read-only /arena/api/v1/public endpoint (two BRPUB001 pages captured
atomically; 256 lowercase hex characters). It does not acquire a UDP lease
or send game mutations. It blanks on loss of communication and redacts
scores until the controller's final result. See ADR-09 for the complete
browser-first design. Run the cross-language decoder fixture:

```sh
bash check-web-public.sh
```

The mDNS name is a convenience alias for a single controller, not a guarantee on guest/segmented networks. Use the numeric IP if discovery fails. No normal gameplay hotspot is required.
