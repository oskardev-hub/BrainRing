package com.quizbuzzer.kolyademo;
/** Main-thread transaction state. Worker completions are scoped to operation and phase. */
final class ApkUpdateJob {
 enum Phase { IDLE, DOWNLOAD, READY, PERMISSION, VERIFY, VERIFIED, HANDED_OFF, FAILED }
 static final class State {
  final long id;final Phase phase;final AppUpdateCatalog target;final String message;
  State(long id,Phase phase,AppUpdateCatalog target,String message){this.id=id;this.phase=phase;this.target=target;this.message=message;}
  boolean busy(){return phase==Phase.DOWNLOAD||phase==Phase.READY||phase==Phase.PERMISSION||phase==Phase.VERIFY||phase==Phase.VERIFIED;}
  boolean worker(){return phase==Phase.DOWNLOAD||phase==Phase.VERIFY;}
 }
 private State state=new State(0,Phase.IDLE,null,"");
 State state(){return state;}
 boolean begin(AppUpdateCatalog target,boolean cached){
  if(target==null||state.busy())return false;
  state=new State(state.id+1,cached?Phase.READY:Phase.DOWNLOAD,target,cached?"Оновлення завантажено":"Завантажуємо оновлення…");return true;
 }
 boolean current(long id,Phase phase){return state.id==id&&state.phase==phase;}
 boolean progress(long id,String text){if(!current(id,Phase.DOWNLOAD))return false;state=new State(id,state.phase,state.target,text);return true;}
 boolean move(long id,Phase from,Phase to,String text){
  if(!current(id,from))return false;
  boolean allowed=to==Phase.FAILED&&state.busy()||
    from==Phase.DOWNLOAD&&to==Phase.READY||
    from==Phase.READY&&(to==Phase.PERMISSION||to==Phase.VERIFY)||
    from==Phase.PERMISSION&&to==Phase.READY||
    from==Phase.VERIFY&&to==Phase.VERIFIED||
    from==Phase.VERIFIED&&to==Phase.HANDED_OFF;
  if(!allowed)return false;
  state=new State(id,to,state.target,text);return true;
 }
}
