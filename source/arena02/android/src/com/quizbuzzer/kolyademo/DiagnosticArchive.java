package com.quizbuzzer.kolyademo;
import java.util.LinkedHashMap;
import java.util.Map;
/** Per-install private bounded capture archive; no credentials or packet payloads. */
final class DiagnosticArchive {
 static final int MAX_CAPTURES=8,MAX_CHARS=7000;
 private final LinkedHashMap<Integer,String> captures=new LinkedHashMap<>();
 void put(int target,String text){if(target< -1||target>=128||text==null||text.length()>MAX_CHARS)return;captures.remove(target);captures.put(target,text);while(captures.size()>MAX_CAPTURES)captures.remove(captures.keySet().iterator().next());}
 String export(){StringBuilder s=new StringBuilder();for(Map.Entry<Integer,String> e:captures.entrySet())s.append(e.getKey()==-1?"=== LAMP ===":"=== BUTTON SLOT "+(e.getKey()+1)+" ===").append('\n').append(e.getValue()).append('\n');return s.toString();}
}
