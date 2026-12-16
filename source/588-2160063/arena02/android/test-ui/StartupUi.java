package com.quizbuzzer.kolyademo;
import android.os.Looper;
import java.util.concurrent.TimeUnit;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
final class StartupUi {
 private StartupUi(){}
 static <T extends MainActivity> ActivityController<T> await(ActivityController<T> controller) {
  long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
  while(controller.get().root==null&&System.nanoTime()<until) {
   Shadows.shadowOf(Looper.getMainLooper()).idle();
   if(controller.get().root!=null)break;
   try{Thread.sleep(5);}catch(InterruptedException stopped){
    Thread.currentThread().interrupt();throw new AssertionError("waiting for game restore",stopped);
   }
  }
  if(controller.get().root==null)throw new AssertionError("game startup never became ready");
  return controller;
 }
}
