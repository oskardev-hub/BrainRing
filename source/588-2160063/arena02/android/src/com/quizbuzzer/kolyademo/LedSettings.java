package com.quizbuzzer.kolyademo;

public final class LedSettings {

  public static final String[] SCENES = { "Читання питання", "Очікування натискання", "Команда відповідає", "Правильна відповідь", "Неправильна відповідь", "Пауза", "Час вийшов", "Гру завершено", "Фальстарт", "Ніхто не відповів" };

  public static final String[] EFFECTS = WledCatalog.NAMES;

  public static final String[] EXPLANATIONS = { "Незмінний колір без анімації.", "Плавний підйом і спад яскравості.", "Чергує світло та темряву.", "М’який вогник рухається до краю та повертається.", "Рухома райдуга. Змінює колір команди; наприкінці таймера прискорюється.", "Коротке світле підтвердження.", "Два короткі спалахи, потім тьмяний колір.", "Поступове згасання.", "Легкий пульс напруги зі збереженням кольору команди.", "Хвиля від центра. Правильно — зелений, неправильно — червоний незалежно від кольору команди.", "Два м’які червоні імпульси для помилки або фальстарту.", "Тепле світло повільно згасає перед наступним питанням.", "Золоті відблиски м’яко рухаються по кольору переможця." };

  public int indicatorEffect = 0, indicatorBrightness = 100, indicatorSpeed = 45;

  public int pin = 48, count = 1, speed = 55, order = 0;

  public final int[] effects = { 10, 9, 69, 0, 1, 0, 25, 0, 1, 12 };
  public final EffectProfile[][] profiles = new EffectProfile[10][EFFECTS.length];
  public LedSettings(){this(true);}
  private LedSettings(boolean init){if(!init)return;for(int s=0;s<10;s++)for(int e=0;e<EFFECTS.length;e++)profiles[s][e]=WledCatalog.defaults(e);profiles[2][69].palette=2;}
  public EffectProfile profile(int scene){return profiles[scene][effects[scene]];}
  public LedSettings copy() {
    LedSettings c = new LedSettings(false);
    c.pin = pin;
    c.count = count;
    c.speed = speed;
    c.order = order;
    c.indicatorEffect = indicatorEffect;
    c.indicatorBrightness = indicatorBrightness;
    c.indicatorSpeed = indicatorSpeed;
    System.arraycopy(effects, 0, c.effects, 0, effects.length);
    for(int s=0;s<10;s++)for(int e=0;e<EFFECTS.length;e++)c.profiles[s][e]=profiles[s][e].copy();
    return c;
  }

  public boolean valid() {
    if (indicatorEffect < 0 || indicatorEffect > 2 || indicatorBrightness < 1 || indicatorBrightness > 100 || indicatorSpeed < 1 || indicatorSpeed > 100)
      return false;
    if ((pin != 48 && pin != 10) || count < 1 || count > 2048 || (pin == 48 && count != 1) || speed < 1 || speed > 100 || order < 0 || order > 1)
      return false;
    for (int e : effects) if (e < 0 || e >= EFFECTS.length)
      return false;
    for(EffectProfile[] row:profiles)for(EffectProfile p:row)if(!p.valid())return false;
    return true;
  }

  public String encode() {
    StringBuilder s = new StringBuilder("5," + pin + "," + count + "," + speed + "," + order);
    for (int e : effects) s.append(',').append(e);
    s.append(',').append(indicatorEffect).append(',').append(indicatorBrightness).append(',').append(indicatorSpeed);
    for(EffectProfile[] row:profiles)for(EffectProfile p:row)s.append('|').append(p.encode());
    return s.toString();
  }

  public static LedSettings decode(String value) {
    LedSettings c = new LedSettings();
    try {
      String[] sections=value.split("\\|");
      String[] parts = sections[0].split(",");
      int version = Integer.parseInt(parts[0]);
      if (version != 1 && version != 2 && version != 3 && version != 5 || parts.length != (version == 1 ? 14 : version == 2 ? 15 : 18))
        return c;
      c.pin = Integer.parseInt(parts[1]);
      c.count = Integer.parseInt(parts[2]);
      c.speed = Integer.parseInt(parts[3]);
      c.order = Integer.parseInt(parts[4]);
      for (int i = 0; i < (version == 1 ? 9 : 10); i++) c.effects[i] = Integer.parseInt(parts[5 + i]);
      if (version >= 3) {
        c.indicatorEffect = Integer.parseInt(parts[15]);
        c.indicatorBrightness = Integer.parseInt(parts[16]);
        c.indicatorSpeed = Integer.parseInt(parts[17]);
      }
      // Known legacy defaults are already replaced by modern wire IDs.
      // Do not remap them a second time as indexes into the legacy table.
      boolean initial = version == 1 && java.util.Arrays.equals(
          java.util.Arrays.copyOf(c.effects, 9), new int[]{0,1,0,0,2,0,2,0,2});
      boolean recommended = initial || (version != 5 && java.util.Arrays.equals(
          c.effects, new int[]{3,4,0,5,6,0,6,5,6,7}));
      if (recommended) {
        LedSettings defaults = new LedSettings();
        System.arraycopy(defaults.effects,0,c.effects,0,c.effects.length);
        if(initial)c.speed=defaults.speed;
      }
      if(version==5){if(sections.length!=1+10*EFFECTS.length)return new LedSettings();for(int s=0;s<10;s++)for(int e=0;e<EFFECTS.length;e++)c.profiles[s][e]=EffectProfile.decode(sections[1+s*EFFECTS.length+e]);}
      else {for(EffectProfile[] row:c.profiles)for(EffectProfile p:row)p.speed=c.speed*255/100;if(!recommended)for(int i=0;i<10;i++)c.effects[i]=EffectProfile.legacy(c.effects[i]);
        // Preserve the actual fixed legacy signals as selectable effects.
        c.effects[2]=69;c.effects[3]=0;c.effects[4]=1;c.effects[7]=0;c.effects[8]=1;
      }
      if (!c.valid())
        return new LedSettings();
    } catch (Exception e) {
      return new LedSettings();
    }
    return c;
  }

  public static int scene(Game g) {
    if (g.phase == Game.PAUSED)
      return 5;
    if (g.phase == Game.EXPIRED)
      return 6;
    if (g.phase == Game.GAME_OVER)
      return 7;
    if (g.phase == Game.WON)
      return 2;
    if (g.phase == Game.OPEN)
      return 1;
    if (g.phase == Game.DONE)
      return g.resolved ? 3 : 5;
    if (g.phase == Game.READING && g.earlyTeam >= 0)
      return 8;
    return 0;
  }
}
