package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import android.view.*;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class RedesignAcceptanceTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=Robolectric.buildActivity(MainActivity.class).setup();a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void teamsRemainClickableAndHonestWhenOffline(){a.page=1;a.build();assertNull(ActivitySmokeTest.findText(a.root,"Редагувати"));assertNull(ActivitySmokeTest.findText(a.root,"Колір"));TextView name=ActivitySmokeTest.findText(a.root,a.game.names[0]);assertNotNull(name);LinearLayout row=(LinearLayout)name.getParent().getParent();assertEquals(LinearLayout.HORIZONTAL,row.getOrientation());assertTrue(row.isClickable());assertNotNull(row.getBackground());assertEquals("Збережена команда",a.liveTeamStates[0].getText().toString());TextView add=ActivitySmokeTest.findText(a.root,"+ Додати команду");assertNotNull(add);assertFalse(add.isEnabled());}
 @Test public void offlineButtonManagerDoesNotPretendTheListIsLoaded(){a.mini.ready=true;a.wirelessScreen.show();a.mini.ready=false;a.wirelessScreen.updateEmpty();WirelessScreen s=a.wirelessScreen;assertEquals("Список кнопок",s.countLabel.getText().toString());assertFalse(s.addButton.isEnabled());assertFalse(s.refreshButton.isEnabled());assertFalse(s.inputsButton.isEnabled());assertTrue(s.empty.getText().toString().contains("Підключіть лампу"));assertFalse(s.dialog.getButton(-3).isEnabled());}
}
