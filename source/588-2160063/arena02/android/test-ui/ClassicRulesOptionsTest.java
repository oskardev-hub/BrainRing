package com.quizbuzzer.kolyademo;

import android.view.View;
import android.widget.CompoundButton;
import android.widget.RadioButton;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ClassicRulesOptionsTest {
  ActivityController<MainActivity> controller; MainActivity a;
  @Before public void setup(){
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.otaNotice.stop();
    a.localMode=true;a.game.externalControl=false;a.game.newGame();a.page=2;a.settingsSection=0;a.draftLoaded=false;a.build();
  }
  @After public void cleanup(){a.mini.ready=false;controller.pause().stop().destroy();}
  @Test public void everyExistingClassicNumericRuleIsReachableAndDraftedBeforeApply() throws Exception {
    for(int i=0;i<8;++i)assertNotNull("rule input "+i,a.ruleInputs[i]);
    a.ruleInputs[3].setText("4");a.ruleInputs[4].setText("12");a.ruleInputs[5].setText("100");
    ((RadioButton)a.root.findViewById(201)).performClick();
    ((RadioButton)a.root.findViewById(212)).performClick();
    CompoundButton automatic=(CompoundButton)ActivitySmokeTest.findText(a.root,"Автоматично до наступного питання");assertNotNull(automatic);automatic.setChecked(false);
    assertEquals(0,a.game.wrongPenalty);assertEquals(0,a.game.maxQuestions);assertTrue(a.draftDirty());
    assertTrue(a.applyRules());assertEquals(4,a.game.wrongPenalty);assertEquals(12,a.game.maxQuestions);assertEquals(100,a.game.targetScore);
    assertEquals(1,a.game.wrongMode);assertEquals(2,a.game.timeoutMode);assertFalse(a.game.autoAdvance);
    Game restored=RehearsalFile.decode(GameCodec.encode(a.game,a.now()),a.now());
    assertEquals(4,restored.wrongPenalty);assertEquals(100,restored.targetScore);assertEquals(2,restored.timeoutMode);
    assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void unsupportedControllerTimeoutAutomationIsVisibleButDisabled(){
    a.localMode=false;a.mini.ready=true;a.game.externalControl=true;a.draftLoaded=false;a.build();
    assertTrue(((RadioButton)a.root.findViewById(210)).isChecked());
    assertFalse(a.root.findViewById(211).isEnabled());assertFalse(a.root.findViewById(212).isEnabled());
    assertNotNull(ActivitySmokeTest.findText(a.root,"Автоматичні дії таймера доступні лише в тренуванні на телефоні. На контролері рішення після завершення часу приймає ведучий."));
  }
  @Test public void activeQuestionRetainsDraftWithoutApplyingRules(){
    a.ruleInputs[3].setText("5");a.game.open(a.now());a.render();
    assertFalse(a.rulesSave.isEnabled());assertFalse(a.applyRules());assertEquals(0,a.game.wrongPenalty);assertEquals(5,a.dWrong);
  }
  @Test public void invalidRuleCannotBeHiddenBehindADifferentTab(){
    a.ruleInputs[5].setText("99999"); // the text field enforces its four-digit bound
    assertEquals("9999",a.ruleInputs[5].getText().toString());
    a.ruleInputs[3].setText("21");a.settingsSection=1;a.build();
    assertFalse(a.applyRules());assertEquals(0,a.settingsSection);assertNotNull(a.ruleInputs[3].getError());assertEquals(0,a.game.wrongPenalty);
  }
}
