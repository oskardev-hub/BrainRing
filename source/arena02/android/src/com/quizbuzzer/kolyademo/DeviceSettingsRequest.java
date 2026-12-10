package com.quizbuzzer.kolyademo;

import android.os.SystemClock;

/** One presentation edit: the matching durable ACK is followed by a fresh readback.
 * It never resends unrelated game rules, team colours or controller mode. */
final class DeviceSettingsRequest {
  final MiniBle mini;
  final int generation;
  final int failureRevision;
  final byte[][] profiles;
  final byte[] rules, lamp;
  final int[] reads;
  int nextRead, readRevision = -1;
  final long deadline;
  String error = "";

  private DeviceSettingsRequest(MiniBle mini, byte[][] profiles, byte[] rules, byte[] lamp) {
    this.mini = mini; generation = mini.connectionGeneration; failureRevision = mini.commandFailureRevision;
    this.profiles = profiles; this.rules = rules; this.lamp = lamp;
    int count = (profiles == null ? 0 : 1) + (rules == null ? 0 : 1) + (lamp == null ? 0 : 1);
    reads = new int[count]; int n = 0;
    if (profiles != null) reads[n++] = 11;
    if (rules != null) reads[n++] = (rules[0]&255)==0x74 ? 15 : 3;
    if (lamp != null) reads[n] = 5;
    deadline = SystemClock.elapsedRealtime() + 45000;
  }

  static DeviceSettingsRequest begin(MiniBle mini, byte[][] profiles, byte[] rules, byte[] lamp) {
    if (!mini.connected() || mini.hydrating || mini.ota != null || mini.pendingChanges()) return null;
    if (profiles != null && (!mini.profilesAvailable || profiles.length != 22)) return null;
    if (rules != null && (rules.length!=20 || !MiniPacket.configValid(rules, (rules[0]&255)==0x74?0x74:0x47))) return null;
    if (rules != null && (rules[0]&255)==0x74 && !mini.indicatorSettingsSupported()) return null;
    if (lamp != null && !MiniPacket.configValid(lamp, 0x48)) return null;
    byte[][] owned = profiles == null ? null : new byte[22][];
    if (profiles != null) for (int i = 0; i < 22; i++) if (profiles[i] != null) {
      if (profiles[i].length != 20 || (profiles[i][0] & 255) != (i % 2 == 0 ? 0x49 : 0x4a)) return null;
      owned[i] = profiles[i].clone();
    }
    DeviceSettingsRequest request = new DeviceSettingsRequest(mini, owned,
        rules == null ? null : rules.clone(), lamp == null ? null : lamp.clone());
    mini.retryExplicit(rules);mini.retryExplicit(lamp);
    if (owned != null) for (int i = 0; i < 22; i++) if (owned[i] != null) {
      mini.newProfiles[i] = owned[i].clone();
      mini.retryExplicit(owned[i]);
      // Always stage a complete new pair, even when only extra controls changed.
      if (i % 2 == 0) mini.lastProfiles[i] = null;
    }
    if (rules != null) {
      if ((rules[0]&255)==0x74) mini.commands.addLast(rules.clone()); else mini.newRules = rules.clone();
    }
    if (lamp != null) mini.newLamp = lamp.clone();
    mini.flush();
    return request;
  }

  static boolean same(byte[] a, byte[] b) {
    if (a == null || b == null || a.length != 20 || b.length != 20) return false;
    for (int i = 0; i < 17; i++) if (a[i] != b[i]) return false;
    return true;
  }

  private boolean matches(int field) {
    if (field == 3) return same(rules, mini.lastRules);
    if (field == 15) return same(rules, mini.lastIndicator);
    if (field == 5) return same(lamp, mini.lastLamp);
    for (int i = 0; i < 22; i++) if (profiles[i] != null && !same(profiles[i], mini.lastProfiles[i])) return false;
    return true;
  }

  /** 0 = pending, 1 = applied and read back, -1 = unconfirmed. */
  int poll() {
    if (generation != mini.connectionGeneration || !mini.linkEstablished() && !mini.connected())
      return fail("Підключення змінилося. Відкрийте налаштування знову");
    if (failureRevision != mini.commandFailureRevision)
      return fail("Контролер не підтвердив збереження. Введені параметри залишено");
    if (SystemClock.elapsedRealtime() >= deadline)
      return fail("Контролер не підтвердив збереження. Перевірте зв’язок і перечитайте налаштування");
    if (mini.lastRejectedBody != null) {
      byte[] rejected = mini.lastRejectedBody;
      boolean ours = same(rejected, rules) || same(rejected, lamp);
      if (profiles != null) for (byte[] profile : profiles) ours |= same(rejected, profile);
      if (ours) return fail("Контролер відхилив зміну. Завершіть поточну дію та повторіть");
    }
    if (!mini.connected() || mini.pendingChanges()) return 0;
    if (nextRead == reads.length) return 1;
    int field = reads[nextRead];
    if (readRevision < 0) {
      // An ACK for the first half of a WLED profile is only staging; require both.
      if (!matches(field)) return fail("Збереження не підтверджено. Введені параметри залишено");
      int before = mini.configReadRevision[field];
      if (mini.readConfig(field)) readRevision = before;
      return 0;
    }
    if (mini.configReadRevision[field] == readRevision) return 0;
    if (!matches(field)) return fail("Налаштування на контролері змінилися. Перечитайте їх перед повтором");
    nextRead++; readRevision = -1;
    return nextRead == reads.length ? 1 : 0;
  }

  private int fail(String message) { error = message; return -1; }
}
