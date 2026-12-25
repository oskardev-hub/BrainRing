package com.quizbuzzer.kolyademo;
/** Receives device settings; the controller remains authoritative during hydration. */
final class ControllerEvents {
 private final MainActivity host;
 ControllerEvents(MainActivity host){this.host=host;}
 void settings(byte[] p){
        if (host.destroyed || p == null || p.length < 2) return;
        int frameKind=p[0]&255;
        if (frameKind != 0x4e && frameKind != 0x4b && p.length != 20) return;
        if(WirelessProtocol.response(p)){host.wirelessScreen.receive(p);return;}
        if (WifiSettings.response(p)) {
          BrowserAccessFrame access=BrowserAccessFrame.parse(p);
          if(access!=null)host.arenaScreen.receive(access);
          else{host.wifiScreen.receive(p);if(p[2]==0)host.arenaScreen.networkStatus(p);}
          return;
        }
        if (ArtNetSettings.response(p)) { host.artNetScreen.receive(p); return; }
        if (frameKind==0x74) {
          if (MiniPacket.configValid(p,0x74)) {
            host.led.indicatorEffect=p[3]&255;host.led.indicatorBrightness=100;host.led.indicatorSpeed=p[4]&255;
            host.getSharedPreferences("demo",0).edit().putString("ledSettings",host.led.encode()).apply();
          }
          return;
        }
        if (p != null && p.length == 20 && p[0] == 0x61) {
          boolean was = host.startupUnlocked;
          SoundSettings audio = SoundSettings.read(p);
          if (audio != null) {
            host.startupUnlocked = audio.unlocked;
          }
          if (host.soundUi != null)
            host.soundUi.settings(p);
          if (was != host.startupUnlocked && host.root != null)
            host.build();
          return;
        }
        if(frameKind==0x43||frameKind==0x46||frameKind==0x47||frameKind==0x53||frameKind==0x73||frameKind==0x48){
          if(!MiniPacket.configValid(p,frameKind))return;
        }else if(frameKind!=0x4e&&frameKind!=0x4b&&frameKind!=0x57)return;
        // The lamp model is always authoritative. An explicitly saved draft
        // for this same lamp survives hydration only in the separate fields.
        if (host.mini != null && host.mini.receivingSettings() && !ControllerRulesDraft.owned(host)) {
          host.draftLoaded = false;
          ControllerRulesDraft.discard(host);
        }
        boolean keepDraft = host.draftDirty() && (host.page == 2 || ControllerRulesDraft.owned(host));
        int kind = p[0] & 255;
        ControllerSettingsReducer.Result result=ControllerSettingsReducer.apply(host.game,host.led,host.lamp,p);
        if(!result.accepted)return;
        if(kind==0x57)return;
        if(kind==0x4b){
          host.getSharedPreferences("demo",0).edit().putString("ledSettings",host.led.encode()).putString("lampSettings",host.lamp.encode()).apply();
          return;
        }
        if(kind==0x4e){
          host.save(false);
          if(host.root!=null)host.refreshTeamIdentity(result.team);
          return;
        }
        if(kind==0x48){
          if(result.changed){
            host.lamp=result.lamp;
            host.lampScreen.receive();
            host.getSharedPreferences("demo",0).edit().putString("lampSettings",host.lamp.encode()).apply();
            if(host.page==0&&host.controllerLampMode&&!host.lampDragging&&host.root!=null)host.build();
          }
          return;
        }
        if(kind==0x53||kind==0x73){
          if(host.page==1&&host.root!=null)host.render();
          if(result.changed)host.save(false);
          host.gameHub.scoresReceived(kind==0x53);
          return;
        }
        if((kind==0x43||kind==0x47)&&host.page==1&&host.root!=null)host.render();
        host.getSharedPreferences("demo", 0).edit().putString("ledSettings", host.led.encode()).apply();
        if (kind == 0x46)
          host.ruleFieldsSeen |= 1;
        if (kind == 0x47)
          host.ruleFieldsSeen |= 2;
        if (host.ruleFieldsSeen == 3) {
          ControllerRulesDraft.rememberClassic(host);
          if (!host.mini.pendingChanges() && ControllerRulesDraft.observed(host)) {
            final int generation=host.mini.connectionGeneration;
            host.handler.post(()->{
              if(host.foreground&&!host.destroyed&&host.ownsSession()&&host.mini.connected()
                  &&generation==host.mini.connectionGeneration&&!ControllerRulesDraft.pending(host))
                host.messages.done("Лампа підтвердила правила");
            });
            if (host.page == 2 && !host.draftDirty())
              host.draftLoaded = false;
          }
          host.ruleFieldsSeen = 0;
        }
        if (!keepDraft) {
          host.loadDraft();
          if (host.page == 2)
            host.build();
        }
        host.save(false);
      
 }
}
