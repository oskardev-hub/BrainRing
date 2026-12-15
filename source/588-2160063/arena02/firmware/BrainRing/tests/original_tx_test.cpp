// R5 transactions of the «Покоління 12–18» mode (OriginalShow.h):
// atomic document + score + button operation, idempotent retries by
// operation id, stale revisions, half-applied failures that must not happen.
#include "../src/runtime/OriginalShow.h"
#include <cassert>
#include <cstdio>
#include <string>

static std::string q(uint32_t rev, uint32_t tx, const char *rest = "") {
  return "rev=" + std::to_string(rev) + "&tx=" + std::to_string(tx) + rest;
}

int main() {
  ControllerCore core;
  Show::State st;
  Show::TxLog log;
  uint32_t now = 1000;
  Show::enter(st, core, now);
  assert(st.active && st.rev == 1);
  core.scores[0] = 600;

  // 1. Open a cell: document and the lamp's question change together.
  const char *doc1 = "{\"v\":2,\"screen\":\"question\",\"q\":{\"id\":14}}";
  auto r = Show::transact(st, core, log, q(1, 77, "&op=question&q=14&blocked=0").c_str(), doc1, strlen(doc1), now);
  assert(r.res == Show::Res::Ok && !r.dup && st.qid == 14 && st.rev == 2 && core.live.phase == 0);
  assert(!strcmp(st.doc, doc1));

  // 2. The reply was lost. The same operation (same tx) arrives again, maybe
  //    over another transport: it is reported as already applied.
  r = Show::transact(st, core, log, q(1, 77, "&op=question&q=14").c_str(), doc1, strlen(doc1), now);
  assert(r.res == Show::Res::Ok && r.dup && st.rev == 2);

  // 3. Doubled award: «Аврора» 600 + 2×200 = 1000, together with the document.
  const char *doc2 = "{\"v\":2,\"screen\":\"board\",\"q\":null}";
  r = Show::transact(st, core, log, q(2, 78, "&score=1&d1=400&op=stop&qid=14").c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Ok && r.scored && core.scores[0] == 1000 && st.rev == 3);
  // Lost reply, retried: applied once only.
  r = Show::transact(st, core, log, q(2, 78, "&score=1&d1=400&op=stop&qid=14").c_str(), doc2, strlen(doc2), now);
  assert(r.dup && core.scores[0] == 1000 && st.rev == 3);

  // 4. A laptop simultaneously sent a different verdict on the old revision:
  //    conflict, nothing applied.
  r = Show::transact(st, core, log, q(2, 99, "&score=1&d1=-200").c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Stale && core.scores[0] == 1000 && st.rev == 3);

  // 5. Invalid parts are rejected BEFORE anything changes.
  //    a) bad deltas with a valid button op: question must not be reopened.
  r = Show::transact(st, core, log, q(3, 100, "&score=1&d9=5&op=question&q=15").c_str(), doc1, strlen(doc1), now);
  assert(r.res == Show::Res::Invalid && st.qid == 14 && st.rev == 3);
  //    b) stop scoped to another question is stale, scores untouched.
  r = Show::transact(st, core, log, q(3, 101, "&score=1&d1=100&op=stop&qid=13").c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Stale && core.scores[0] == 1000 && st.rev == 3);
  //    c) broken JSON document.
  r = Show::transact(st, core, log, q(3, 102, "&score=1&d1=100").c_str(), "{\"v\":", 5, now);
  assert(r.res == Show::Res::Invalid && core.scores[0] == 1000);
  //    d) unknown operation.
  r = Show::transact(st, core, log, q(3, 103, "&op=reset").c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Invalid && st.rev == 3);
  //    e) missing / zero tx.
  r = Show::transact(st, core, log, "rev=3", doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Invalid);
  r = Show::transact(st, core, log, "rev=3&tx=0", doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Invalid);
  //    f) qid=<long number> parsed correctly (regression: short probe buffer).
  r = Show::transact(st, core, log, q(3, 104, "&op=question&q=1234567890").c_str(), doc1, strlen(doc1), now);
  assert(r.res == Show::Res::Ok && st.qid == 1234567890u && st.rev == 4);
  r = Show::transact(st, core, log, q(4, 105, "&op=stop&qid=1234567890").c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Ok && st.rev == 5 && core.live.phase == 4);

  // 6. The log is bounded: old ids fall out after TxSlots newer operations,
  //    but a replay of an old id against a newer revision is still stale.
  for (uint32_t i = 0; i < Show::TxSlots; ++i) {
    r = Show::transact(st, core, log, q(st.rev, 500 + i).c_str(), doc2, strlen(doc2), now);
    assert(r.res == Show::Res::Ok);
  }
  assert(!Show::txFind(log, 77));
  r = Show::transact(st, core, log, q(1, 77, "&op=question&q=14").c_str(), doc1, strlen(doc1), now);
  assert(r.res == Show::Res::Stale);

  // 7. The log survives as plain bytes (saved with the record).
  uint8_t bytes[sizeof log];
  memcpy(bytes, &log, sizeof log);
  Show::TxLog copy;
  memcpy(&copy, bytes, sizeof copy);
  uint32_t rev = 0;
  assert(Show::txFind(copy, 500 + Show::TxSlots - 1, &rev) && rev == st.rev);

  // 8. "again" needs a question and a valid team.
  r = Show::transact(st, core, log, q(st.rev, 900, "&op=again&t=9").c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Invalid);
  r = Show::transact(st, core, log, q(st.rev, 901, "&op=again&t=2").c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Ok);

  // 9. Mode off: nothing.
  Show::exit(st, core, now);
  r = Show::transact(st, core, log, q(1, 902).c_str(), doc2, strlen(doc2), now);
  assert(r.res == Show::Res::Off);
  puts("PASS original_tx_test");
}
