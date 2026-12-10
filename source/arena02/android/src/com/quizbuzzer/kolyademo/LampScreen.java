package com.quizbuzzer.kolyademo;
final class LampScreen {
 final MainActivity host;EffectEditor editor;
 LampScreen(MainActivity h){host=h;}
 void show(){if(!host.mini.connected()){host.toast("Підключіть контролер для налаштування світильника");return;}close();editor=new EffectEditor(host,true);editor.show();}
 void close(){if(editor!=null&&editor.dialog!=null)editor.dialog.dismiss();editor=null;}
 void receive(){}
}
