package com.quizbuzzer.kolyademo;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public final class ColorPadExactValueTest {
 private static View labelled(View view,String label){
  if(label.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
  if(view instanceof ViewGroup){
   ViewGroup group=(ViewGroup)view;
   for(int i=0;i<group.getChildCount();i++){
    View match=labelled(group.getChildAt(i),label);
    if(match!=null)return match;
   }
  }
  return null;
 }
 @Test public void enteredDarkHexAndPresetAreNotBrightened(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   ColorPad pad=new ColorPad(c.get(),0xff121212);
   EditText hex=(EditText)labelled(pad.view,"Код кольору HEX");
   assertNotNull(hex);
   assertEquals("#121212",hex.getText().toString());
   hex.setText("#000000");
   assertEquals("#000000",hex.getText().toString());
   assertEquals(0xff000000,pad.color());
   View preset=labelled(pad.view,"Колір #5E5CE6");
   assertNotNull(preset);assertTrue(preset.performClick());
   assertEquals("#5E5CE6",hex.getText().toString());
   assertEquals(0xff5e5ce6,pad.color());
  }finally{c.pause().stop().destroy();}
 }
}
