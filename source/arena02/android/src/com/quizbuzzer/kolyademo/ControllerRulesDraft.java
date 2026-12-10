package com.quizbuzzer.kolyademo;

import android.content.SharedPreferences;

/** An explicitly submitted phone draft; never an authoritative lamp snapshot. */
final class ControllerRulesDraft {
  static final String VALUE="userRules", PENDING="userRulesPending", ADDRESS="userRulesController";
  private ControllerRulesDraft() {}
  static SharedPreferences preferences(MainActivity host){return host.getSharedPreferences("demo",0);}
  static boolean owned(MainActivity host){
    String address=host.mini==null?null:host.mini.reconnectAddress();
    return !host.localMode&&address!=null&&!address.isEmpty()&&address.equals(preferences(host).getString(ADDRESS,""));
  }
  static boolean pending(MainActivity host){return owned(host)&&preferences(host).getBoolean(PENDING,false);}
  static boolean submit(MainActivity host,Game candidate){
    if(host.destroyed||!host.ownsSession()||host.localMode||!host.mini.connected()
        ||host.mini.busy||host.mini.writePending||host.mini.pendingChanges()||host.mini.receivingSettings()
        ||host.mini.ota!=null||UpdateCoordinator.busy(host)){
      host.toast("Дочекайтеся завершення синхронізації або оновлення");return false;
    }
    if(!save(host,candidate)){
      host.toast("Не вдалося зберегти чернетку правил. На контролер нічого не надіслано");return false;
    }
    host.ruleFieldsSeen=0;
    SessionRepository.Lease lease=host.updateSessionLease();
    if(!lease.repository.sendRules(lease,candidate,host.led)){
      host.toast("Контролер зараз не готовий. Чернетку залишено для повторної спроби");return false;
    }
    host.draftStatus();return true;
  }
  static boolean save(MainActivity host,Game candidate){
    return save(preferences(host),host.mini.reconnectAddress(),candidate);
  }
  static boolean save(SharedPreferences preferences,String address,Game candidate){
    if(address==null||address.isEmpty())return false;
    try{
      String value=GameStateJournal.rules(candidate);
      SharedPreferences.Editor rollback=preferences.edit();
      for(String key:new String[]{VALUE,ADDRESS}){
        if(preferences.contains(key))rollback.putString(key,preferences.getString(key,""));else rollback.remove(key);
      }
      if(preferences.contains(PENDING))rollback.putBoolean(PENDING,preferences.getBoolean(PENDING,false));else rollback.remove(PENDING);
      boolean saved=false;
      try{saved=preferences.edit().putString(VALUE,value).putString(ADDRESS,address).putBoolean(PENDING,true).commit();}
      finally{if(!saved)try{rollback.commit();}catch(RuntimeException ignored){}}
      return saved;
    }catch(RuntimeException failure){return false;}
  }
  static void discard(MainActivity host){preferences(host).edit().remove(VALUE).remove(PENDING).remove(ADDRESS).apply();}
  static boolean observed(MainActivity host){
    if(!pending(host)||!GameStateJournal.matchesRules(host.game,preferences(host).getString(VALUE,"")))return false;
    // Keep only the identity as an edit scope during the rest of hydration.
    // Later local edits on this screen must not be lost after this acknowledgement.
    return preferences(host).edit().putBoolean(PENDING,false).commit();
  }
}
