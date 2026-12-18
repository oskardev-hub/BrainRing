package com.quizbuzzer.kolyademo;
/** Immutable projection of an already validated controller frame. The UI cannot modify transport data. */
final class ControllerSnapshot {
 private final int[] values;
 private ControllerSnapshot(int[] values){this.values=values.clone();}
 static ControllerSnapshot decode(int[] values){return values==null||values.length<17?null:new ControllerSnapshot(values);}
 boolean idleForUpdate(){int phase=values[0];return lampMode()||phase==Game.READING||phase==Game.DONE||phase==Game.GAME_OVER;}
 boolean lampMode(){return values[15]!=0;}
 int scene(){return values[13];}
 // 0: legacy/unknown scope; -1: scoped but this hardware event has a different token.
 int questionFor(int token){return values.length<19||values[18]<=0?0:(values[2]==token?values[18]:-1);}
 void apply(Game game,long now){ControllerState.apply(game,values,now);}
 void applyLed(LedSettings led){led.pin=values[3];led.count=values[6];led.order=values[7];led.speed=values[8];}
}
