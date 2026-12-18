package com.quizbuzzer.kolyademo;

import android.content.FakeSharedPreferences;

public final class UpdateReminderTest {
 private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 public static void main(String[] args){
  FakeSharedPreferences p=new FakeSharedPreferences();
  long now=1_800_000_000_000L,day=86_400_000L;
  p.edit().putLong(UpdateReminder.LEGACY,now+day).apply();
  UpdateReminder app=new UpdateReminder(611,0);
  check(app.due(p,now),"legacy global timer cannot hide a new release");
  app.postpone(p,now);
  check(!new UpdateReminder(611,0).due(p,now+day-1),"same APK after reopening");
  check(app.due(p,now+day),"exact deadline");
  check(new UpdateReminder(612,0).due(p,now+1),"new APK immediately");
  check(new UpdateReminder(0,611).due(p,now+1),"channels have separate identities");
  UpdateReminder both=new UpdateReminder(611,2160067);
  check(both.due(p,now+2),"new firmware with same pending APK");
  both.postpone(p,now+5);
  check(!both.due(p,now+6),"both visible releases postponed");
  check(!new UpdateReminder(0,2160067).due(p,now+6),"same firmware on reconnect");
  check(new UpdateReminder(611,2160068).due(p,now+6),"next signed firmware");
  check(new UpdateReminder(612,2160067).due(p,now+6),"next APK with same firmware");
  check(!new UpdateReminder(0,0).due(p,now+6),"empty catalogue");
  check(!p.contains(UpdateReminder.LEGACY),"no legacy suppression");
  new UpdateReminder(612,0).postpone(p,now+day+10);
  check(p.getAll().size()==1,"expired entries pruned");
  System.out.println("PASS update notice version, channel, expiry and legacy migration");
 }
}
