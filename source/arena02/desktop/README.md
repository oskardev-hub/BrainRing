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

## Browser console and hall screen

The lamp serves the operator console at `/arena` and the read-only hall screen
at `/arena/public` over the organizers' LAN (API v2). Use the address shown in
Android: Settings → Wi‑Fi → «Пульт на комп’ютері та екран залу», then approve
that browser's access request on the phone. Access is tied to the browser and
the selected HTTP or HTTPS origin. Internet access is not required for gameplay.

### Bible Arena Local (recommended for a projector)

`local/` is a small loopback-only helper for Windows and macOS. It serves the
lamp's pages at `http://localhost:8742`, a secure context in Chrome, so the
console can use the Window Management permission to open the hall screen as a
separate fullscreen window on the projector. Nothing to install besides
Chrome; no terminal, certificates or Chrome flags.

1. Windows: unzip `BibleArenaLocal-Windows-<ver>.zip`, run `BibleArenaLocal.exe`.
   macOS: unzip `BibleArenaLocal-Mac-<ver>.zip`, move the app to Applications,
   first launch with right-click → Open. The binaries are unsigned, so
   Windows/macOS may require approval under the organizer's security policy
   (see `ПРОЧИТАЙ-*.txt` in each archive). Real OS/projector launch is a separate
   acceptance check, not established by cross-compilation.
2. Chrome opens the console. Enter the lamp address once (saved in
   the user config folder, `BibleArena/lamp.txt`), then approve access in Android.
3. Extend the displays (Win+P → Extend; macOS: Displays, mirroring off).
4. Press «Екран для залу» and allow «Manage windows on all displays». With
   several external screens the console asks which one and remembers it.
   If Chrome wants a separate click for fullscreen, the stage shows a large
   «На весь екран» button.

Fallback (permission denied, no second screen detected, popup blocked): the
console explains why and the hall window opens normally; drag it to the
projector and press «На весь екран» or F. Without the helper,
`http://<controller-ip>/arena` works the same, but the hall window must always
be moved manually (plain-HTTP pages cannot use Window Management).

The helper accepts only loopback connections, checks `Host` (DNS rebinding)
and `Origin`/`Sec-Fetch-Site` on its own `/local/*` forms, and proxies only to
the configured lamp. Media for Biblegram is sent from the console window to the
hall window inside the browser (BroadcastChannel); it never goes through the
lamp. The hall screen receives only the public projection: no answers, hidden
scores, queue, tokens or console data.

Build (Go 1.24.7+, Python 3): `cd local && bash build.sh` → `dist/*.zip` and
`SHA256SUMS.txt`. Tests: `go test ./...`. Simulated end-to-end check:
`firmware/BrainRing/tools/lamp-sim/stage_e2e.cjs`.
