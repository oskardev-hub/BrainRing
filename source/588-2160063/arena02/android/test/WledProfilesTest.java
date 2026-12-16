package com.quizbuzzer.kolyademo;
import java.util.*;
public class WledProfilesTest {
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args){
  ok(WledCatalog.IDS.length==215&&WledCatalog.PALETTES.length==72);
  ok(WledCatalog.ids(true)[0]==0&&"Solid".equals(WledCatalog.NAMES[WledCatalog.ids(true)[0]]));
  Set<Integer> ids=new HashSet<Integer>();for(int fx:WledCatalog.IDS){ok(ids.add(fx)&&!WledCatalog.NAMES[fx].equals("Reserved"));ok(WledCatalog.defaults(fx).valid());}
  LedSettings baseline=new LedSettings();
  ok(Arrays.equals(baseline.effects,LedSettings.decode("1,10,40,55,0,0,1,0,0,2,0,2,0,2").effects));
  ok(Arrays.equals(baseline.effects,LedSettings.decode("3,10,40,55,0,3,4,0,5,6,0,6,5,6,7,0,100,45").effects));
  EffectProfile independent=WledCatalog.defaults(1);
  independent.brightness=14;ok(WledCatalog.defaults(1).brightness!=14);
  LedSettings s=new LedSettings();s.effects[2]=41;s.effects[3]=41;s.profiles[2][41].speed=0;s.profiles[3][41].speed=255;s.profiles[2][41].color=0xff123456;s.profiles[2][41].color2=0xffabcdef;s.profiles[2][41].color3=0xff000000;s.profiles[2][41].intensity=219;s.profiles[2][41].palette=71;s.profiles[2][41].c1=255;s.profiles[2][41].c2=0;s.profiles[2][41].c3=31;s.profiles[2][41].options=7;s.profiles[2][41].reverse=true;s.profiles[2][41].mirror=true;
  s.effects[2]=100;s.profile(2).speed=29;s.effects[2]=41;ok(s.profile(2).speed==0&&s.profile(3).speed==255);
  LedSettings copy=LedSettings.decode(s.encode());ok(copy.valid()&&copy.encode().equals(s.encode()));copy.profile(2).speed=25;ok(s.profile(2).speed==0);ok(s.copy().encode().equals(s.encode()));
  byte[] main=s.profile(2).packet(2,41),extra=s.profile(2).extraPacket(2,41);ok(main.length==20&&(main[4]&255)==0&&(main[5]&255)==100&&(main[6]&255)==7&&(main[16]&255)==219);ok((extra[4]&255)==71&&(extra[7]&255)==31&&(extra[8]&255)==7);for(byte[] packet:new byte[][]{main,extra}){int xor=0;for(byte b:packet)xor^=b&255;ok(xor==0);}
  LedSettings old=LedSettings.decode("3,10,40,67,0,3,4,8,5,10,0,6,12,10,11,0,100,45");ok(old.count==40&&old.effects[2]==69&&old.profile(0).speed==170&&old.valid());
  LightSettings l=new LightSettings();l.select(41);l.profiles[41].speed=0;l.speed=1;l.profiles[41].color=0xff123456;l.color=0xff123456;l.select(100);l.speed=99;l.select(41);ok(l.profiles[41].speed==0&&l.speed==1&&l.color==0xff123456);LightSettings lc=LightSettings.decode(l.encode());ok(lc.encode().equals(l.encode()));LightSettings legacy=LightSettings.decode("1,1,1,2,45,35,30,-19605,-9282305,0");ok(legacy.effect==9&&legacy.valid());
  for(int fx:WledCatalog.IDS){s.effects[0]=fx;s.profile(0).speed=255;s.profile(0).intensity=0;ok(s.valid());LightSettings lamp=new LightSettings();lamp.effect=fx;ok(MiniPacket.configValid(lamp.packet(),0x48));}
  System.out.println("PASS WLED catalog, 215 effects, 72 palettes, independent scene/effect history, 3 colors, native controls, copy/persistence and legacy migration");
 }
}
