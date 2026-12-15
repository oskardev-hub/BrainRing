// Takeover copy codec: every damaged or foreign record is rejected, never half-used.
#include "OriginalCopy.h"
#include <cassert>
#include <cstdio>
#include <string>
#include <vector>
using namespace Show::Copy;
int main() {
  const std::string body = R"({"v":1,"title":"Гра","cats":[{"name":"A","qs":[{"q":"Питання \"1\"","a":"Відповідь"}]}]})";
  std::vector<uint8_t> file(Head + body.size() + 4);
  Res why = Res::Off;
  const size_t n = encode(file.data(), file.size(), "g1abc", body.data(), body.size(), &why);
  assert(n == file.size() && why == Res::Ok);
  View v;
  assert(decode(file.data(), n, v) && !strcmp(v.id, "g1abc") && v.length == body.size() && !memcmp(v.body, body.data(), v.length));
  // Any single flipped byte, truncation or extension is refused.
  for (size_t i = 0; i < n; ++i) { auto bad = file; bad[i] ^= 0x10; assert(!decode(bad.data(), n, v)); }
  for (size_t cut = 0; cut < n; ++cut) assert(!decode(file.data(), cut, v));
  auto longer = file; longer.push_back(0); assert(!decode(longer.data(), longer.size(), v));
  // Only well-formed ids and JSON objects are accepted.
  assert(!validId(nullptr) && !validId("") && !validId("g") && !validId("G1") && !validId("x1") && !validId("g1-2") &&
         !validId("g1234567890123456789012345678901234") && validId("g1") && validId("gk3f9a2b1c"));
  std::vector<uint8_t> out(FileMax);
  assert(!encode(out.data(), out.size(), "bad id", body.data(), body.size(), &why) && why == Res::Invalid);
  assert(!encode(out.data(), out.size(), "g1", "[1,2]", 5, &why) && why == Res::Invalid);
  assert(!encode(out.data(), out.size(), "g1", "{\"a\":", 5, &why) && why == Res::Invalid);
  assert(!encode(out.data(), out.size(), "g1", "", 0, &why) && why == Res::Invalid);
  std::string huge = "{\"x\":\"" + std::string(Max, 'a') + "\"}";
  assert(!encode(out.data(), out.size(), "g1", huge.data(), huge.size(), &why) && why == Res::TooLarge);
  std::string biggest = "{\"x\":\"" + std::string(Max - 8, 'a') + "\"}";
  assert(biggest.size() == Max && encode(out.data(), out.size(), "g1", biggest.data(), biggest.size(), &why) == Head + Max + 4);
  assert(!encode(out.data(), 10, "g1", body.data(), body.size(), &why) && why == Res::TooLarge);
  puts("original_copy_test: codec, corruption, id and size limits");
}
