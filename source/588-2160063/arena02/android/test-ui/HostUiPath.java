package com.quizbuzzer.kolyademo;

import android.view.View;
import static org.junit.Assert.*;

/** Navigate the current UI, rather than relying on the retired, inline device tabs. */
final class HostUiPath {
  private HostUiPath() {}
  static final String[] PANELS = {"Кнопки команд і ведучого", "Wi‑Fi лампи",
      "Світло гри", "Індикатори команд", "Звуки", "MagicQ / Art‑Net", "Оновлення"};

  static void openDevices(MainActivity a) {
    a.selectTab(3);
    assertEquals(2, a.page);
    assertEquals(1, a.settingsSection);
    View toggle = ActivitySmokeTest.findText(a.body, "Технічні налаштування");
    if (toggle != null) assertTrue(toggle.performClick());
    assertNotNull(ActivitySmokeTest.findText(a.body, "Сховати технічні налаштування"));
  }

  static void openActions(MainActivity a) {
    assertNotNull(a.gameActions);
    assertEquals("Дії гри", a.gameActions.getContentDescription().toString());
    assertTrue(a.gameActions.performClick());
  }
}
