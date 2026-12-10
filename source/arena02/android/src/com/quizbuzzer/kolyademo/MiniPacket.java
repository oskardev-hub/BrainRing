package com.quizbuzzer.kolyademo;

public final class MiniPacket {

  public static byte[] packet(int magic, int sequence) {
    byte[] b = new byte[20];
    b[0] = (byte) magic;
    b[1] = 4;
    b[17] = (byte) sequence;
    b[18] = (byte) (sequence >> 8);
    return b;
  }

  public static void checksum(byte[] b) {
    b[19] = 0;
    for (int i = 0; i < 19; i++) b[19] ^= b[i];
  }

  public static byte[] state(Game g, LedSettings settings, int scene, int sequence) {
    int team = g.phase == Game.READING ? g.earlyTeam : g.winner;
    int color = team >= 0 ? g.colors[team] : 0;
    if (scene == 7) { color = g.resultColor(g.lastTick); team = -1;
      int leaders = g.leadingTeams();
      if (leaders != 0 && (leaders & (leaders-1)) == 0) for (int i = 0; i < 4; i++) if ((leaders & (1 << i)) != 0) team = i;
    }
    if ((scene == 3 || scene == 4 || scene == 9) && g.outcome != 0)
      color = g.outcomeColor;
    if (scene == 3)
      color = 0xff00ff3e;
    else if (scene == 4 || scene == 8)
      color = 0xffff1218;
    byte[] b = packet(0x4c, sequence);
    b[2] = (byte) g.phase;
    b[3] = (byte) (team>=4?0:team+1);
    b[4] = (byte) g.brightness;
    b[5] = (byte) (color >> 16);
    b[6] = (byte) (color >> 8);
    b[7] = (byte) color;
    scene = Math.max(0, Math.min(9, scene));
    b[8] = (byte) settings.effects[scene];
    b[9] = (byte) settings.pin;
    b[10] = (byte) settings.count;
    b[11] = (byte) (settings.count >> 8);
    b[12] = (byte) Math.max(1,settings.profile(scene).speed*100/255);
    b[13] = (byte) settings.order;
    b[14] = (byte) scene;
    for (int i = 0; i < 4; i++) if (!g.blocked(i))
      b[15] |= (byte) (1 << i);
    b[16] = (byte) g.round;
    checksum(b);
    return b;
  }

  public static byte[] colors(Game g) {
    byte[] b = packet(0x43, 0);
    for (int i = 0; i < 4; i++) {
      b[2 + i * 3] = (byte) (g.colors[i] >> 16);
      b[3 + i * 3] = (byte) (g.colors[i] >> 8);
      b[4 + i * 3] = (byte) g.colors[i];
    }
    checksum(b);
    return b;
  }

  public static byte[] effects(Game g, LedSettings settings) {
    byte[] b = packet(0x46, 0);
    for (int i = 0; i < 10; i++) b[2 + i] = (byte) settings.effects[i];
    b[12] = (byte) (settings.speed | (g.autoAdvance ? 128 : 0));
    b[13] = (byte) g.brightness;
    b[14] = (byte) g.waitSeconds;
    b[15] = (byte) g.seconds;
    b[16] = (byte) (g.seconds >> 8);
    checksum(b);
    return b;
  }

  public static int[] hardware(byte[] b) {
    if (b == null || b.length != 8 || b[0] != 0x50 || b[1] != 4)
      return null;
    int team = b[4] & 255, action = b[7] & 255;
    if (action > 12 || ((action == 0 || action == 12) && team >= Game.MAX_TEAMS) || (action > 0 && action != 12 && team != 255 && !((action == 6 || action == 7) && team < Game.MAX_TEAMS)) || (b[5] != 0 && b[5] != 1))
      return null;
    return new int[] { (b[2] & 255) | ((b[3] & 255) << 8), team, b[5], b[6] & 255, action };
  }

  private static final int SNAPSHOT_FIELDS = 17;
  private static final int SCOPED_SNAPSHOT_FIELDS = 19;

  static int[] snapshot(byte[] b, boolean scoped) {
    if (!scoped) return snapshot(b);
    if (b == null || b.length != 20 || b[0] != 0x58) return null;

    // Decode through the existing snapshot validator and preserve its UI indices.
    byte[] legacy = new byte[20];
    legacy[0] = 0x54;
    legacy[1] = 4;
    legacy[2] = (byte) (b[2] & 7);
    legacy[3] = (byte) (b[3] & 63);
    legacy[4] = b[1];
    legacy[5] = (byte) (b[4] & 15);
    legacy[6] = (byte) ((b[3] & 64) != 0 ? 48 : 10);
    System.arraycopy(b, 5, legacy, 7, 5);
    legacy[12] = (byte) ((b[3] & 255) >>> 7);
    legacy[13] = b[10];
    int queue = (b[11] & 255) | ((b[12] & 255) << 8) | ((b[13] & 255) << 16);
    for (int i = 0; i < 4; ++i) {
      int member = (queue >>> (6 * i)) & 63;
      legacy[14 + i] = (byte) (member == 63 ? 255 : member);
    }
    legacy[18] = (byte) ((b[4] & 0xf0) | ((b[2] & 255) >>> 4));
    legacy[19] = (byte) ((b[2] >>> 3) & 1);
    int[] fields = snapshot(legacy);
    if (fields == null) return null;

    int[] full = java.util.Arrays.copyOf(fields, SCOPED_SNAPSHOT_FIELDS);
    full[SNAPSHOT_FIELDS] = (b[16] & 255) | ((b[17] & 255) << 8) | ((b[18] & 255) << 16) | ((b[19] & 255) << 24);
    full[SNAPSHOT_FIELDS + 1] = (b[14] & 255) | ((b[15] & 255) << 8);
    return full;
  }

  public static int[] snapshot(byte[] b) {
    if (b == null || b.length != 20 || b[0] != 0x54 || b[1] != 4 || b[2] < 0 || b[2] > 7 || (b[3] & 255) > Game.MAX_TEAMS || (b[6] != 10 && b[6] != 48) || (b[5] & 255) > 15 || (b[19] & 255) > 1)
      return null;
    int pixels = (b[10] & 255) | ((b[11] & 255) << 8);
    if (pixels < 1 || pixels > 2048 || b[6] == 48 && pixels != 1 || (b[9] & 255) < 20 || (b[9] & 255) > 100 || (b[12] & 255) > 1 || (b[13] & 255) < 1 || (b[13] & 255) > 100 || (b[18] & 15) > 9)
      return null;
    boolean[] queued = new boolean[Game.MAX_TEAMS];
    for (int i = 14; i < 18; i++) {
      int q = b[i] & 255;
      if (q == 255)
        continue;
      if (q >= Game.MAX_TEAMS || queued[q])
        return null;
      queued[q] = true;
    }
    if ((b[2] == 3 || b[2] == 6) && b[3] == 0)
      return null;
    return new int[] { b[2], b[3] & 255, b[4] & 255, b[6], ((b[7] & 255) | ((b[8] & 255) << 8)) * 100, b[9] & 255, pixels, b[12] & 255, b[13] & 255, b[14] & 255, b[15] & 255, b[16] & 255, b[17] & 255, b[18] & 15, b[5] & 255, b[19] & 255, (b[18] & 255) >> 4 };
  }

  public static boolean configValid(byte[] b, int kind) {
    if (b == null || b.length != 20 || (b[0] & 255) != kind || b[1] != 4)
      return false;
    int sum = 0;
    for (byte v : b) sum ^= v & 255;
    if (sum != 0)
      return false;
    if (kind == 0x74) {
      if (b[2]!=1 || (b[3]&255)>2 || (b[4]&255)<1 || (b[4]&255)>100 || b[5]!=100) return false;
      for (int i=6;i<17;i++) if (b[i]!=0) return false;
      return true;
    }
    if (kind == 0x48)
      return (b[2] & 255) <= 1 && (b[3] & 255) <= 1 && (b[4] & 255) < LightSettings.EFFECTS.length && (b[5] & 255) >= 1 && (b[5] & 255) <= 100 && (b[6] & 255) >= 1 && (b[6] & 255) <= 100 && (b[7] & 255) >= 5 && (b[7] & 255) <= 120 && (b[14] & 255) <= 1;
    if (kind == 0x46) {
      for (int i = 2; i < 12; i++) if ((b[i] & 255) >= LedSettings.EFFECTS.length)
        return false;
      int speed = b[12] & 127, seconds = (b[15] & 255) | ((b[16] & 255) << 8);
      return speed >= 1 && speed <= 100 && (b[13] & 255) >= 20 && (b[13] & 255) <= 100 && (b[14] & 255) <= 120 && (seconds == 0 || seconds >= 3 && seconds <= 300);
    }
    if (kind == 0x47) {
      if ((b[15] & 255) > 3 || (b[16] & 255) > 20)
        return false;
      int q = (b[7] & 255) | ((b[8] & 255) << 8), goal = (b[9] & 255) | ((b[10] & 255) << 8);
      // Arena owns scoring and reports zero classic points. Classic editors still
      // require 1..20; an incoming Arena snapshot must not break BLE hydration.
      return (b[3] & 255) <= 1 && (b[4] & 255) <= 1 && (b[5] & 255) <= 20 && (b[6] & 255) <= 20 && q <= 500 && goal <= 9999 && (b[11] & 255) <= 15
          && (b[12] & 255) <= 2 && (b[13] & 255) <= 100 && (b[14] & 255) <= 100;
    }
    if (kind == 0x53)
      return ((b[10] & 255) | ((b[11] & 255) << 8)) >= 1;
    if (kind == 0x73) {
      if (b[18] != 1) return false;
      for(int i=0;i<4;i++)if(FirmwareFile.word(b,2+i*4)==Integer.MIN_VALUE)return false;
      return true;
    }
    return kind == 0x43;
  }

  public static byte[] rules(Game g) {
    return rules(g, new LedSettings());
  }

  public static byte[] rules(Game g, LedSettings settings) {
    byte[] b = packet(0x47, 0);
    b[2] = (byte) g.attemptLimit;
    b[3] = (byte) (g.useQueue ? 1 : 0);
    b[4] = (byte) g.wrongMode;
    b[5] = (byte) g.points;
    b[6] = (byte) g.wrongPenalty;
    b[7] = (byte) g.maxQuestions;
    b[8] = (byte) (g.maxQuestions >> 8);
    b[9] = (byte) g.targetScore;
    b[10] = (byte) (g.targetScore >> 8);
    for (int i = 0; i < 4; i++) if (g.active[i])
      b[11] |= (byte) (1 << i);
    b[12] = (byte) settings.indicatorEffect;
    b[13] = (byte) settings.indicatorBrightness;
    b[14] = (byte) settings.indicatorSpeed;
    b[15] = (byte) ((g.falseStartBlock ? 1 : 0) | (g.falseStartPoint ? 2 : 0));
    b[16] = (byte) g.falseStartPenalty;
    checksum(b);
    return b;
  }

  public static byte[] output(Game g, LedSettings s) {
    byte[] b = state(g, s, 0, 0);
    b[2] = b[3] = b[5] = b[6] = b[7] = b[8] = b[14] = 0;
    b[15] = 15;
    b[16] = 1;
    checksum(b);
    return b;
  }

  public static byte[] command(int kind, int team) {
    byte[] b = packet(0x55, 0);
    b[2] = (byte) kind;
    b[3] = (byte) team;
    checksum(b);
    return b;
  }

  static byte[] command(int kind, int team, int[] board, boolean scoped) {
    if (scoped && kind != 4 && (board == null || board.length != SCOPED_SNAPSHOT_FIELDS))
      return null;
    byte[] result = command(kind, team);
    if (board != null) {
      result[4] = (byte) board[2];
      result[5] = (byte) board[0];
      result[6] = (byte) board[1];
    }
    if (scoped && kind != 4) {
      int revision = board[SNAPSHOT_FIELDS];
      int question = board[SNAPSHOT_FIELDS + 1];
      for (int i = 0; i < 4; ++i) result[7 + i] = (byte) (revision >>> (8 * i));
      result[11] = (byte) question;
      result[12] = (byte) (question >>> 8);
      result[13] = 1;
    }
    checksum(result);
    return result;
  }

  public static int ack(byte[] b) {
    return b != null && b.length == 4 && b[0] == 0x41 && b[1] == 4 ? (b[2] & 255) | ((b[3] & 255) << 8) : -1;
  }

  public static int nack(byte[] b) {
    return b != null && b.length == 5 && b[0] == 0x45 && b[1] == 4 && (b[4] >= 1 && b[4] <= 3) ? (b[2] & 255) | ((b[3] & 255) << 8) : -1;
  }

  private MiniPacket() {
  }
}
