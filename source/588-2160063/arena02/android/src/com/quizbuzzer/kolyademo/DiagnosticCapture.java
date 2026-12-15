package com.quizbuzzer.kolyademo;
import java.nio.*;
final class DiagnosticCapture {
 private static final int HEADER=28,RECORD=30,MAX=238;
 private final long expectedTag;DiagnosticCapture(){this(0);}DiagnosticCapture(long tag){expectedTag=tag;}
 private final StringBuilder text=new StringBuilder();private long boot=-1,next,stop;private int pages;private boolean done,gap;
 static long u(int v){return v&0xffffffffL;}
 boolean accept(byte[] data){if(done||data==null||data.length<HEADER||data.length>MAX)return false;ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);if(b.getInt()!=0x31505242)return false;long id=u(b.getInt()),first=u(b.getInt()),after=u(b.getInt()),end=u(b.getInt());int flags=b.get()&255,count=b.get()&255;int reserved=b.getShort()&65535;long tag=u(b.getInt());if(tag!=expectedTag||id==0||reserved!=0||count>7||data.length!=HEADER+count*RECORD||(flags&~15)!=0||(flags&8)!=0)return false;
  if((after-first&0xffffffffL)>(end-first&0xffffffffL)||(after-first&0xffffffffL)>64||count>(after-first&0xffffffffL))return false;
  if(pages==0){if((flags&1)==0)return false;boot=id;stop=end;}else if((flags&1)!=0||boot!=id||next!=first||stop!=end)return false;
  if(((flags&2)!=0)!=(after==end)||((flags&2)==0&&after==first))return false;
  StringBuilder chunk=new StringBuilder();for(int i=0;i<count;i++){char role=(char)(b.get()&255);long eventBoot=u(b.getInt()),ms=u(b.getInt()),epoch=u(b.getInt()),seq=u(b.getInt());int code=b.get()&255,a=b.getInt(),x=b.getInt(),c=b.getInt();if((role!='L'&&role!='B')||eventBoot==0||code<1||code>15)return false;chunk.append("BRD1 ").append(role).append(' ').append(eventBoot).append(' ').append(ms).append(' ').append(epoch).append(' ').append(seq).append(' ').append(code).append(' ').append(a).append(' ').append(x).append(' ').append(c).append('\n');}
  text.append(chunk);next=after;gap|=(flags&4)!=0;done=(flags&2)!=0;return ++pages<=12;
 }
 boolean done(){return done;}String report(){return "Controller capture: "+(done?(gap?"PARTIAL (overwritten)":"COMPLETE snapshot"):"INCOMPLETE")+"; pages="+pages+"\n"+text;}
}
