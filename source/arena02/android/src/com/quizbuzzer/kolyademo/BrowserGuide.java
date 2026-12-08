package com.quizbuzzer.kolyademo;

import java.util.Locale;

/** Step-by-step guide shown in Settings → Wi‑Fi: PC console and the hall screen (projector). */
final class BrowserGuide {
 private BrowserGuide(){}
 static final String WINDOWS_ZIP="BibleArenaLocal-Windows",MAC_ZIP="BibleArenaLocal-Mac",LOCAL="http://localhost:8742";

 /** @param ip lamp address on the router network; @param code 4-digit pairing code or -1 for old lamps. */
 static String text(String ip,int code){
  final boolean console=code>=1000&&code<=9999;
  StringBuilder t=new StringBuilder();
  t.append("Адреса лампи: ").append(ip);
  if(console)t.append("\nКод підключення пульта: ").append(String.format(Locale.ROOT,"%04d",code));
  else t.append("\nЦя прошивка лампи показує лише екран залу. Для пульта на комп’ютері оновіть лампу.");
  t.append("\n\n1. Мережа. Ноутбук і лампа мають бути в одній мережі Wi‑Fi (через той самий роутер). Інтернет не потрібен. Точку доступу лампи для цього не вмикайте.");
  t.append("\n\n2. Помічник «Bible Arena Local» на ноутбуці (з комплекту Bible Arena).")
   .append("\n• Windows: розпакуйте архів ").append(WINDOWS_ZIP).append(" і двічі клацніть BibleArenaLocal.exe. Якщо з’явиться «Windows захистила ваш ПК» — «Докладніше» → «Усе одно запустити».")
   .append("\n• Mac: розпакуйте архів ").append(MAC_ZIP).append(" і перенесіть «Bible Arena Local» у «Програми». Перший запуск: клацніть програму правою кнопкою → «Відкрити» → «Відкрити». На macOS 15 і новіших: Системні параметри → Конфіденційність і безпека → «Усе одно відкрити».")
   .append("\nПомічник сам відкриє Chrome з пультом (").append(LOCAL).append("). Якщо він спитає адресу лампи — введіть ").append(ip).append('.');
  if(console)t.append("\n\n3. Код. На пульті введіть код ").append(String.format(Locale.ROOT,"%04d",code)).append('.');
  t.append("\n\n").append(console?"4":"3").append(". Проектор. Підключіть його кабелем і ввімкніть розширення екрана, не дзеркало:")
   .append("\n• Windows: Win+P → «Розширити».")
   .append("\n• Mac: Системні параметри → Монітори → вимкніть «Дзеркалити», проектор має бути окремим екраном.");
  t.append("\n\n").append(console?"5":"4").append(". Табло. На пульті натисніть «Екран для залу». Перший раз Chrome спитає дозвіл «Керувати вікнами на всіх екранах» — натисніть «Дозволити». Табло відкриється окремим вікном на проекторі, пульт лишиться на ноутбуці. Якщо екранів кілька — виберіть потрібний, вибір запам’ятається. Якщо на проекторі видно кнопку «На весь екран» — клацніть її.");
  t.append("\n\nЯкщо вікно не відкрилося або лишилося на ноутбуці: перетягніть вікно «Екран для залу» на проектор і натисніть у ньому «На весь екран» (або клавішу F). Якщо Chrome заблокував вікно — дозвольте спливаючі вікна значком у рядку адреси. Якщо Chrome не питав дозволу: значок налаштувань сайту ліворуч від адреси → «Керування вікнами» → «Дозволити».");
  t.append("\n\nБез помічника: пульт http://").append(ip).append("/arena, табло http://").append(ip).append("/arena/public — тоді табло переносите на проектор вручну.");
  t.append("\n\nНа табло не потрапляють відповіді, прихований рахунок і дані пульта: зал бачить фазу, таймер, команду, що відповідає, і те, що ви самі вирішили показати.");
  return t.toString();
 }
}
