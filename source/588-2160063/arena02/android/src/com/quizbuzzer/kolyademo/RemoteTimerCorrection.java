package com.quizbuzzer.kolyademo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

/** Private capabilities from the lamp, never inferred from a visible timer. */
final class RemoteTimerCorrection {
  private RemoteTimerCorrection() {}

  static final class Lane {
    final String key, title;
    final int maxMs, leftMs;
    Lane(String key,String title,int maxMs,int leftMs) {
      this.key=key;this.title=title;this.maxMs=maxMs;this.leftMs=leftMs;
    }
    boolean same(Lane other) {
      return other!=null && key.equals(other.key) && title.equals(other.title)
          && maxMs==other.maxMs && leftMs==other.leftMs;
    }
  }

  static List<Lane> lanes(JSONObject state) {
    if (state==null || !"arena".equals(state.optString("mode")) || state.optBoolean("readOnly"))
      return Collections.emptyList();
    JSONObject a=state.optJSONObject("arena"), persist=state.optJSONObject("persist");
    if (!RemotePresentation.running(a) || a.optBoolean("readOnly") ||
        !Boolean.TRUE.equals(a.opt("paused")) || !Boolean.TRUE.equals(a.opt("technical")) ||
        whole(a.opt("q"))<0 || persist!=null && persist.optBoolean("recoveryFailed"))
      return Collections.emptyList();
    JSONObject caps=a.optJSONObject("timerCorrection");
    if (caps==null) return Collections.emptyList();
    List<Lane> out=new ArrayList<>(2);
    String main;
    switch(a.optString("phase")) {
      case "open": main="Прийом відповідей";break;
      case "answer": main="Час на відповідь";break;
      case "writing": main="Час на запис";break;
      case "bidding": main="Час на ставки";break;
      default: main="";
    }
    Lane primary=main.isEmpty()?null:readLane(caps,"main",main,a.optJSONObject("timer"));
    Lane consult=readLane(caps,"consult","Консультація",a.optJSONObject("consult"));
    if (primary!=null) out.add(primary);
    if (consult!=null) out.add(consult);
    return out;
  }

  // A consultation corrected to zero still owns the frozen clock until an
  // explicit resume expires it. Do not replace its 0 with the underlying timer.
  static boolean frozenConsultation(JSONObject a,JSONObject clock) {
    return Boolean.TRUE.equals(a.opt("paused")) && Boolean.TRUE.equals(a.opt("technical")) &&
        readLane(a.optJSONObject("timerCorrection"),"consult","Консультація",clock)!=null;
  }

  private static Lane readLane(JSONObject caps,String key,String title,JSONObject clock) {
    if (caps==null || clock==null || !Boolean.FALSE.equals(clock.opt("running"))) return null;
    int max=whole(caps.opt(key)),left=whole(clock.opt("left"));
    return max>0 && left>=0 && left<=max ? new Lane(key,title,max,left) : null;
  }

  private static int whole(Object value) {
    if (!(value instanceof Number)) return -1;
    double number=((Number)value).doubleValue();
    return number>=0 && number<=Integer.MAX_VALUE && number==(int)number ? (int)number : -1;
  }

  static Lane lane(List<Lane> lanes,String key) {
    for (Lane l:lanes) if (l.key.equals(key)) return l;
    return null;
  }

  static boolean technicalPause(JSONObject state) {
    JSONObject a=state==null?null:state.optJSONObject("arena");
    return a!=null && "arena".equals(state.optString("mode")) && RemotePresentation.running(a) &&
        Boolean.TRUE.equals(a.opt("paused")) && Boolean.TRUE.equals(a.opt("technical"));
  }

  // A normal recovery can have pending storage without anyone changing the
  // timer. Only the lamp's accepted-correction latch (or our own old-firmware
  // receipt in the same console) can make the save status a Resume guard.
  static boolean blocksResume(JSONObject state) { return blocksResume(state,false); }

  static boolean blocksResume(JSONObject state,boolean ownUncommittedReceipt) {
    if (!technicalPause(state)) return false;
    Object latch=state.optJSONObject("arena").opt("timerCorrectionPending");
    return latch instanceof Boolean ? Boolean.TRUE.equals(latch) : ownUncommittedReceipt;
  }

  static boolean waitingForSave(JSONObject state) { return waitingForSave(state,false); }

  static boolean waitingForSave(JSONObject state,boolean ownUncommittedReceipt) {
    JSONObject persist=state==null?null:state.optJSONObject("persist");
    return persist!=null && Boolean.TRUE.equals(persist.opt("pending")) &&
        blocksResume(state,ownUncommittedReceipt);
  }

  /** Compatibility only for a lamp that sends timerCorrection but no latch.
   * Never treat a lost or refused reply as a receipt from the lamp. */
  static final class Receipt {
    private final RemoteScope scope;
    private final long rev;
    private Receipt(RemoteScope scope,long rev) { this.scope=scope;this.rev=rev; }

    static Receipt accepted(RemoteScope decided,JSONObject reply) {
      if (decided==null || reply==null || !Boolean.TRUE.equals(reply.opt("ok")) ||
          !(reply.opt("rev") instanceof Number)) return null;
      long rev=reply.optLong("rev",-1);
      if (rev<=0 || rev>0xffffffffL || reply.optDouble("rev")!=rev ||
          (int)(rev-decided.rev)<=0) return null;
      return new Receipt(decided,rev);
    }

    boolean belongsTo(RemoteScope now) {
      return scope.sameGame(now) && now.question==scope.question && now.player==scope.player;
    }

    boolean committed(RemoteScope now,JSONObject state) {
      return (int)(now.rev-rev)>=0 && RemotePresentation.saved(state);
    }
  }

  static boolean permits(JSONObject state,JSONObject args) {
    if (args==null || !(args.opt("clock") instanceof String)) return false;
    Lane lane=lane(lanes(state),args.optString("clock"));
    int remaining=whole(args.opt("remainingMs")),q=whole(args.opt("q"));
    return lane!=null && remaining>=0 && remaining<=lane.maxMs && q>=0 &&
        q==whole(state.optJSONObject("arena").opt("q"));
  }

  /** Numeric field accepts seconds (including a Ukrainian decimal comma) but
   * submits exact integer milliseconds; do not round a value past its cap. */
  static int millis(String input,int max) {
    String value=input.trim().replace(',','.');
    if (!value.matches("[0-9]{1,7}(\\.[0-9]{1,3})?")) return -1;
    try {
      int millis=new BigDecimal(value).movePointRight(3).intValueExact();
      return millis<=max ? millis : -1;
    } catch (ArithmeticException invalid) { return -1; }
  }

  static String seconds(int millis) {
    return BigDecimal.valueOf(millis,3).stripTrailingZeros().toPlainString().replace('.',',');
  }
}
