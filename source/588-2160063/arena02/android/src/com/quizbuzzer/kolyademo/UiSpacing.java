package com.quizbuzzer.kolyademo;
import android.content.Context;import android.content.res.Configuration;
/** One horizontal grid shared by pages, cards and the floating navigation. */
final class UiSpacing {
 static boolean compact(Context c){Configuration q=c.getResources().getConfiguration();return q.screenWidthDp<360||q.fontScale>1.15f;}
 static int outer(Context c){return c.getResources().getConfiguration().screenWidthDp>=600?24:compact(c)?12:16;}
 static int navigation(Context c){return c.getResources().getConfiguration().screenWidthDp>=600?24:compact(c)?8:12;}
 static int card(Context c){return compact(c)?12:16;}
 private UiSpacing(){}
}
