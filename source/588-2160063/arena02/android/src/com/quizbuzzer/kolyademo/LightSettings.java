package com.quizbuzzer.kolyademo;

public final class LightSettings {

  public static final String[] EFFECTS = WledCatalog.NAMES;

  public boolean mode = false, on = true, cycle = false;

  public int effect = 9, brightness = 45, speed = 35, interval = 30, color = 0xffffb36b, color2 = 0xff725cff;

  public final EffectProfile[] profiles=new EffectProfile[EFFECTS.length];
  public final int[] secondary=new int[EFFECTS.length];
  public LightSettings(){this(true);}
  private LightSettings(boolean init){if(!init)return;for(int i=0;i<profiles.length;i++){profiles[i]=WledCatalog.defaults(i);profiles[i].speed=89;profiles[i].brightness=45;profiles[i].color=0xffffb36b;secondary[i]=0xff725cff;}}
  public void remember(){EffectProfile p=profiles[effect];if(Math.max(1,p.speed*100/255)!=speed)p.speed=speed*255/100;p.brightness=brightness;p.color=color;secondary[effect]=color2;}
  public void select(int fx){remember();effect=fx;EffectProfile p=profiles[fx];speed=Math.max(1,p.speed*100/255);brightness=p.brightness;color=p.color;color2=secondary[fx];}
  public void mergeProfiles(LightSettings old){for(int i=0;i<profiles.length;i++){profiles[i]=old.profiles[i].copy();secondary[i]=old.secondary[i];}remember();}
  public LightSettings copy() {
    LightSettings c = new LightSettings(false);
    c.mode = mode;
    c.on = on;
    c.cycle = cycle;
    c.effect = effect;
    c.brightness = brightness;
    c.speed = speed;
    c.interval = interval;
    c.color = color;
    c.color2 = color2;
    for(int i=0;i<profiles.length;i++){c.profiles[i]=profiles[i].copy();c.secondary[i]=secondary[i];}
    return c;
  }

  public boolean valid() {
    return effect >= 0 && effect < EFFECTS.length && brightness >= 1 && brightness <= 100 && speed >= 1 && speed <= 100 && interval >= 5 && interval <= 120;
  }

  public byte[] packet() {
    byte[] b = new byte[20];
    b[0] = 0x48;
    b[1] = 4;
    b[2] = (byte) (mode ? 1 : 0);
    b[3] = (byte) (on ? 1 : 0);
    b[4] = (byte) effect;
    b[5] = (byte) brightness;
    b[6] = (byte) speed;
    b[7] = (byte) interval;
    for (int i = 0; i < 3; i++) {
      b[8 + i] = (byte) (color >> (16 - i * 8));
      b[11 + i] = (byte) (color2 >> (16 - i * 8));
    }
    b[14] = (byte) (cycle ? 1 : 0);
    MiniPacket.checksum(b);
    return b;
  }

  public static LightSettings fromPacket(byte[] b) {
    if (!MiniPacket.configValid(b, 0x48))
      return null;
    LightSettings c = new LightSettings();
    c.mode = b[2] != 0;
    c.on = b[3] != 0;
    c.effect = b[4] & 255;
    c.brightness = b[5] & 255;
    c.speed = b[6] & 255;
    c.interval = b[7] & 255;
    c.color = 0xff000000 | ((b[8] & 255) << 16) | ((b[9] & 255) << 8) | (b[10] & 255);
    c.color2 = 0xff000000 | ((b[11] & 255) << 16) | ((b[12] & 255) << 8) | (b[13] & 255);
    c.cycle = b[14] != 0;
    return c;
  }

  public String encode() {
    remember();
    String head="3," + (mode ? 1 : 0) + "," + (on ? 1 : 0) + "," + effect + "," + brightness + "," + speed + "," + interval + "," + color + "," + color2 + "," + (cycle ? 1 : 0);
    StringBuilder b=new StringBuilder(head);for(int i=0;i<profiles.length;i++)b.append("|").append(profiles[i].encode()).append(":").append(secondary[i]);return b.toString();
  }

  public static LightSettings decode(String raw) {
    LightSettings c = new LightSettings();
    try {
      String[] sections=raw.split("\\|");String[] a = sections[0].split(",");
      if (a.length != 10 || (!a[0].equals("1")&&!a[0].equals("3")))
        return c;
      c.mode = a[1].equals("1");
      c.on = a[2].equals("1");
      c.effect = Integer.parseInt(a[3]);
      c.brightness = Integer.parseInt(a[4]);
      c.speed = Integer.parseInt(a[5]);
      c.interval = Integer.parseInt(a[6]);
      c.color = Integer.parseInt(a[7]);
      c.color2 = Integer.parseInt(a[8]);
      c.cycle = a[9].equals("1");
      if(!c.valid())return new LightSettings();
      if(a[0].equals("3")){if(sections.length!=1+EFFECTS.length)return new LightSettings();for(int i=0;i<EFFECTS.length;i++){int colon=sections[i+1].lastIndexOf(':');c.profiles[i]=EffectProfile.decode(sections[i+1].substring(0,colon));c.secondary[i]=Integer.parseInt(sections[i+1].substring(colon+1));}}
      else {int[] legacy={0,2,9,38,66,17,67,46,2,1,41,15,20,69};c.effect=legacy[c.effect<legacy.length?c.effect:0];for(EffectProfile p:c.profiles)p.speed=c.speed*255/100;}
      c.remember();return c;
    } catch (Exception e) {
      return new LightSettings();
    }
  }
}
