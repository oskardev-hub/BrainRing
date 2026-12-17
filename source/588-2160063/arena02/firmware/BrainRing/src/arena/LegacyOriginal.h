#pragma once
#include "ScenarioStore.h"

// The retired «Покоління 12–18» mode of firmware 588 kept its unfinished game
// in /brainring-og.bin (OGS1/OGS2/OGS3, CRC-protected). The new engine does not
// run that mode any more, but the host must not lose the score of a game that
// was interrupted by the update. So on boot the lamp:
//  * never touches the old files (a return to 588 still restores the game there);
//  * once, copies team names and scores into an ordinary history record
//    (/sg-<Session>.json, written to a temp file and renamed: a power cut leaves
//    either nothing or the whole record, and the next boot simply tries again);
//  * removes the old files only when the host deletes that history record.
// Layout constants are those of the 588 structs (checked against the real 588
// header by tests/legacy_original_test.cpp: Show::State 12328 B, TxLog 132 B,
// RoundSnapshot 44 B, ClassicProgress 467 B).
namespace Scenario {
namespace LegacyOriginal {
constexpr uint32_t Session = 5880001;   // fixed: the record is found again after a reboot
constexpr const char *Paths[] = {"/brainring-og.bin", "/brainring-og.new", "/brainring-ogc.bin", "/brainring-ogc.new"};
constexpr size_t StateAt = 8, RecordSize = 12328, Teams = 8, NameSize = 97;
constexpr size_t NamesAt = StateAt + RecordSize, ProgressAt = NamesAt + Teams * NameSize, ProgressSize = 467;
constexpr size_t End1 = ProgressAt + ProgressSize, RoundAt = End1 + 132, End3 = RoundAt + 44;
constexpr uint32_t StateMagic = 0x31474f42; // "BOG1"
enum Result : uint8_t { None, AlreadyKept, Converted, Unreadable, StorageFailed };

inline uint32_t le32(const uint8_t *p) { return uint32_t(p[0]) | uint32_t(p[1]) << 8 | uint32_t(p[2]) << 16 | uint32_t(p[3]) << 24; }

struct Team { char name[NameSize]; int32_t score; };
struct Found { unsigned count = 0; Team teams[Teams] = {}; uint8_t version = 0; };

/** Validates a 588 checkpoint exactly as 588 did before restoring it; reads names and scores. */
inline bool parse(const uint8_t *p, size_t n, Found &out) {
  const bool v3 = n == End3 + 4, v2 = n == RoundAt + 4, v1 = n == End1 + 4;
  if (!v1 && !v2 && !v3) return false;
  const size_t end = v3 ? End3 : v2 ? RoundAt : End1;
  if (memcmp(p, v3 ? "OGS3" : v2 ? "OGS2" : "OGS1", 4) || le32(p + end) != SettingsRecord::crc(p, end)) return false;
  if (p[4] < 1 || p[4] > Teams || le32(p + StateAt) != StateMagic || p[StateAt + 4] != 1) return false;
  if (memcmp(p + ProgressAt, "BCP4", 4)) return false;
  out = Found(); out.count = p[4]; out.version = v3 ? 3 : v2 ? 2 : 1;
  for (unsigned i = 0; i < out.count; ++i) {
    const char *name = reinterpret_cast<const char *>(p + NamesAt + i * NameSize);
    const size_t length = strnlen(name, NameSize);
    if (!length || length >= NameSize) return false;
    memcpy(out.teams[i].name, name, length); out.teams[i].name[length] = 0;
    out.teams[i].score = int32_t(le32(p + ProgressAt + 22 + 4 * i));
  }
  return true;
}

/** Writes the history record for an interrupted 588 game, once. Never removes the old files. */
inline Result migrate(Files &files) {
  const size_t n = files.size(Paths[0]);
  if (n == Missing) return None;
  const auto path = summaryPath(Session);
  if (files.size(path) != Missing) return AlreadyKept;
  if (n > End3 + 4) return Unreadable;
  auto raw = TaskMemory::buffer(n + 1);
  if (!raw) return StorageFailed;
  Found found;
  if (!files.read(Paths[0], 0, raw.get(), n) || !parse(reinterpret_cast<const uint8_t *>(raw.get()), n, found)) return Unreadable;
  raw.reset();
  Document doc(4096);
  auto root = doc.to<JsonObject>();
  root["file"] = std::to_string(Session); root["session"] = Session; root["epoch"] = 0;
  root["title"] = "Покоління 12–18 · незавершена гра з версії 588"; root["scenario"] = "og-588";
  root["legacy"] = true; root["played"] = 0; root["questions"] = 0; root["cancelled"] = 0;
  auto teams = root.createNestedArray("teams");
  for (unsigned i = 0; i < found.count; ++i) {
    auto t = teams.createNestedObject();
    t["name"] = std::string(found.teams[i].name); t["color"] = "#888888"; t["active"] = true; t["score"] = found.teams[i].score;
  }
  root["finished"] = false; root["replaced"] = true; root["rehearsal"] = false; root["lastSeq"] = 0;
  if (doc.overflowed()) return StorageFailed;
  std::string text; serializeJson(doc, text);
  const auto tmp = path + ".tmp";
  if (!files.write(tmp, text.data(), text.size()) || !files.replace(tmp, path)) { files.remove(tmp); return StorageFailed; }
  return Converted;
}

/** The host deleted the record: now (and only now) the old mode's files go too. */
inline bool forget(Files &files) {
  // Remove the authoritative OGS record last. If any unlink fails,
  // the same migration can restore the history row for a clean retry.
  for (size_t i = sizeof Paths / sizeof Paths[0]; i > 0; --i) {
    const char *path = Paths[i - 1];
    if (files.exists(path) && !files.remove(path)) return false;
  }
  return true;
}
} // namespace LegacyOriginal
} // namespace Scenario
