package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.bluetooth.BluetoothDevice;
import java.util.List;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class ControllerDomainTest {
 static class Observer implements MiniBle.Listener {public void status(String s){}public void snapshot(int[] v){}public void settings(byte[]v){}public void devices(List<BluetoothDevice>d){}public void hardware(int t,boolean d,int k,int a){}}
 @Test public void reducerValidatesFramesAndAppliesRulesScoresNamesAndLamp(){
  Game model=new Game(),source=new Game();LedSettings led=new LedSettings();LightSettings lamp=new LightSettings();
  source.points=7;source.seconds=45;source.falseStartPoint=true;source.falseStartPenalty=3;
  assertTrue(ControllerSettingsReducer.apply(model,led,lamp,MiniPacket.rules(source,led)).accepted);
  assertTrue(ControllerSettingsReducer.apply(model,led,lamp,MiniPacket.effects(source,led)).accepted);
  assertEquals(7,model.points);assertEquals(45,model.seconds);assertTrue(model.falseStartPoint);assertEquals(3,model.falseStartPenalty);
  byte[] bad=MiniPacket.rules(source,led);bad[5]=(byte)255;MiniPacket.checksum(bad);assertFalse(ControllerSettingsReducer.apply(model,led,lamp,bad).accepted);assertEquals(7,model.points);
  assertFalse(ControllerSettingsReducer.apply(model,led,lamp,new byte[]{0x4b,1}).accepted);
  assertTrue(ControllerSettingsReducer.apply(model,led,lamp,new byte[]{0x4e,0,65,66}).accepted);assertEquals("AB",model.names[0]);
  LightSettings updated=lamp.copy();updated.mode=!lamp.mode;ControllerSettingsReducer.Result lr=ControllerSettingsReducer.apply(model,led,lamp,updated.packet());assertTrue(lr.accepted);assertTrue(lr.changed);assertEquals(updated.mode,lr.lamp.mode);
  byte[] score=MiniPacket.packet(0x53,0);score[1]=4;score[2]=44;score[10]=2;MiniPacket.checksum(score);
  assertTrue(ControllerSettingsReducer.apply(model,led,lamp,score).changed);assertEquals(44,model.scores[0]);assertEquals(2,model.round);assertFalse(ControllerSettingsReducer.apply(model,led,lamp,score).changed);
 }
 @Test public void commandUsesCurrentSnapshotAndRejectsRetiredOwner(){
  Context app=RuntimeEnvironment.getApplication();SessionRepository.Lease a=SessionRepository.acquire(app,new Observer());
  try {
   a.transport.ready=true;
   int[] board=new int[17];board[15]=1;a.transport.listener.snapshot(board);
   assertEquals(SessionRepository.CommandResult.NOT_GAME,a.repository.gameCommand(a,2,0,true));
   board[15]=0;assertTrue(a.repository.snapshot(a).lampMode());
   a.transport.listener.snapshot(board);assertFalse(a.repository.snapshot(a).lampMode());
   assertEquals(SessionRepository.CommandResult.INVALID,a.repository.gameCommand(a,2,32,true));
   assertEquals(SessionRepository.CommandResult.ACCEPTED,a.repository.gameCommand(a,2,0,true));assertEquals(1,a.transport.commands.size());
   SessionRepository.Lease b=SessionRepository.acquire(app,new Observer());
   assertEquals(SessionRepository.CommandResult.RETIRED,a.repository.gameCommand(a,2,0,true));assertNull(b.repository.snapshot(b));
   b.repository.release(b,false);
  }finally{a.repository.release(a,false);}
 }
 @Test public void storageQueueSurvivesScreenReplacementAndSeparatesRehearsal()throws Exception{
  Context app=RuntimeEnvironment.getApplication();
  GamePersistence.Lease a=GamePersistence.acquire(app,null);Game game=new Game();game.scores[0]=17;assertTrue(a.save(game,false,10,false));game.scores[0]=93;assertTrue(a.save(game,false,11,false));
  GamePersistence.Lease b=GamePersistence.acquire(app,null);
  try{
   assertFalse(a.owns());assertEquals(93,b.restore(false,20).scores[0]);
   game.scores[0]=5;assertFalse(a.save(game,false,21,true));assertTrue(b.save(game,true,21,true));
   a.release();assertTrue(b.owns());assertEquals(93,b.restore(false,22).scores[0]);assertEquals(5,b.restore(true,22).scores[0]);
  }finally{b.release();}
 }
}
