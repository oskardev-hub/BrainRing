package com.quizbuzzer.kolyademo;

/** ESP-owned settings. UI values are populated only from controller readback. */
public final class ArtNetSettings {
  public boolean enabled, online, globalRead, broadcast=false, discovery=false;
  public String target="192.168.1.100", localIp="0.0.0.0";
  public int universe=64, pulse=100, sent, error, loaded, fixtures=12;
  public boolean rgbRead;
  public final int[] channel=new int[16], value=new int[16], hold=new int[16];
  public ArtNetSettings() { for(int i=0;i<16;i++) { channel[i]=i+1; value[i]=255; } }
  public static byte[] packet(int cmd,int index) { byte[] p=new byte[20]; p[0]=0x64; p[1]=4; p[2]=(byte)cmd; p[3]=(byte)index; MiniPacket.checksum(p); return p; }
  public static int[] ip(String text) {
    String[] parts=text.trim().split("\\.",-1); if(parts.length!=4) throw new IllegalArgumentException("Введіть IPv4 комп’ютера MagicQ");
    int[] ip=new int[4];
    for(int i=0;i<4;i++) { if(!parts[i].matches("[0-9]{1,3}")) throw new IllegalArgumentException("Перевірте IPv4"); ip[i]=Integer.parseInt(parts[i]); if(ip[i]>255) throw new IllegalArgumentException("Перевірте IPv4"); }
    if(ip[0]==0 || ip[0]>=224) throw new IllegalArgumentException("Потрібна IPv4-адреса комп’ютера з MagicQ"); return ip;
  }
  public static byte[] global(boolean on,String address,int universe,int pulse) {
    if(universe<0 || universe>32767 || pulse<50 || pulse>5000) throw new IllegalArgumentException("Universe: 0–32767; імпульс: 50–5000 мс");
    int[] ip=ip(address); byte[] p=packet(1,on?1:0); for(int i=0;i<4;i++) p[4+i]=(byte)ip[i];
    p[8]=(byte)universe; p[9]=(byte)(universe>>8); p[10]=(byte)pulse; p[11]=(byte)(pulse>>8); MiniPacket.checksum(p); return p;
  }
  public static byte[] global(boolean on,String address,int universe,int pulse,int fixtures) {
    if(fixtures<1 || fixtures>165) throw new IllegalArgumentException("Світильники: 1–165");
    byte[] p=global(on,address,universe,pulse); p[13]=(byte)fixtures; p[14]=(byte)0xa5; MiniPacket.checksum(p); return p;
  }
  public static byte[] global(boolean on,String address,int universe,int pulse,int fixtures,boolean broadcast) {
    byte[] p=global(on,address,universe,pulse,fixtures);p[12]=(byte)(broadcast?1:0);MiniPacket.checksum(p);return p;
  }
  public static byte[] mapping(int event,int channel,int value,int hold) {
    if(event<0 || event>=16 || channel<0 || channel>512 || value<0 || value>255 || hold<0 || hold>1) throw new IllegalArgumentException("Канал: 0–512; значення: 0–255");
    byte[] p=packet(2,event); p[4]=(byte)channel; p[5]=(byte)(channel>>8); p[6]=(byte)value; p[7]=(byte)hold; MiniPacket.checksum(p); return p;
  }
  /** Only a newly covered, confirmed mapping is a local conflict. The lamp
   * checks its own complete map, including rows this phone has not received. */
  int newRgbConflict(int nextCount) {
    if(!rgbRead || nextCount<=fixtures) return -1;
    int oldEnd=16+3*fixtures, nextEnd=16+3*nextCount;
    for(int i=0;i<channel.length;i++)
      if((loaded&(1<<i))!=0 && channel[i]>oldEnd && channel[i]<=nextEnd) return i;
    return -1;
  }
  private static String address(byte[] p,int start) { return (p[start]&255)+"."+(p[start+1]&255)+"."+(p[start+2]&255)+"."+(p[start+3]&255); }
  public static boolean response(byte[] p) { if(p==null || p.length!=20 || p[0]!=0x65 || p[1]!=4) return false; int sum=0; for(byte b:p) sum^=b&255; return sum==0 && ((p[2]&255)==255 || (p[2]&255)==254 || (p[2]&255)<16); }
  public boolean read(byte[] p) {
    if(!response(p)) return false;
    int index=p[2]&255;
    if(index==255) {
      int u=(p[8]&255)|((p[9]&255)<<8), ms=(p[10]&255)|((p[11]&255)<<8);
      if((p[3]&255)>1 || u>32767 || ms<50 || ms>5000) return false;
      enabled=p[3]!=0; target=address(p,4); universe=u; pulse=ms; online=p[12]!=0; localIp=address(p,13); sent=p[17]&255; error=p[18]&63; broadcast=((p[18]&255)>>6)==1; discovery=((p[18]&255)>>6)==2; globalRead=true;
    } else if(index==254) {
      int count=p[3]&255;
      if((p[4]&255)!=0xa5 || p[5]!=1 || count<1 || count>165) return false;
      fixtures=count; rgbRead=true;
    } else {
      int ch=(p[3]&255)|((p[4]&255)<<8); if(ch>512 || (p[6]&255)>1) return false;
      channel[index]=ch; value[index]=p[5]&255; hold[index]=p[6]&255; loaded|=1<<index;
    }
    return true;
  }
}
