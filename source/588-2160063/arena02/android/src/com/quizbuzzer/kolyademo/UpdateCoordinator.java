package com.quizbuzzer.kolyademo;
import android.content.Context;

/** One exclusive process-wide admission slot for update transactions.
 * Legacy firmware runners still own their UI lifetime, but cannot independently
 * admit a conflicting job. A release requires the exact operation capability. */
final class UpdateCoordinator {
 enum Kind { APK, LAMP_STAGE, BUTTON_STAGE, ACTIVATE, SIGNED_UPLOAD, LEGACY_UPLOAD, FACTORY_RESET }
 static final class Ticket {
  final long id;final Kind kind;final String address;final int target;
  final Object owner;final MainActivity screen;
  Ticket(long id,Kind kind,String address,int target,Object owner,MainActivity screen){
   this.id=id;this.kind=kind;this.address=address;this.target=target;this.owner=owner;this.screen=screen;
  }
 }
 private static Context context;
 private static long sequence;
 private static Ticket active;
 private static void bind(Context c){
  Context app=c.getApplicationContext();
  if(context!=app){context=app;active=null;}
 }
 static Ticket claim(Context c,Kind kind,Object owner,MainActivity screen,String address,int target){
  bind(c);
  if(active!=null||owner==null||kind==null)return null;
  if(screen!=null&&(screen.destroyed||!screen.ownsSession()))return null;
  active=new Ticket(++sequence,kind,address,target,owner,screen);return active;
 }
 static boolean owns(Ticket t){return t!=null&&active==t;}
 static boolean release(Ticket t){if(!owns(t))return false;active=null;return true;}
 static boolean busy(Context c){bind(c);return active!=null;}
 static boolean firmwareBusy(Context c){bind(c);return active!=null&&active.kind!=Kind.APK;}
 static boolean apkBusy(Context c){bind(c);return active!=null&&active.kind==Kind.APK;}
 static <T> T get(MainActivity h,Class<T> type){
  bind(h);
  return active!=null&&active.screen==h&&type.isInstance(active.owner)?type.cast(active.owner):null;
 }
 static <T> T processOwner(Context c,Class<T> type){
  bind(c);return active!=null&&type.isInstance(active.owner)?type.cast(active.owner):null;
 }
 private UpdateCoordinator(){}
}
