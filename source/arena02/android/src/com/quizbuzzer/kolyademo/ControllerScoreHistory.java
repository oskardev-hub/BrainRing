package com.quizbuzzer.kolyademo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable controller-owned audit tail; local rehearsal remains separate. */
final class ControllerScoreHistory {
 static final int CAPACITY=16, SIZE=270, LEGACY_SIZE=238;
 static final class Entry {
  final long id,target; final int question,delta,team,reason;
  Entry(long id,long target,int question,int delta,int team,int reason){
   this.id=id;this.target=target;this.question=question;this.delta=delta;this.team=team;this.reason=reason;
  }
  String label(){switch(reason){case 1:return "Правильна відповідь";case 2:return "Штраф за відповідь";case 3:return "Фальстарт";default:return "Корекція рахунку";}}
 }
 final int revision;
 final boolean durable;
 final List<Entry> entries;
 private ControllerScoreHistory(int revision,boolean durable,List<Entry> entries){
  this.revision=revision;this.durable=durable;this.entries=Collections.unmodifiableList(entries);
 }
 private static long get(byte[] b,int p,int n){
  long result=0;for(int i=0;i<n;i++)result|=(long)(b[p+i]&255)<<(8*i);return result;
 }
 static ControllerScoreHistory decode(byte[] b){
  if(b==null||b.length<4||b[0]!='B'||b[1]!='J'||(b[3]!=1&&b[3]!=3))return null;
  final boolean wide=b[2]==2;
  if(wide?b.length!=SIZE:b[2]!=1||b.length!=LEGACY_SIZE)return null;
  final int entrySize=wide?16:14;
  int checksum=0;for(byte v:b)checksum^=v&255;if(checksum!=0)return null;
  long next=get(b,8,4);int count=b[12]&255;if(next==0||count>CAPACITY)return null;
  ArrayList<Entry> list=new ArrayList<>();
  for(int i=0;i<CAPACITY;i++){
   int p=13+entrySize*i;
   if(i>=count){for(int k=0;k<entrySize;k++)if(b[p+k]!=0)return null;continue;}
   long id=get(b,p,4),target=get(b,p+4,4);
   int question=(int)get(b,p+8,2),delta=wide?(int)get(b,p+10,4):(short)get(b,p+10,2),team=b[p+entrySize-2]&255,reason=b[p+entrySize-1]&255;
   if(id==0||delta==0||delta==Integer.MIN_VALUE||!wide&&(delta<-19998||delta>19998)||team>=32||reason<1||reason>4||
      (reason==1&&delta<0)||((reason==2||reason==3)&&delta>0)||(reason==4?target==0:target!=0))return null;
   if(i>0){Entry prev=list.get(i-1);if(id!=(prev.id==0xffffffffL?1:prev.id+1))return null;
    if(reason==4&&(prev.reason==4||target!=prev.id||team!=prev.team||(long)delta!=-(long)prev.delta))return null;}
   list.add(new Entry(id,target,question,delta,team,reason));
  }
  if(count>0){long id=list.get(count-1).id;if(next!=(id==0xffffffffL?1:id+1))return null;}
  return new ControllerScoreHistory((int)get(b,4,4),b[3]==3,list);
 }
 String json(){
  StringBuilder b=new StringBuilder("{\"kind\":\"classic-score-tail\",\"capacity\":16,\"revision\":").append((revision&0xffffffffL)).append(",\"durable\":").append(durable).append(",\"entries\":[");
  for(Entry e:entries){if(b.charAt(b.length()-1)!='[')b.append(',');b.append("{\"id\":").append(e.id).append(",\"target\":").append(e.target).append(",\"question\":").append(e.question).append(",\"delta\":").append(e.delta).append(",\"team\":").append(e.team).append(",\"reason\":").append(e.reason).append('}');}
  return b.append("]}").toString();
 }
 boolean current(int[] board){return board!=null&&board.length==19&&revision==board[17]&&board[15]==0;}
 boolean canUndo(int[] board){
  if(!durable||!current(board)||entries.isEmpty())return false;
  int phase=board[0];return (phase==0||phase==4||phase==7)&&entries.get(entries.size()-1).reason!=4;
 }
}
