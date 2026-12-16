package com.quizbuzzer.kolyademo;
import android.content.Context;
/** JVM-test stand-in: no APK/firmware update is ever running (the real class needs MainActivity). */
final class UpdateCoordinator {
 enum Kind { APK, LAMP_STAGE, BUTTON_STAGE, ACTIVATE, SIGNED_UPLOAD, LEGACY_UPLOAD, FACTORY_RESET }
 static final class Ticket { Kind kind; String address; int target; }
 static boolean owns(Ticket t){return false;}
 static boolean release(Ticket t){return false;}
 static boolean busy(Context c){return false;}
 static boolean firmwareBusy(Context c){return false;}
 static boolean apkBusy(Context c){return false;}
}
