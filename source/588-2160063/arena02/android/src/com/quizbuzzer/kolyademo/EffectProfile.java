package com.quizbuzzer.kolyademo;
/** Native WLED segment controls, retained independently for each scene/effect. */
public final class EffectProfile {
 public int speed=140,brightness=100,color=0,color2=0xff000000,color3=0xffffffff,intensity=128,palette=0,c1=128,c2=128,c3=16,options=0;public boolean reverse=false,mirror=false;
 public EffectProfile copy(){
   if(!valid())throw new IllegalArgumentException();
   EffectProfile p=new EffectProfile();
   p.speed=speed;p.brightness=brightness;p.color=color;p.color2=color2;p.color3=color3;
   p.intensity=intensity;p.palette=palette;p.c1=c1;p.c2=c2;p.c3=c3;
   p.options=options;p.reverse=reverse;p.mirror=mirror;
   return p;
 }
 public boolean valid(){return speed>=0&&speed<=255&&brightness>=1&&brightness<=100&&intensity>=0&&intensity<=255&&palette>=0&&palette<WledCatalog.PALETTES.length&&c1>=0&&c1<=255&&c2>=0&&c2<=255&&c3>=0&&c3<=31&&options>=0&&options<=7;}
 public String encode(){return speed+":"+brightness+":"+color+":"+color2+":"+color3+":"+intensity+":"+palette+":"+c1+":"+c2+":"+c3+":"+options+":"+(reverse?1:0)+":"+(mirror?1:0);}
 public static EffectProfile decode(String raw){String[] a=raw.split(":");if(a.length!=13)throw new IllegalArgumentException();int[] v=new int[13];for(int i=0;i<13;i++)v[i]=Integer.parseInt(a[i]);EffectProfile p=new EffectProfile();p.speed=v[0];p.brightness=v[1];p.color=v[2];p.color2=v[3];p.color3=v[4];p.intensity=v[5];p.palette=v[6];p.c1=v[7];p.c2=v[8];p.c3=v[9];p.options=v[10];p.reverse=v[11]!=0;p.mirror=v[12]!=0;if(!p.valid())throw new IllegalArgumentException();return p;}
 static void rgb(byte[] b,int at,int c){b[at]=(byte)(c>>16);b[at+1]=(byte)(c>>8);b[at+2]=(byte)c;}
 public byte[] packet(int scene,int fx){byte[] b=new byte[20];b[0]=0x49;b[1]=4;b[2]=(byte)scene;b[3]=(byte)fx;b[4]=(byte)speed;b[5]=(byte)brightness;b[6]=(byte)((color!=0?1:0)|(reverse?2:0)|(mirror?4:0));rgb(b,7,color);rgb(b,10,color2);rgb(b,13,color3);b[16]=(byte)intensity;MiniPacket.checksum(b);return b;}
 public byte[] extraPacket(int scene,int fx){byte[] b=new byte[20];b[0]=0x4a;b[1]=4;b[2]=(byte)scene;b[3]=(byte)fx;b[4]=(byte)palette;b[5]=(byte)c1;b[6]=(byte)c2;b[7]=(byte)c3;b[8]=(byte)options;MiniPacket.checksum(b);return b;}
 public static EffectProfile fromBlob(byte[] b,int at){EffectProfile p=new EffectProfile();int flags=b[at+3]&255;if(flags>7)throw new IllegalArgumentException();p.speed=b[at+1]&255;p.brightness=b[at+2]&255;p.reverse=(flags&2)!=0;p.mirror=(flags&4)!=0;p.color=(flags&1)==0?0:readRgb(b,at+4);p.color2=readRgb(b,at+7);p.color3=readRgb(b,at+10);p.intensity=b[at+13]&255;p.palette=b[at+14]&255;p.c1=b[at+15]&255;p.c2=b[at+16]&255;p.c3=b[at+17]&255;p.options=b[at+18]&255;if(!p.valid())throw new IllegalArgumentException();return p;}
 static int readRgb(byte[] b,int at){return 0xff000000|((b[at]&255)<<16)|((b[at+1]&255)<<8)|(b[at+2]&255);}
 public static int sceneColor(int scene,int team){switch(scene){case 0:return 0xff8273ff;case 1:return 0xff46dcb4;case 3:return 0xff00ff3e;case 4:case 8:return 0xffff1218;case 5:case 6:return 0xffffba2d;case 9:return 0xffffa342;default:return team;}}
 public static int legacy(int id){int[] map={0,2,1,10,9,0,25,12,100,65,1,12,17,69,41,15,13,20,100,24,25,25};return id>=0&&id<map.length?map[id]:0;}
}
