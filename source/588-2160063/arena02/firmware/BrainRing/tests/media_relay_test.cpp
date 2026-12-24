// Pictures between computers through the lamp's RAM window (MediaRelay.h).
#include <cassert>
#include <cstdio>
#include <string>
#include <vector>
#include "../src/arena/MediaRelay.h"
using namespace Scenario;
static uint32_t t=1000;
static const std::string A(64,'a'),B(64,'b');
static MediaRelay m;
static Response get(const std::string &sha,uint32_t at,uint32_t screen,bool bg=false,bool hot=false){
  const std::string q="sha="+sha+"&offset="+std::to_string(at)+"&r="+std::to_string(screen)+(bg?"&bg=1":"");
  Request r;r.route="media";r.query=q.c_str();r.now=t;return m.handle(r,hot,hot);
}
static Response put(const std::string &sha,uint32_t at,const std::string &file,bool hot=false,uint32_t device=7){
  const std::string part=file.substr(at,MediaRelay::Chunk),q="sha="+sha+"&offset="+std::to_string(at)+"&total="+std::to_string(file.size());
  Request r;r.method="PUT";r.route="media";r.query=q.c_str();r.body=part.data();r.length=part.size();r.device=device;r.now=t;return m.handle(r,hot,hot);
}
static std::string wants(bool hot=false){Request r;r.route="media-wants";r.device=7;r.now=t;return m.handle(r,hot,hot).text();}
static bool stored(const Response &r){return r.status==200&&strstr(r.text(),"\"stored\":true");}
int main(){
  std::string file(MediaRelay::Chunk*6+123,0);for(size_t i=0;i<file.size();++i)file[i]=char(i*31+(i>>9));
  // Nobody asked: nothing is announced, stored or accepted without a login.
  assert(!m.pending(t,false)&&!stored(put(A,0,file)));
  assert(put(A,0,file,false,0).status==401);
  {Request r;r.route="media-wants";r.now=t;assert(m.handle(r,false,false).status==401);}
  assert(get("xyz",0,1).status==400&&get(A,5,1).status==400);

  // Two screens copy one file at different speeds; bytes with zeros survive.
  std::string one,two;uint32_t steps=0;
  while((one.size()<file.size()||two.size()<file.size())&&++steps<200){
    t+=40;
    if(one.size()<file.size()){auto r=get(A,one.size(),1);if(r.status==200){assert(r.total==file.size());one.append(r.text(),r.length);}else assert(r.status==202);}
    if(steps%3==0&&two.size()<file.size()){auto r=get(A,two.size(),2);if(r.status==200)two.append(r.text(),r.length);}
    if(m.pending(t,false)){
      for(uint32_t at=0;at<file.size();at+=MediaRelay::Chunk)if(wants().find("\"offset\":"+std::to_string(at)+",")!=std::string::npos)assert(stored(put(A,at,file)));
    }
  }
  assert(one==file&&two==file&&!m.pending(t,false));

  t+=MediaRelay::KeepMs+1;
  // A buzzer window stops copies made in advance; the shown picture still comes, one piece at a time.
  assert(get(A,0,1,true,true).status==202&&strstr(get(A,0,1,true,true).text(),"\"hold\":true"));
  assert(get(B,0,3,true).status==202&&get(A,0,4).status==202);
  t+=100;assert(wants(true).find(B)==std::string::npos&&wants(true).find("\"window\":1")!=std::string::npos);
  assert(wants().find(B)!=std::string::npos);

  // A pult that goes away: the request stays until another pult answers, then lapses with its screen.
  t+=2000;assert(get(A,0,4).status==202&&m.pending(t,false));
  t+=MediaRelay::WantMs+1;assert(!m.pending(t,false)&&!stored(put(A,0,file)));

  // More screens than room: a picture on screen replaces one copied in advance, never the reverse.
  for(unsigned i=0;i<MediaRelay::Screens;++i)assert(get(A,0,100+i,true).status==202);
  assert(get(B,0,200,true).status==503&&get(B,0,200).status==202&&stored(put(B,0,file)));
  // Every screen on a file of its own still gets its next piece.
  t+=MediaRelay::WantMs+MediaRelay::KeepMs;
  std::vector<std::string> names;for(unsigned i=0;i<MediaRelay::Screens;++i)names.push_back(std::string(63,'c')+"0123456789"[i]);
  std::vector<std::string> got(names.size());
  for(unsigned round=0;round<60;++round){t+=30;
    for(unsigned i=0;i<names.size();++i)if(got[i].size()<file.size()){auto r=get(names[i],got[i].size(),i);if(r.status==200)got[i].append(r.text(),r.length);}
    for(unsigned i=0;i<names.size();++i)if(got[i].size()<file.size())for(unsigned k=0;k<2;++k){const uint32_t at=got[i].size()+k*MediaRelay::Chunk;if(at<file.size())put(names[i],at,file);}
  }
  for(const auto &g:got)assert(g==file);
  // Memory returns to the lamp after the last copy.
  t+=MediaRelay::ReleaseMs;m.pending(t,false);for(const auto &p:m.pieces)assert(!p.data);
  // Wrong sizes and oversized files are refused.
  assert(get(A,0,1).status==202);
  {const std::string q="sha="+A+"&offset=0&total=100";Request r;r.method="PUT";r.route="media";r.query=q.c_str();r.body="abc";r.length=3;r.device=7;r.now=t;assert(m.handle(r,false,false).status==400);}
  {const std::string q="sha="+A+"&offset=0&total=4000000000";Request r;r.method="PUT";r.route="media";r.query=q.c_str();r.body=file.data();r.length=MediaRelay::Chunk;r.device=7;r.now=t;assert(m.handle(r,false,false).status==400);}
  puts("media relay: ok");
}
