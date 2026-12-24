package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import android.view.*;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class RedesignAcceptanceTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void teamsRemainClickableAndHonestWhenOffline(){a.page=1;a.build();assertNull(ActivitySmokeTest.findText(a.root,"Редагувати"));assertNull(ActivitySmokeTest.findText(a.root,"Колір"));TextView name=ActivitySmokeTest.findText(a.root,a.game.names[0]);assertNotNull(name);LinearLayout row=(LinearLayout)name.getParent().getParent();assertEquals(LinearLayout.HORIZONTAL,row.getOrientation());assertTrue(row.isClickable());assertNotNull(row.getBackground());assertEquals("Збережена команда",a.liveTeamStates[0].getText().toString());assertNull("no dead button without a lamp",ActivitySmokeTest.findText(a.root,"+ Додати команду"));assertTrue(ActivitySmokeTest.findText(a.root,"Підключити лампу").isEnabled());}
 @Test public void helpArticleReturnsToIndexThenCloses(){
  HelpScreen help=HelpScreen.show(a,"Що таке BrainRing");
  assertNotNull(help);assertTrue(help.dialog.isShowing());
  assertNotNull(ActivitySmokeTest.findText(help.content,"Що таке BrainRing"));
  help.up();assertEquals("Довідка",help.title.getText().toString());
  help.up();assertFalse(help.dialog.isShowing());
 }
 @Test public void offlineButtonManagerDoesNotPretendTheListIsLoaded(){
  a.mini.ready=false;a.wirelessScreen.show();
  assertNull(a.wirelessScreen.dialog);
  assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast().contains("Підключіть лампу"));
 }
}
