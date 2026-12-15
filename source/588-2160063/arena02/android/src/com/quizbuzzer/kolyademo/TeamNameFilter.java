package com.quizbuzzer.kolyademo;

import android.text.InputFilter;
import android.text.Spanned;
import java.nio.charset.StandardCharsets;

/** The UI counts visible Unicode code points; the radio still has a 96-byte name. */
final class TeamNameFilter implements InputFilter {
  private final int limit;
  TeamNameFilter(int limit){this.limit=Math.max(1,Math.min(TeamNames.MAX_CODEPOINTS,limit));}
  private boolean fits(String text){return text.codePointCount(0,text.length())<=limit&&text.getBytes(StandardCharsets.UTF_8).length<=TeamNames.MAX_BYTES;}
  public CharSequence filter(CharSequence source,int start,int end,Spanned dest,int dstart,int dend){
    if(start==end)return null;
    String before=dest.subSequence(0,dstart).toString(),after=dest.subSequence(dend,dest.length()).toString();
    if(fits(before+source.subSequence(start,end)+after))return null;
    int keep=start;
    while(keep<end){int next=keep+Character.charCount(Character.codePointAt(source,keep));
      if(next>end||!fits(before+source.subSequence(start,next)+after))break;keep=next;}
    return source.subSequence(start,keep);
  }
}
