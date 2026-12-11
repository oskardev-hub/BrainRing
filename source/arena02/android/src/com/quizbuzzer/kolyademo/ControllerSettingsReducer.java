package com.quizbuzzer.kolyademo;
import java.util.Arrays;
/** Domain decoding for controller configuration. No Activity, preferences, rendering or transport.
 * Validates complete frames before mutation. The caller owns the mutable model until UI migration. */
final class ControllerSettingsReducer {
 static final class Result {
  final boolean accepted,changed;final int team;final LightSettings lamp;
  Result(boolean accepted,boolean changed,int team,LightSettings lamp){this.accepted=accepted;this.changed=changed;this.team=team;this.lamp=lamp;}
 }
 private static Result result(boolean ok,boolean changed,LightSettings lamp){return new Result(ok,changed,-1,lamp);}
 static Result apply(Game game,LedSettings led,LightSettings lamp,byte[] p){
  if(p==null||p.length<2)return result(false,false,lamp);
  int kind=p[0]&255;
  if(kind==0x57)return result(true,false,lamp);
  if(kind==0x4e){
   int team=p[1]&255;String name=TeamNames.decode(Arrays.copyOfRange(p,2,p.length));
   if(team>=Game.MAX_TEAMS||name==null)return result(false,false,lamp);
   boolean changed=!name.equals(game.names[team]);game.names[team]=name;return new Result(true,changed,team,lamp);
  }
  if(kind==0x4b){
   if(p.length!=222||p[1]!=1)return result(false,false,lamp);
   EffectProfile[] profiles=new EffectProfile[11];int[] effects=new int[11];
   try{for(int i=0;i<11;i++){effects[i]=p[2+i*20]&255;if(effects[i]>=WledCatalog.NAMES.length)return result(false,false,lamp);profiles[i]=EffectProfile.fromBlob(p,2+i*20);}}
   catch(RuntimeException invalid){return result(false,false,lamp);}
   for(int i=0;i<10;i++){led.effects[i]=effects[i];led.profiles[i][effects[i]]=profiles[i];}
   lamp.effect=effects[10];lamp.profiles[lamp.effect]=profiles[10];lamp.speed=Math.max(1,profiles[10].speed*100/255);lamp.brightness=profiles[10].brightness;lamp.color=profiles[10].color==0?0xffffb36b:profiles[10].color;lamp.color2=profiles[10].color2;lamp.secondary[lamp.effect]=lamp.color2;
   return result(true,true,lamp);
  }
  if(!MiniPacket.configValid(p,kind))return result(false,false,lamp);
  if(kind==0x48){
   byte[] prior=lamp.packet();boolean changed=false;
   for(int i=2;i<15;i++)changed|=p[i]!=prior[i];
   if(!changed)return result(true,false,lamp);
   LightSettings fresh=LightSettings.fromPacket(p);fresh.mergeProfiles(lamp);return result(true,true,fresh);
  }
  if(kind==0x43){for(int i=0;i<4;i++)game.colors[i]=0xff000000|((p[2+i*3]&255)<<16)|((p[3+i*3]&255)<<8)|(p[4+i*3]&255);}
  else if(kind==0x46){
   for(int i=0;i<10;i++)led.effects[i]=p[2+i]&255;
   led.speed=p[12]&127;game.autoAdvance=(p[12]&128)!=0;game.brightness=100;game.waitSeconds=p[14]&255;game.seconds=(p[15]&255)|((p[16]&255)<<8);game.timeoutMode=0;
  }else if(kind==0x47){
   game.falseStartBlock=(p[15]&1)!=0;game.falseStartPoint=(p[15]&2)!=0;game.falseStartPenalty=Math.max(1,p[16]&255);
   led.indicatorEffect=p[12]&255;led.indicatorBrightness=100;led.indicatorSpeed=p[14]==0?45:p[14]&255;
   game.attemptLimit=p[2]&255;game.useQueue=p[3]!=0;game.wrongMode=p[4]&255;game.points=p[5]&255;game.wrongPenalty=p[6]&255;game.maxQuestions=(p[7]&255)|((p[8]&255)<<8);game.targetScore=(p[9]&255)|((p[10]&255)<<8);
   for(int i=0;i<4;i++)game.active[i]=(p[11]&(1<<i))!=0;
  }else if(kind==0x53){
   int round=Math.max(1,(p[10]&255)|((p[11]&255)<<8));boolean changed=game.round!=round;game.round=round;game.anchorQuestion=round;game.anchorToken=game.lastToken;
   for(int i=0;i<4;i++)if((game.wideScoreMask&(1<<i))==0){int score=(short)((p[2+i*2]&255)|((p[3+i*2]&255)<<8));changed|=game.scores[i]!=score;game.scores[i]=score;}
   return result(true,changed,lamp);
  }else if(kind==0x73){
   boolean changed=false;
   for(int i=0;i<4;i++){int score=FirmwareFile.word(p,2+i*4);changed|=game.scores[i]!=score;game.scores[i]=score;}
   game.wideScoreMask|=15;
   return result(true,changed,lamp);
  }else return result(false,false,lamp);
  return result(true,true,lamp);
 }
 private ControllerSettingsReducer(){}
}
