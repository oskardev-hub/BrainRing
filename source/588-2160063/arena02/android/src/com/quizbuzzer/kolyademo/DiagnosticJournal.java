package com.quizbuzzer.kolyademo;
import java.util.ArrayDeque;
final class DiagnosticJournal {
 static final int BOOT=1,SEND=2,RESULT=3,GAME=4,INPUT=5,RADIO=6,HEALTH=7,STORAGE=8,POWER=9,OTA=10,SYNC=11,QUEUE=12,UI=13,ACK=14,LINK=15;
 private final ArrayDeque<String> events=new ArrayDeque<>(),faults=new ArrayDeque<>();private final int capacity;private final long boot;private long lost;
 DiagnosticJournal(int capacity,long boot){if(capacity<1)throw new IllegalArgumentException();this.capacity=capacity;this.boot=boot;}
 synchronized void add(long ms,long epoch,long seq,int code,int a,int b,int c){if(events.size()==capacity){events.removeFirst();lost++;}String line="BRD1 A "+boot+" "+ms+" "+epoch+" "+seq+" "+code+" "+a+" "+b+" "+c;events.addLast(line);if(critical(code,a,b,c)){if(faults.size()==8)faults.removeFirst();faults.addLast(line);}}
 static boolean critical(int code,int a,int b,int c){return (code==RESULT&&b!=0)||(code==OTA&&b!=0)||(code==LINK&&a!=0&&a!=100)||(code==STORAGE&&a==0)||(code==QUEUE);}
 synchronized String faults(){StringBuilder out=new StringBuilder();for(String line:faults)out.append(line).append('\n');return out.toString();}
 synchronized String export(){StringBuilder out=new StringBuilder("BRD1_LOST A "+lost+"\n");for(String e:events)out.append(e).append('\n');return out.toString();}
}
