package com.quizbuzzer.kolyademo;

/** Why the lamp last restarted: metadata "rst":[reason, previous uptime in s, unplanned restarts]. */
final class LampBoot {
  // esp_reset_reason_t values used by the lamp.
  private static final int POWER_ON = 1, SOFTWARE = 3, PANIC = 4, INT_WDT = 5, TASK_WDT = 6, WDT = 7, BROWNOUT = 9;
  final int reason, previousSeconds, unplanned;

  LampBoot(int reason, int previousSeconds, int unplanned) {
    this.reason = reason; this.previousSeconds = previousSeconds; this.unplanned = unplanned;
  }
  /** Null for lamps that do not report it. */
  static LampBoot read(org.json.JSONArray value) {
    if (value == null || value.length() != 3) return null;
    int reason = value.optInt(0, -1), seconds = value.optInt(1, -1), count = value.optInt(2, -1);
    return reason < 0 || seconds < 0 || count < 0 ? null : new LampBoot(reason, seconds, count);
  }
  boolean brownout() { return reason == BROWNOUT; }
  boolean crash() { return reason == PANIC || reason == INT_WDT || reason == TASK_WDT || reason == WDT; }
  String trace() {
    String name = brownout() ? "BROWNOUT" : reason == POWER_ON ? "POWER_ON" : reason == SOFTWARE ? "SOFTWARE"
        : reason == PANIC ? "PANIC" : crash() ? "WATCHDOG" : "OTHER";
    return "LAMP BOOT reset=" + name + "(" + reason + ") previousUptime=" + previousSeconds + "s unplanned=" + unplanned;
  }
  /** Words for the host, or null when the restart needs no attention. */
  String advice() {
    if (brownout()) return "Лампа перезапустилася: не вистачило живлення. Перевірте блок живлення та кабель";
    if (crash()) return "Лампа перезапустилася через внутрішню помилку. Надішліть журнал розробнику";
    return null;
  }
}
