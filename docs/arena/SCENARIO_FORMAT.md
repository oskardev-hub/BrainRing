# Bible Arena — scenario format `brainring.arena` v1

This is the base format. See [GAME-PACKAGE.md](GAME-PACKAGE.md) for the
`.brainring` archive, media, card and auction rules, the hall and recovery.
Use the [structural schema](scenario.schema.json) and [examples](examples/)
with the web editor and controller checks below.

## 1. Files

* **Editing form** — one JSON document (`game.json`), UTF-8.
* **Controller form** — JSON Lines (`game.jsonl`): line 1 is the package
  without questions (each block gets `"n"`, the number of its questions),
  then one line per question in block order. The web editor reads both
  forms and writes JSON Lines to the lamp. The lamp accepts either form.
* Size limits on the lamp: whole package ≤ 96 KB, header line ≤ 12 KB, one
  question ≤ 8 KB, ≤ 24 blocks, ≤ 300 questions, ≤ 12 abilities, ≤ 96
  cascade/numeric/auction questions, ≤ 48 distinct rule combinations.
* **Media are never inside the package.** A question references files; the
  files stay on the computers (the editor stores them by SHA-256).

## 2. Package

```json
{
  "format": "brainring.arena",          // required, exactly this
  "version": 1,                          // required, exactly 1
  "id": "spring-cup",                    // required, 1..15 of A-Z a-z 0-9 _ . -
  "title": "Весняний кубок",            // shown on screens
  "language": "uk", "author": "…", "description": "…",
  "rules": { … },                        // game-wide defaults (section 5)
  "teams": [{"name": "Сови", "color": "#ff8800"}],   // optional suggestions, ≤ 32
  "abilities": [ … ],                    // cards, bonuses, mentor help (section 6)
  "blocks": [ … ]                        // ≥ 1 (section 3)
}
```

Unknown fields anywhere are **kept** by the editor and ignored by the lamp
(use `"ext": {…}` for your own data). A newer `version` is refused.

## 3. Blocks

```json
{"id": "b1", "title": "Блок 1", "kind": "board",
 "columns": ["Історія", "Кіно"], "rows": [100, 200, 300],
 "rules": { … }, "questions": [ … ]}
```

| kind | meaning |
|---|---|
| `sequence` (default) | questions are played in order; host «Далі» advances |
| `board` | grid of `columns` (1..12 category titles) × `rows` (1..16 prices); questions are chosen by cell |
| `info` | a screen with `title`/`text` (rules, break, introductions); no questions |

Board questions need `col` and `row` (0-based indexes); one question per cell.
Price of a board question = its `price` or the row price.

## 4. Questions

Common fields:

| field | type | visibility |
|---|---|---|
| `id` | 1..15 of `A-Z a-z 0-9 _ . -`, unique in the package | — |
| `type` | `buzzer` (default), `cascade`, `written`, `numeric`, `auction`, `manual`, `info` | — |
| `title`, `category` | text | public |
| `text` | question text | public **after** reveal (rule `reveal`) |
| `answer` | text | operators; public only after «Показати відповідь» |
| `notes`, `props` | text | operators only, never public |
| `price` | integer −9999..9999 | public |
| `media` | list of `{type: image\|audio\|video\|text, src, sha256, show: question\|answer\|host, alt}` | `question`: with the text; `answer`: with the answer; `host`: operators only |
| `rules` | overrides for this question | — |

Types:

* **buzzer** — teams press physical buttons; the first valid press answers.
  Correct: `+price` (or rule `correct`); wrong: rule `wrong`; attempts and
  circles per rules.
* **cascade** — `clues: [{text, price}, …]` (2..8), from the most expensive.
  The host opens clues one by one; price follows the open clue.
  `cascadeResetAttempts`, `cascadeRestartTimer` control what a new clue does.
* **written** — all teams write; after `writeSeconds` the host marks each team
  correct / wrong / custom points; several teams can win.
* **numeric** — `target` (number), `awards` (up to 4 prizes by place, e.g.
  `[300,200,100]`); the host enters each team's number; closest wins.
  `numericTie: all|none` for equal distances. Tied teams occupy all their
  places: two tied for first get the first prize each (`all`) or nothing
  (`none`), and the next team is third. If `answer` is absent or blank, the
  hall shows `target` only when the host reveals the answer. Use practical
  decimal precision: the controller stores finite doubles, not arbitrary
  precision decimals. In particular, a large number with a very small
  fractional part may already be rounded by the input parser.
* **auction** — `auction: {stake: points|count, win: bid|price|price+bid, min, max, lose, step, judge, blind}`.
  Bids are private until closed. With `judge: "best"` (default), only the
  highest bid plays; the host breaks a tie. With `judge: "each"`, every bid
  must be judged and multiple teams may win. With `count` the team bids a
  number of answers and `lose` is the loss on failure. Set `blind: true`
  to keep the question off the hall screen until bidding closes.
* **manual** — the host awards any points per team (props, creative tasks).
* **info** — a screen inside a sequence, no scoring.

## 5. Rules (package → block → question; the nearest wins)

| rule | values | default |
|---|---|---|
| `buzzer` | bool — buttons capture answers | true |
| `falseStart` | `ignore`, `block`, `penalty`, `block+penalty` | `ignore` |
| `falseStartPenalty` | 0..9999 | 0 |
| `captureSeconds` | 0..255 time to press (0 = unlimited) | 0 |
| `answerSeconds` | 0..3600 time to answer (0 = unlimited) | 0 |
| `writeSeconds` | 0..3600 written/numeric/auction time | 60 |
| `attempts` | 0..20 answers per team in one circle (0 = unlimited) | 1 |
| `circles` | 1..10 rounds of answers per question | 1 |
| `queue` | bool — next presser waits in a queue | false |
| `wrong` | `none`, `price` (minus price) or 0..9999 points to subtract | `none` |
| `correct` | `price` or fixed points | `price` |
| `cascadeResetAttempts`, `cascadeRestartTimer` | bool | true, true |
| `numericTie` | `all`, `none` | `all` |
| `chooser` | `host`, `lastCorrect`, `rotate` — who picks the next board cell | `host` |
| `reveal` | `onSelect`, `onOpen`, `manual` — when text appears publicly | `onSelect` |
| `wrongEndsQuestion` | bool | false |

## 6. Abilities (cards, bonuses, mentor help)

```json
{"id": "mentor", "title": "Допомога наставника", "effect": "consult", "value": 60,
 "cost": 0, "limit": 1, "grant": 1, "types": ["buzzer", "written"], "public": true}
```

| effect | what the lamp does |
|---|---|
| `manual` | only recorded in the journal (the host applies the consequence) |
| `multiplier` | `value` (2..10) × points of the team's next award on this question |
| `shield` | the team's next wrong-answer penalty on this question is cancelled |
| `extraAttempt` | the team may answer once more on this question |
| `extraTime` | `value` seconds added to the running timer |
| `consult` | a visible `value`-second help timer for the team |
| `bonus` | `value` points immediately |

`cost` points are deducted on purchase (0 = cannot be bought, only granted); `limit` per team (0 = unlimited);
`grant` copies are given to every team at the start; `types` restricts where
it can be used; `public: false` hides the card from the public screen.

## 7. Game behaviour you can rely on

* The lamp is the only judge and the only score keeper. Every operator screen
  (PC browsers, Android) is equal; a stale screen cannot score twice.
* Power loss: the lamp restores the last committed state as a **technical
  pause**; no timer runs and nothing is scored again until an operator resumes.
* In a running buzzer sequence, host tap = next/correct, hold 1 s while a
  team answers = wrong, hold 3 s with buttons open = end that capture.
  Holding while reading never skips the question. Board selection, entering
  numbers or bids, and scoring written answers require an operator screen.
* Rehearsals (`Репетиція`) never enter the history.

## 8. Minimal example

```json
{"format":"brainring.arena","version":1,"id":"mini","title":"Міні-квіз",
 "rules":{"captureSeconds":15,"answerSeconds":20},
 "blocks":[{"id":"r1","title":"Раунд 1","questions":[
   {"id":"q1","price":1,"text":"Столиця Франції?","answer":"Париж"},
   {"id":"q2","type":"numeric","text":"Рік заснування Києва за літописом?","target":482,"awards":[3,2,1]}
 ]}]}
```

More: `examples/quick-quiz.json`, `examples/free-buttons.json`,
`examples/arena-template.json` (boards, cascade, auction, cards).

## 9. Checklist for AI tools

1. Output **one JSON object**, no comments, UTF-8, `format`/`version` exact.
2. Unique ASCII ids ≤ 15 characters; board cells `col`/`row` within the grid,
   one question per cell.
3. Put secret information only in `answer`, `notes`, `props`, `media` with
   `show: "answer"` or `"host"`.
4. Do not embed media data; reference file names in `src`.
5. Import into the web editor, resolve validation errors, then rehearse on
   the target lamp. For a local structural and semantic check with Node.js
   from `firmware/BrainRing`:

   ```sh
   node -e 'const p=require("./web/arena/pack.js");const r=p.validate(p.parse(require("node:fs").readFileSync(process.argv[1],"utf8")));console.log(r);process.exitCode=r.errors.length?1:0' game.json
   ```
