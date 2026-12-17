#include "../src/arena/ScenarioStore.h"
#include <cassert>
#include <fstream>
#include <sstream>
#include <map>
#include <iostream>

struct MemoryFiles:Scenario::Files {
  unsigned reads=0;
  std::map<std::string,std::string> content;bool failWrite=false,failRename=false;
  size_t size(const std::string &p)override{auto i=content.find(p);return i==content.end()?Scenario::Missing:i->second.size();}
  std::string failReadPath;
  bool read(const std::string &p,size_t offset,void *out,size_t n)override{
    ++reads;if(p==failReadPath)return false;auto i=content.find(p);if(i==content.end()||offset>i->second.size()||n>i->second.size()-offset)return false;
    memcpy(out,i->second.data()+offset,n);return true;
  }
  bool write(const std::string &p,const void *data,size_t n,bool append=false)override{
    if(failWrite)return false;if(!append)content[p].clear();content[p].append(static_cast<const char*>(data),n);return true;
  }
  bool replace(const std::string &a,const std::string &b)override{
    if(failRename||!content.count(a))return false;content[b]=content[a];content.erase(a);return true;
  }
  bool remove(const std::string &p)override{return content.erase(p)>0;}
  bool truncate(const std::string &p,size_t n)override{if(size(p)==Scenario::Missing||n>size(p))return false;content[p].resize(n);return true;}
  std::vector<std::string> list(const std::string &prefix)override{
    std::vector<std::string> out;for(const auto &item:content)if(item.first.rfind(prefix,0)==0)out.push_back(item.first);return out;
  }
  size_t free()override{return 512*1024;}
};
std::string read(const std::string &path){std::ifstream f(path);assert(f.good());std::stringstream s;s<<f.rdbuf();return s.str();}
int main(int argc,char **argv){
  const std::string root=argc>1?argv[1]:".";
  for(const char *name:{"quick-quiz","free-buttons","arena-template"}){
    auto json=read(root+"/docs/arena/examples/"+name+".json"),lines=read(root+"/docs/arena/examples/"+name+".jsonl");
    Scenario::Package a,b;assert(a.load(json.data(),json.size()));assert(b.load(lines.data(),lines.size()));
    assert(a.count==b.count&&a.blocks==b.blocks&&a.abilityCount==b.abilityCount);
    for(unsigned i=0;i<a.count;++i){std::string x,y;serializeJson(a.question(i),x);serializeJson(b.question(i),y);assert(x==y);}
  }
  const std::string valid=R"({"format":"brainring.arena","version":1,"id":"demo","blocks":[{"id":"main","questions":[{"id":"one","text":"Питання","price":5}]}]})";
  Scenario::Package p;assert(p.load(valid.data(),valid.size()));assert(p.count==1&&p.questions[0].price==5);
  auto bad=[&](std::string s){assert(!p.load(s.data(),s.size()));};
  bad(valid+"garbage");bad(valid+"\n{}");bad(valid.substr(0,valid.size()-1));
  bad(R"({"format":"brainring.arena","version":1,"id":"demo\u0000evil","blocks":[]})");
  bad(R"({"format":"brainring.arena","version":1,"id":"demo","title":"\ud800","blocks":[]})");
  bad(R"({"format":"brainring.arena","version":1,"id":"demo","blocks":[{"id":"main","n":2}]}
{"id":"one"}
)");
  bad(R"({"format":"brainring.arena","version":1,"id":"demo","blocks":[{"id":"main","questions":[{"id":"one"},{"id":"one"}]}]})");
  bad(R"({"format":"brainring.arena","version":1,"id":"demo","blocks":[{"id":"main","questions":[{"id":"one","type":"numeric","target":true}]}]})");
  bad(R"({"format":"brainring.arena","version":1,"id":"demo","blocks":[{"id":"main","questions":[{"id":"one","rules":{"attempts":"2"}}]}]})");
  // A large, valid full JSON document must not be copied into a smaller
  // temporary document just to measure the stripped JSONL header.
  std::string large=R"({"format":"brainring.arena","version":1,"id":"demo","blocks":[{"id":"main","questions":[)";
  for(unsigned i=0;i<180;++i){if(i)large+=',';large+="{\"id\":\"q"+std::to_string(i)+"\",\"text\":\""+std::string(350,'a')+"\"}";}
  large+="]}]}";assert(p.load(large.data(),large.size())&&p.count==180);
  Scenario::Document header(48*1024);assert(p.header(header));assert(measureJson(header)<500);
  MemoryFiles files;Scenario::Library library(files);
  auto first=library.upload(11,"demo",0,valid.data(),valid.size(),true,0,1);assert(first.ok()&&first.questions==1&&first.rev);
  const auto preserved=files.content[Scenario::packagePath("demo")];
  auto stale=library.upload(12,"demo",0,valid.data(),valid.size(),true,0,2);assert(!stale.ok()&&!strcmp(stale.error,"conflict"));
  assert(files.content[Scenario::packagePath("demo")]==preserved);
  files.failReadPath=Scenario::packagePath("demo");
  const std::string replacement=valid.substr(0,valid.size()-1)+",\"title\":\"replacement\"}";
  auto unreadable=library.upload(12,"demo",0,replacement.data(),replacement.size(),true,0,2);
  assert(!unreadable.ok()&&!strcmp(unreadable.error,"storage"));
  assert(files.content[Scenario::packagePath("demo")]==preserved);
  assert(!files.content.count(Scenario::Library::Stage));
  files.failReadPath.clear();
  size_t bytes=0;uint32_t revision=0;files.reads=0;
  assert(library.load("demo",p,&bytes,&revision));
  assert(files.reads==1&&bytes==preserved.size()&&revision==first.rev);
  files.failWrite=true;
  files.content[Scenario::Library::Stage]="partial";
  assert(!library.upload(11,"demo",0,valid.data(),20,false,first.rev,3).ok());
  assert(!files.content.count(Scenario::Library::Stage));
  assert(files.content[Scenario::packagePath("demo")]==preserved);
  files.failWrite=false;
  // Another client cannot append to or finalize an in-progress upload.
  assert(library.upload(11,"demo",0,valid.data(),20,false,first.rev,3).ok());
  assert(!library.upload(12,"demo",20,valid.data()+20,valid.size()-20,true,first.rev,4).ok());
  assert(files.content[Scenario::packagePath("demo")]==preserved);
  files.failRename=true;
  auto rename=library.upload(11,"demo",20,valid.data()+20,valid.size()-20,true,first.rev,5);assert(!rename.ok());
  assert(files.content[Scenario::packagePath("demo")]==preserved);files.failRename=false;
  // A valid JSON document with a changed price is still a failed upload.
  // Detect same-length flash corruption in an earlier chunk, before rename.
  const size_t cut=replacement.find("\"title\"");
  assert(library.upload(11,"demo",0,replacement.data(),cut,false,first.rev,6).ok());
  auto &stage=files.content[Scenario::Library::Stage];
  stage.at(stage.find("\"price\":5")+8)='9';
  const auto damaged=library.upload(11,"demo",cut,replacement.data()+cut,replacement.size()-cut,true,first.rev,7);
  assert(!damaged.ok()&&!strcmp(damaged.error,"storage")&&files.content[Scenario::packagePath("demo")]==preserved);
  assert(!files.content.count(Scenario::Library::Stage));
  assert(library.upload(11,"demo",0,valid.data(),cut/2,false,first.rev,8).ok());
  const auto retried=library.upload(11,"demo",cut/2,valid.data()+cut/2,valid.size()-cut/2,true,first.rev,9);
  assert(retried.ok()&&retried.rev==first.rev);
  assert(!library.erase("demo",first.rev,"demo").ok());assert(!library.erase("demo",0,"").ok());
  assert(library.ids().size()==1);assert(library.erase("demo",first.rev,"").ok());
  assert(library.ids().empty());
  std::cout<<"Scenario package and transactional library: PASS\n";
}
