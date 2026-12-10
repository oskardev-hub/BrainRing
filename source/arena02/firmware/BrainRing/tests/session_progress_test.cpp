#include "SessionProgress.h"
#include "SessionNvs.h"
#include <array>
#include <vector>
#include <cassert>
#include <cstdio>
#include <algorithm>

struct Memory {
  std::array<std::vector<uint8_t>,2> slots;
  size_t cut = SIZE_MAX;
  bool readable = true;
  size_t readSize(int slot) { return readable ? slots[slot].size() : 0; }
  bool read(int slot, uint8_t *p, size_t size) {
    if (!readable || slots[slot].size()!=size) return false;
    memcpy(p, slots[slot].data(), size); return true;
  }
  bool write(int slot, const uint8_t *p, size_t size) {
    const size_t n=std::min(cut,size); slots[slot].assign(p,p+n); return n==size;
  }
};
using Bytes=std::vector<uint8_t>;
Bytes snapshot(ControllerCore &core, Arena::Game &arena) {
  Bytes out(SessionProgress::Size), a(Arena::RecordSize);
  Arena::capture(arena,core); Arena::encode(arena,a.data());
  ControllerCore settings=core; Arena::classicRules(arena,settings);
  SessionProgress::encode(settings,ClassicProgress::capture(core),a.data(),out.data());
  return out;
}
void verify(Memory &nvs, Memory &fs, const char *name, int32_t score, uint8_t stage) {
  SessionNvs<Memory> compact(nvs); SessionStorage<SessionNvs<Memory>,Memory> store(compact,fs);
  Bytes data(SessionProgress::Size); assert(store.load(data.data()));
  ControllerCore c; ClassicProgress progress; Arena::Game g;
  assert(SessionProgress::decode(data.data(),c,progress,g,5000));
  assert(!strcmp(c.teamNames[0],name) && c.scores[0]==score && g.stage==stage);
  assert(c.scoreJournal.count && c.scoreJournal.entries[c.scoreJournal.count-1].delta==(score==100?100:400));
  const int32_t expected=score-(score==100?100:400);
  assert(c.undoLastScore(5001) && c.scores[0]==expected);
}
int main() {
  ControllerCore c; Arena::Game g; Arena::defaults(g);
  g.stage=Arena::Done; g.teams=c.teamCount; g.cat=0;g.cell=0;
  strcpy(c.teamNames[0],"Before"); c.changeScore(0,100,ScoreJournal::Correct);
  const auto before=snapshot(c,g);
  Memory initialNvs,initialFs; SessionNvs<Memory> compressed(initialNvs);
  SessionStorage<SessionNvs<Memory>,Memory> initial(compressed,initialFs);
  assert(initial.save(before.data()));
  const size_t nvsBytes=initialNvs.slots[0].size();
  assert(nvsBytes<3000); // fits alongside the existing20KiB NVS owners
  strcpy(c.teamNames[0],"After"); c.changeScore(0,400,ScoreJournal::Correct);
  g.stage=Arena::Board; ++g.rev;
  const auto after=snapshot(c,g);
  // Interrupt every byte boundary of both inactive replicas. The old complete
  // roster+scores+undo+Arena remains usable, never a mixture of generations.
  for(size_t cut=0;cut<SessionProgress::Envelope::SIZE;++cut) {
    Memory n=initialNvs, f=initialFs; n.cut=0; f.cut=cut;
    SessionNvs<Memory> packed(n); SessionStorage<SessionNvs<Memory>,Memory> store(packed,f);
    assert(!store.save(after.data())); verify(n,f,"Before",100,Arena::Done);
  }
  Memory completeNvs=initialNvs, completeFs=initialFs;
  SessionNvs<Memory> completePacked(completeNvs);
  SessionStorage<SessionNvs<Memory>,Memory> completeStore(completePacked,completeFs);
  assert(completeStore.save(after.data()));
  const size_t nextPacked=completeNvs.slots[1].size();
  for(size_t cut=0;cut<nextPacked;++cut) {
    Memory n=initialNvs,f=initialFs;n.cut=cut;f.cut=0;
    SessionNvs<Memory> packed(n);SessionStorage<SessionNvs<Memory>,Memory> store(packed,f);
    assert(!store.save(after.data()));verify(n,f,"Before",100,Arena::Done);
  }
  // Power can disappear after only one replica commits. Recovery must choose
  // that entire new generation even with an older or unavailable other copy.
  for(unsigned survivor=0;survivor<2;++survivor) {
    Memory n=initialNvs,f=initialFs;if(survivor==0)f.cut=0;else n.cut=0;
    SessionNvs<Memory> packed(n);SessionStorage<SessionNvs<Memory>,Memory> store(packed,f);
    assert(store.save(after.data()));verify(n,f,"After",500,Arena::Board);
    if(survivor==0)f.readable=false;else n.readable=false;
    verify(n,f,"After",500,Arena::Board);
  }
  // Codec refuses a logically mixed snapshot even when an envelope CRC could
  // be recomputed: current Arena and the classic journal cannot disagree.
  auto mixed=after;
  memcpy(mixed.data()+SessionProgress::ClassicOffset,before.data()+SessionProgress::ClassicOffset,ClassicProgress::Size);
  ControllerCore next;ClassicProgress progress;Arena::Game restored;
  assert(!SessionProgress::decode(mixed.data(),next,progress,restored,0));
  // No16-bit truncation at save/reboot/undo, including a final default all-in.
  c=ControllerCore();g=Arena::Game();Arena::defaults(g);g.stage=Arena::Final;g.teams=c.teamCount;
  c.changeScore(0,163200,ScoreJournal::Correct);c.finishGame(10);
  auto wide=snapshot(c,g);assert(SessionProgress::decode(wide.data(),next,progress,restored,100));
  assert(next.scores[0]==163200&&next.scoreJournal.entries[0].delta==163200);
  assert(next.undoLastScore(101)&&next.scores[0]==0);
  // The atomic roster is authoritative even when every active team is beyond
  // the legacy four-team config packet. Validate from both cold defaults and
  // an unrelated legacy roster, not a copy of the already configured source.
  for(unsigned teams : {8u,32u}) {
    ControllerCore source;assert(source.resizeTeams(teams));
    source.activeMask=teams==8?0x30u:0x80000000u;source.refreshMask();
    for(unsigned i=0;i<ControllerCore::TEAMS;++i) {
      snprintf(source.teamNames[i],sizeof source.teamNames[i],"Snapshot team %u",i+1);
      source.colors[i]=0x120000u+i;
    }
    const unsigned winner=teams==8?4:31;
    assert(source.changeScore(winner,163200,ScoreJournal::Correct));
    Arena::Game off;const auto data=snapshot(source,off);
    for(unsigned oldTeams : {4u,12u}) {
      ControllerCore cold;assert(cold.resizeTeams(oldTeams));cold.activeMask=1;
      strcpy(cold.teamNames[0],"Unrelated legacy team");cold.lamp.mode=true;
      ClassicProgress restoredProgress;Arena::Game restoredArena;
      assert(SessionProgress::decode(data.data(),cold,restoredProgress,restoredArena,300));
      assert(cold.teamCount==teams && cold.activeMask==source.activeMask && cold.scores[winner]==163200);
      for(unsigned i=0;i<ControllerCore::TEAMS;++i)
        assert(!strcmp(cold.teamNames[i],source.teamNames[i]) && cold.colors[i]==source.colors[i]);
      assert(cold.scoreJournal.matches(source.scoreJournal) && cold.undoLastScore(301) && cold.scores[winner]==0);
    }
  }
  // Compression malformed lengths/tokens cannot overrun its output.
  Bytes zeros(6000,0),packed(6100),roundtrip(6000,0xaa);
  size_t length=SessionNvs<Memory>::pack(zeros.data(),zeros.size(),packed.data());
  assert(SessionNvs<Memory>::unpack(packed.data(),length,roundtrip.data(),roundtrip.size())&&roundtrip==zeros);
  for(size_t trunc=0;trunc<length;++trunc)assert(!SessionNvs<Memory>::unpack(packed.data(),trunc,roundtrip.data(),roundtrip.size()));
  packed[8]=0;assert(!SessionNvs<Memory>::unpack(packed.data(),length,roundtrip.data(),roundtrip.size()));
  printf("PASS atomic session: every write boundary, independent replicas, rename+undo+Arena, wide score; NVS record %zu / raw %zu bytes\n",nvsBytes,SessionProgress::Envelope::SIZE);
}
