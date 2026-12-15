package com.quizbuzzer.kolyademo;
/** Wire/persistence compatible manual OTA transition policy. Pure, testable. */
final class UpdatePhase {
 static final int IDLE=0,APP=1,APP_WAIT=2,LAMP=3,LAMP_DOWNLOAD=4,LAMP_INSTALL=5,LAMP_WAIT=6,BUTTON=7,BUTTON_DOWNLOAD=8,BUTTON_SEND=9,BUTTON_WAIT=10;
 static boolean allows(int from,int to){
  switch(from){
   case IDLE:return to==APP||to==LAMP||to==BUTTON;
   case APP:return to==APP_WAIT;
   case APP_WAIT:return to==LAMP||to==BUTTON;
   case LAMP:return to==LAMP_WAIT||to==LAMP_DOWNLOAD||to==LAMP_INSTALL;
   case LAMP_DOWNLOAD:return to==LAMP_INSTALL;
   case LAMP_INSTALL:return to==LAMP_WAIT;
   case LAMP_WAIT:return to==BUTTON;
   case BUTTON:return to==BUTTON_DOWNLOAD;
   case BUTTON_DOWNLOAD:return to==BUTTON_SEND;
   case BUTTON_SEND:return to==BUTTON_WAIT;
   default:return false;
  }
 }
 static boolean restorable(int p){return p==APP_WAIT||p==LAMP_WAIT||p==BUTTON_WAIT;}
 static long timeout(int p,long prepare,long resume){return p==BUTTON_WAIT?600000:p==APP_WAIT?180000:p==LAMP_DOWNLOAD||p==LAMP_INSTALL||p==BUTTON_DOWNLOAD?prepare:resume;}
 private UpdatePhase(){}
}
