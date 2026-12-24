"""Pairing must find room in NVS while a long game is being saved.

The production SettingsNvs.h rules run against a small model of the lamp's
20 KB NVS partition: five pages of 126 entries, one page always empty, a blob
rewritten beside its old copy. The model covers space only, not real flash.
"""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
NVS = r'''
#pragma once
#include <map>
#include <string>
#include <vector>
#include <cstdint>
#include <cstring>
using esp_err_t=int;using nvs_handle_t=int;
constexpr int ESP_OK=0,ESP_FAIL=-1,NVS_READONLY=0,NVS_READWRITE=1;
struct nvs_stats_t {size_t used_entries,free_entries,total_entries,namespace_count;};
struct Nvs {
  std::map<std::pair<std::string,std::string>,std::vector<uint8_t>> items;std::vector<std::string> names{""};
  static size_t cost(size_t n){return n<=8?1:(n+31)/32+2;}
  size_t used()const{size_t n=8;for(auto &i:items)n+=cost(i.second.size());return n;}
  size_t room()const{return 504>used()?504-used():0;} // what a write can really get
};
inline Nvs flash;
inline int nvs_get_stats(const char*,nvs_stats_t *s){s->used_entries=flash.used();s->total_entries=630;s->free_entries=630-flash.used();return 0;}
inline int nvs_open(const char *n,int,int *h){flash.names.push_back(n);*h=int(flash.names.size())-1;return 0;}
inline void nvs_close(int){}
inline int nvs_commit(int){return 0;}
inline int nvs_erase_key(int h,const char *k){return flash.items.erase({flash.names[h],k})?0:-1;}
inline int nvs_erase_all(int h){for(auto i=flash.items.begin();i!=flash.items.end();)i=i->first.first==flash.names[h]?flash.items.erase(i):std::next(i);return 0;}
inline int nvs_get_blob(int h,const char *k,void *out,size_t *n){auto i=flash.items.find({flash.names[h],k});if(i==flash.items.end())return -1;if(out){if(*n<i->second.size())return -1;memcpy(out,i->second.data(),i->second.size());}*n=i->second.size();return 0;}
inline int nvs_set_blob(int h,const char *k,const void *p,size_t n){if(Nvs::cost(n)>flash.room())return -1;auto b=static_cast<const uint8_t*>(p);flash.items[{flash.names[h],k}]=std::vector<uint8_t>(b,b+n);return 0;}
inline const char *esp_err_to_name(int){return "";}
'''
CASES = r'''
#include <cassert>
#include <cstdio>
#include <memory>
#include <initializer_list>
template<class...T> void quizLog(const char*,T...){}
namespace TaskMemory {inline std::unique_ptr<char[]> internalBuffer(size_t n){return std::unique_ptr<char[]>(new char[n]);}}
#include "SettingsNvs.h"
constexpr size_t Roster=896,Nodes=1036;
bool put(const char *ns,size_t n,int slot=0){std::vector<uint8_t> data(n,uint8_t(n));return SettingsNvs(ns).write(slot,data.data(),n);}
// A lamp in use: settings, sound, options and what older firmware left behind.
void lamp(bool leftovers){
  flash=Nvs();assert(put("quizstrip",600)&&put("brconfig45",400)&&put("br-radio375",Roster)&&put("nodes",Nodes));
  if(leftovers)assert(put("br-teams381",2848)&&put("brarena1",1400));
}
bool pairing(){return put("br-radio375",Roster)&&put("nodes",Nodes);}
bool oldHeadroom(size_t bytes){nvs_stats_t s{};nvs_get_stats(nullptr,&s);return s.free_entries>=(bytes+31)/32+4+64;}
template<class Room> void play(Room room,size_t size){for(int i=0;i<40;++i)if(room(size))put("brsession2",size,i&1);}
int main(){
  // The defect: 2160072 counted the page NVS never gives out as free.
  // How soon depends on the size of the packed game.
  size_t refused=0,first=0;
  for(size_t size=500;size<=7000;size+=250){lamp(true);play(oldHeadroom,size);if(!pairing()){++refused;if(!first)first=size;}}
  assert(refused&&"the 2160072 rule must reproduce the refused pairing");
  printf("2160072 rule: pairing refused for %u of 27 game sizes, from %u bytes\n",unsigned(refused),unsigned(first));
  lamp(true);play(oldHeadroom,first);assert(!pairing());
  // An update that boots into this full store heals it and keeps the pairing.
  const auto roster=flash.items.at({"br-radio375","slot0"});
  settingsStorageReclaim();
  assert(settingsStorageAvailable()>=SettingsStorageReserveEntries&&flash.items.at({"br-radio375","slot0"})==roster);
  assert(flash.items.count({"quizstrip","slot0"})&&flash.items.count({"brconfig45","slot0"})&&flash.items.count({"nodes","slot0"}));
  assert(pairing());
  // The new rule never lets it happen again, with or without old leftovers.
  for(bool leftovers:{false,true})for(size_t replica=500;replica<=7000;replica+=250){
    lamp(leftovers);
    for(int i=0;i<40;++i){if(settingsStorageHeadroom(replica))put("brsession2",replica,i&1);assert(pairing());}
  }
  puts("PASS pairing keeps its room in NVS through 40 saves of any game size; a full store heals at boot");
}
'''
with tempfile.TemporaryDirectory() as directory:
    base = Path(directory)
    (base / "nvs.h").write_text(NVS)
    (base / "esp_err.h").write_text("")
    (base / "TaskMemory.h").write_text("")
    (base / "SettingsNvs.h").write_text((runtime / "SettingsNvs.h").read_text())
    (base / "main.cpp").write_text(CASES)
    subprocess.run(["g++", "-std=c++17", "-fsanitize=undefined", "-I" + directory, str(base / "main.cpp"), "-o", str(base / "run")], check=True)
    subprocess.run([str(base / "run")], check=True)
