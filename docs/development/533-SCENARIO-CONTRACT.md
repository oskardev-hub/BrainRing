# Scenario shell / controller contract for 533

Working contract derived from the existing `web/arena` client and `SCENARIO_FORMAT.md`.
This is an implementation interface, not a statement that the new routes have already shipped.
The controller owns all scores, rules, deadlines, eligibility, phases, journal and public visibility.
Fixed Classic/Bible Arena stay at `/arena`; scenario UI is `/arena/scenarios`, audience at
`/arena/scenarios/public`, resources at `/arena/scenarios/<name>`, API below
`/arena/scenarios/api/v1/`. Both paths use the existing BrowserAccess identity and
the `/arena` cookie. There must be no independent pairing authority.

## Transport

- Browser same-origin fetch. Modern Android installs its `BRArenaLocal` fetch
  adapter; legacy `BRNative` is not used.
- All private reads/mutations require existing authorization. Public permits only
  the public DTO; no whole scenario or private state is sent to that endpoint.
- Mutations require `X-BrainRing: 1` and normal Origin/Host validation.
- JSON commands: `POST cmd`, `{cid, n, op, boot, session, expectedRev, ...args}`. `cid` is random per document (never cloned from sessionStorage); `n` monotonic per document,
  reused only for the same exact request; no automatic retry after an unknown
  network outcome. Return `{ok:true}` or `{ok:false,err,message?}`; HTTP 503
  `busy`/`memory` means rejected before execution. `stale`, `bad_phase`, `paused`,
  `not_running`, `locked`, `limit`, `bad_arg`, `funds`, `waiting`, `storage`,
  `conflict`, `invalid`, `tie`, `unauthorized` are currently shown by the shell.
- `boot` and `session` are unsigned 32-bit IDs; no session is `0`.
  `expectedRev` is the monotonic game revision. Stale controls cannot act on a
  successor session/question/attempt, including after an asynchronous dialog.
- Responses bounded to 32 KiB. Scenario chunks <= 8 KiB, whole canonical JSONL
  <= 96 KiB. A snapshot can omit unchanged data using HTTP 204 when rev matches,
  but timer changes need fresh values or stable running anchors.

## Routes

| Request | Response / semantics |
| --- | --- |
| GET hello | `{authorized:boolean, boot, caps?}`; unauthenticated shell links to the existing `/arena` pairing entry rather than creating another auth store |
| GET state?rev=N | Private state below; HTTP 204 only when no relevant values changed |
| GET public?rev=N | Separate allowlisted public state below |
| GET scenarios?offset=N&limit=16 | `{scenarios:[{id,meta:{title,questions,size,rev}}],storage:{free},total,next?}`; cursor follows ASCII ID order, title bounded to 240 UTF-8 bytes, absent next means end |
| GET scenario?id=ID&offset=B | Raw canonical UTF-8 JSONL slice, `X-Total` total bytes; validate ID and byte bounds |
| PUT scenario?id=ID&upload=TOKEN&offset=B&base=REV[&final=1] | Raw bytes. Staging write scoped to authenticated device and unique upload attempt; base is present on every chunk, 0 means must not exist. Partial transfer never replaces a library record. Final validates format, revision and all bytes, atomically commits. `{ok:true,rev,questions}`, CAS conflict `{ok:false,err:'conflict',rev}`, interrupted attempt `upload_conflict` |
| POST scenario?upload=TOKEN&cancel=1 | Empty body; best-effort cancel only that device's own attempt after failure; does not cancel another tab's upload |
| DELETE scenario?id=ID&base=REV | Authorized explicit delete; reject active scenario and stale revision. Shell must check response before saying deleted |
| GET question?q=N&session=S&boot=B | `{data:<private full question>}`; both boot and session must match; includes answer/notes/props only for operators |
| GET history?offset=N&limit=16 | `{games:[{file,summary:{epoch,title,scenario,played,questions,cancelled,teams:[{name,color,score}]}}],next?}`; lexical stable file order, client sorts the collected list by epoch descending |
| GET history?file=F&offset=B | JSONL: first summary, then journal entries; bounded 8 KiB slices with stable `X-Total`, whole export ceiling 4 MiB; rehearsal is not exported/listed |
| DELETE history?file=F | Explicit authorized delete; closed history only |
| GET devices / POST logout | Reuse current access implementation or link to existing access page; no parallel auth implementation |

## Game command arguments

Team indexes and global question indexes are **zero-based** in this scenario
contract. They differ from the fixed operator API's one-based team parameters.

| op | Arguments / purpose |
| --- | --- |
| session.start | `{scenario:id,rehearsal:boolean,epoch:unixSeconds,teams?:[{name,color}],replace?:true}`; omitted teams uses package roster/current roster. Replacing a running match requires explicit UI confirmation and replace=true; controller validates before replacing it. |
| session.pause / session.resume | Manual/technical pause; timers frozen/resumed from remaining time |
| session.finish / session.close | Finish and archive vs leave finished game; never silently replace an unfinished session |
| next | Sequential next, start selected question, or stop written timer, according to current phase |
| select | `{q,replay:boolean}`; only current board/unplayed or explicitly confirmed replay |
| unselect | Return Ready question to its board |
| block | `{block}`; explicit block selection; validate phase/unfinished question |
| chooser | `{team}`; -1 = host |
| capture.close | End open capture without judging a non-existent response |
| judge | `{q,team,ok:boolean}` bound to current captured attempt; with rules.buzzer=false, Open permits manual verdict for an eligible team |
| clue.next | Advance cascade; apply cascadeResetAttempts/cascadeRestartTimer |
| timer.add | `{seconds}`; add to the actual running timer |
| reveal | `{text?:boolean,answer?:boolean}`; source-side public filtering |
| question.close | `{q}` close without award |
| question.void / question.reset | `{q}`; explicit confirmed compensations, mark void vs return unplayed |
| value | `{q,team,value:number|null}` numeric entry |
| mark | `{q,team,mark:'correct'|'wrong'|'points'|'none',points?:int32}` written/manual entry |
| entries.commit | `{q}` judge all validated entries once after cutoff |
| bid | `{q,team,value:number|null}` auction bid/stake |
| bids.close | `{q,team}`; -1 auto-highest, explicit team for tie |
| score.adjust | `{q,team,delta:int32,reason?}`; journaled, checked int64 sum |
| undo | `{seq}`; compensating entry, do not fabricate a physical press |
| ability.use / ability.buy | `{team,ability:id}` |
| ability.grant | `{team,ability:id,count}` |
| view | `{view:'auto'|'scores'|'board'|'blank'|'logo'}`; presentation only |
| team.rename / team.color / team.active | `{team,name}` / `{team,color}` / `{team,on}`; do not reset score/history |
| team.count / team.add | `{count}` / `{name}`; reject inappropriate structural changes during game |

The old shell also has `classic.*`, `lamp`, `classic.settings`, `pair.*`,
`device.*`. Prefer links/adapters to the established paths for these, not a
second rules/settings implementation. Until adapters are supported hide those
controls behind actual capability evidence.

## Private state consumed by shell

```js
{
  boot, rev, api: 1, fw, mode: 'arena'|'classic'|'lamp',
  teams: [{name,color:'#rrggbb',active,eligible,score,cards?:[[abilityIndex,have,used]]}],
  persist: {ok,free,recoveryFailed}, hardware?: {input,sig,buttons:[[role,state,percent?]]},
  // Pair/access should be projected from BrowserAccess only if included.
  arena: {
    session, scenario, title, state:'running'|'finished', rehearsal,
    phase:'idle'|'ready'|'open'|'answer'|'writing'|'entry'|'bidding'|'resolved',
    paused,technical,packageMissing,block,q,player,chooser,type,price,rules:{buzzer},
    circle,circles,clue,clues,textShown,answerShown,
    view:'auto'|'scores'|'board'|'blank'|'logo',
    timer:{left,total,running}, consult?:{team,left,total,running},
    header:{blocks:[{id,title,kind,columns?,rows?,text?}],abilities:[{id,title}]},
    // indexed globally; no question text/answer is needed in this table
    questions:[[id,block,col,row,price]], status:[0 /* unplayed */,1 /* played */,2 /* void */],
    entries:[{team,value?,mark?,points?,bid?}],
    abilities:[{id,effect,value,cost,limit}],
    journal:[{seq,kind,team,delta,q,undone,undoable}], journalTotal,journalShown
  }
}
```

Use empty arrays/objects for unavailable optional collections. No fixed 10x4
assumptions in the scenario view. Private question is fetched separately and
cached by boot/session/question identity, never only by question index.
The private snapshot contains a bounded recent journal, not the complete match
history. Full history is a separate export. Unknown/consumed/undone events cannot
be replayed as new score actions by the client.

`persist.recoveryFailed` means checkpoint or journal recovery failed. The UI
blocks game actions and explains that data were not overwritten; starting a new
game requires an explicit confirmation. Missing scenario source with an intact
checkpoint is a separate `packageMissing` technical pause: scores remain visible,
and finish/close are allowed. Fixed `/arena` state exposes the corresponding
`recoveryFailed`, `scenariosActive` and `scenariosSession` markers. Public fixed
state may be only a scenario marker, so it must redirect before parsing teams.

## Public state consumed by shell

```js
{
  boot,rev,session,mode:'arena',
  view:'blank'|'logo'|'pause'|'scores'|'results'|'board'|'intro'|'question',
  phase, title, block, team, technical,
  teams:[{name,color,active,score}], // omit/redact scores when not disclosed
  scenario:{blocks:[{title,kind,columns?,rows?,text?}],abilities:[{id,title}]},
  cells:[[globalQuestionIndex,col,row,price,played]], ranking:[teamIndex],
  question:{index,title?,column?,price?,text?,clues?:[text],answer?,media?,values?},
  bid?:{team,value}, consult?:{team,left,total,running}, used?:[{team,ability}], buzzer:boolean,
  timer?:{left,total,running}
}
```

Populate public `question.text`, clues, answer and media from the actual reveal
state; answer and host media must not be sent early or sent and hidden by CSS.
No future question content, notes, props, private cards, operator tokens,
unclosed bids or raw package. A missed network deadline hides stale data and
stops media audio; a score-only poll must not restart already playing media.

## Files in Android

`window.brAndroidFiles.open()` resolves `{name,mime,text}`; `.save(name,mime,text)`
resolves only after successful close. Both reject AbortError on user cancel;
other errors are visible. Input text ceiling is 1 MiB before parsing; output
history ceiling is 4 MiB. Canonical scenario ceiling is 96 KiB after validation.
Media remains separate local blobs stored/verified by SHA-256; public windows may
retrieve only media referenced in their current public DTO. A source filename
without a hash resolves only to an explicitly prepared local file with that
name. External media URLs are not fetched; missing originals get a visible
placeholder. Text media is bounded to 1 MiB, image/audio/video to 512 MiB per file;
large media hashes are computed incrementally. Each audience device can prepare
its local originals, including the modern Android public presentation.
