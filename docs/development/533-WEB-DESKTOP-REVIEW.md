# 533 web, desktop and scenario projection review

This records work performed against the shared `main` checkout based on
`d75d2a2b2789486d589faf2b10bf6e8ef5bc42b1`. It is development evidence, not a
statement that a release was published or tested on physical hardware.

## Intended use and implementation boundaries

The earlier scenario shell and `docs/arena/SCENARIO_FORMAT.md` describe a real
variable scenario editor and controller-run match, not only the fixed 10×4
Bible Arena profile. The 533 work makes that shell usable at
`/arena/scenarios` and `/arena/scenarios/public`, sharing the existing access
identity at `/arena`. Fixed Classic/Bible Arena remain available through their
existing console. All scores, question phases, card effects, elapsed timers and
public reveal decisions come from the controller implementation.

`533-SCENARIO-CONTRACT.md` records the exact browser/native/controller interface.
The backend implementation is reviewed separately in `533-FIRMWARE-REVIEW.md`
and the Android bridge in `533-ANDROID-REVIEW.md`.

## Web fixes and completed flows

### Existing Classic and fixed Bible Arena

- Added an explicit same-question Retry action in Classic Reading. It has a
  confirmation and explains that question number and score are preserved.
  When every team is blocked, the console offers retry/skip instead of an Open
  action that cannot succeed. The backend remains responsible for the decision.
- Fixed final audience table truncation at 12 teams: all 32 roster slots can be
  shown. A score correction while already in Final now refreshes the ranking.
- Included category/board and team colour changes in rendering identities, so
  unchanged used-cell bits or score numbers do not suppress real visual changes.
- Removed hardcoded Guard duration and shop price from presentation text;
  displayed values follow the controller's actual rules.
- Stopped and cleared stale stage media on disconnect and when leaving Final;
  did not treat the controller's general generation counter as a new session.
- Added scenario navigation and active-session markers. Fixed public state may
  be a compact redirect marker without teams; it is handled before roster
  parsing. Old console mutations remain unavailable while a scenario owns play.
- Added the explicit recovery failure message and new-game confirmation. A
  transient redraw no longer repeatedly destroys keyboard focus on that action.
- Aligned team name editing to 40 Unicode codepoints / 96 UTF-8 bytes without
  truncating a name previously loaded from the generic editor.

### Scenario library and editor

- JSON and JSONL import is bounded, validated and cancel-safe. Cancelling an
  unsaved-editor replacement leaves both the old package and current tab intact.
- Corrected typed selects: numeric board coordinates, including zero, and
  explicit boolean false are preserved as their proper JSON types.
- Added a visual roster editor for up to 32 teams, names and colours, optional
  copy from current controller names, and return to the controller roster when
  the suggested list is empty. Unknown extension fields on existing teams remain.
- Validation now reports malformed ability lists and columns instead of
  throwing. Unknown `__proto__`/`constructor` fields survive lossless JSONL
  round trips without altering JavaScript prototypes. JSONL block counts must
  be bounded integers and match the actual question lines.
- Save freezes the exact serialized package being uploaded. Edits made while a
  save is in flight stay dirty and are not falsely marked saved. Revision CAS is
  present on every chunk, including subsequent saves of an existing scenario.
- Each upload has a per-attempt token in addition to authenticated ownership.
  A failed transfer makes a scoped best-effort cancel; it cannot cancel another
  tab's upload. Staging conflicts do not offer a misleading overwrite dialog.
- The controller's scenario list and history list are traversed through their
  bounded pagination cursors, with invalid/non-progressing cursors rejected.
- Draft storage errors are visible and export is available before leaving.
  Malformed saved drafts cannot crash the entire editor.
- Spec, schema, JSON, JSONL, CSV and Markdown exports use a shared save path that
  also supports the modern Android document host.
- Loading a refreshed library no longer leaves stale file controls interactive.
  The local media preparation panel and its completion state survive refreshes.

### Scenario operator and audience

- Commands carry per-document identity/sequence and captured boot, session and
  expected revision. A duplicated browser tab receives a new identity. Async
  confirmations cannot accidentally act on a successor game or question.
- Polling is single-flight. Old session question caches, pending fetches, media
  and unsaved numeric/bid input are invalidated on the relevant context changes.
- A transport failure after a score command is an unknown outcome, not grounds
  to automatically replay it. Only explicit pre-execution busy/memory replies
  are retried. Actions require a fresh state snapshot.
- Numeric entries, written/manual points and bids survive timer polling. Dirty
  values must be saved before commit/close. Team/tie/card selectors preserve an
  explicit selection; cards do not silently default to the first team.
- `rules.buzzer=false` has an explicit eligible-team selector and manual verdict
  path. The audience text does not ask teams to press disabled buttons.
- The final question offers Finish instead of repeatedly cycling an ineffective
  Next. Finished results take precedence over a retained last-question index.
- `+10 seconds` is shown only for a running main/consult timer. Consult clocks
  now use their own total/running state, including pause, on both screens.
- Global shortcuts do not hijack native keyboard activation of a focused
  button, link, form control or editable element. Modal dialogs trap focus and
  permit Escape without allowing game shortcuts through.
- Timer-only polling snapshots preserve the existing controls and update clock
  anchors in place. A real delayed-keyboard regression found that rebuilding
  the page every 400 ms removed focus and let Space invoke Next instead of the
  focused Reveal button; the final browser test checks focus across 900 ms.
- Public media is keyed by real boot/session/question/media identity. Score-only
  snapshots retain the exact image/audio/video elements, so playback is not
  restarted. Stale public connections stop playback and revoke local URLs.
- Autoplay refusal shows a play control. Missing or unsupported local files have
  visible placeholders rather than silently disappearing.
- Generic media URLs resolve only to local prepared files. An exact SHA-256,
  when present, is mandatory; without a hash, a source basename may resolve to
  an explicitly imported file. Arbitrary external URLs are not promised by a
  shell whose device CSP allows only local media.
- Hashing large local video/audio is incremental. Text media is bounded to
  1 MiB and other individual media files to 512 MiB before reading. IndexedDB
  errors and partial preparation failures are visible.
- Full history export uses bounded byte chunks and a 4 MiB whole-file ceiling.
  CSV correctly quotes delimiters, quotes, Unicode and formula-like team names.
  The on-screen journal is explicitly a recent tail; full history is separate.
- Missing source is a technical pause preserving scores, with finish/close
  available. A damaged checkpoint/journal is separately exposed as
  `persist.recoveryFailed` and requires an explicit new-game decision.
- Long host notes, names and labels wrap within a phone-width operator screen.

## Controller projection

`src/arena/ScenarioProjection.h` implements the private/public/summary DTOs.
Public data is independently allowlisted, never copied from the private root or
whole package. Host notes, props, unknown extensions, future question content,
private abilities, unclosed bids and uncommitted numeric entries do not enter
public responses. Reveal state controls answer and media inclusion.

Private snapshots include all 300 question references and all 32 teams, compact
ability inventory tuples, and a bounded recent journal. Projection returns
failure on JSON allocation/size overflow rather than sending an incomplete
object. The native regression tests exercise maximal rosters/question counts,
privacy sentinel fields, reveal changes, results corrections and missing source.

## Desktop changes

`desktop/local/main.go` validates the request Origin against the helper's exact
local origin before stripping headers and proxying mutations. A previously
selected lamp is no longer silently replaced by the result of a background
mDNS discovery. Discovery initializes an empty target; explicit selection
remains authoritative.

## Test evidence

Completed against the current worktree:

| Check | Result / coverage |
| --- | --- |
| `scenario_client_test.cjs` | PASS: Unicode/JSONL invariants, unknown fields, streamed SHA-256, per-attempt uploads, every-chunk CAS, cancel, no replay after unknown outcome, corrupt chunk totals |
| `scenario_projection_test.cpp` with UBSan | PASS: explicit public privacy/reveal, missing source, 32 teams, 300 questions, bounded journal and allocation failure |
| `operator_533_regressions.cjs` in Chromium | PASS: all-blocked/retry preserves number and score; 32-team final refresh; int32 simulated reboot |
| `operator_media_test.cjs` in Chromium | PASS: persisted local files, ready display, passive tab isolation, explicit takeover, safe reload, screen/question reset and clear |
| `classic_flow_e2e.cjs` in Chromium | PASS: check, first press, verdict, score, audience views and simulated reboot |
| Desktop `go test ./...` | PASS: proxy/origin/target and existing helper tests |
| `scenario_e2e.cjs` with canonical minified assets | PASS: real C++ three-format game through final/history, editor save races, local media, stale/duplicate guards, phone layout, explicit roster and delayed keyboard activation |
| Complete `--group browser` final rerun | **11/11 PASS**, including full fixed Arena, modern scenario, projector/helper, existing keyboard, network, media, setup and Classic paths |
| Complete `--group web` final rerun | **9/9 PASS**, including canonical embedded parity for both fixed and generic assets, client package/transport checks and desktop protocols |

The new `scenario_e2e.cjs` runs a real browser against the actual C++
`Scenario::Service`, parser, engine, filesystem, checkpoint and journal. It covers
editor/import/cancel/save races, a buzzer→numeric→auction game, private/public
media, retained input, duplicate/stale requests, final and full history export,
and concurrent upload cancellation. The final standalone run and the complete
browser gate rerun both passed after the focus regression above was fixed. The
first gate run's initial failure log remains preserved; it is not retroactively
described as passing.

Final evidence is in the task scratch directory
`/workspace/scratch/741703ebd389/web-533-validation/`: `final-browser-2/results.json`
(11 checks), `final-web-2/results.json` (9 checks), their individual logs and
audience/operator screenshots, `scenario-projection.log`, and
`review-sources.json` with SHA-256 of the key reviewed source files. Final
canonical Arena `AssetsDigest` is `20a7d495e84b8044`. These are development test
artifacts, not signed release binaries.

The portable gate `scripts/check-tournament.py` includes the new client and
browser tests, and exports the canonical minified scenario assets (the same
bytes used by the firmware and Android), not raw development JavaScript.
The native simulator now builds as C++17 with OpenSSL `-lcrypto` for real package
SHA-256 binding. It serves the same scenario assets and API without a JavaScript
replacement for game rules.

## Practical limitations

These are host/native/browser checks. They do not establish RF fairness, ESP
flash power-loss behavior, hardware button latency, BLE/Wi-Fi coexistence,
Android system-picker behavior on a physical phone, external-display audio or
real tournament acceptance. The simulator's pairing credential is intentionally
local test infrastructure; production BrowserAccess is tested in its own
runtime/native checks. No release publication, signing, deployment or physical
test is claimed by this ledger.
