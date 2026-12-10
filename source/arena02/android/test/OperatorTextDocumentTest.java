package com.quizbuzzer.kolyademo;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
public class OperatorTextDocumentTest {
 interface Work{void run()throws Exception;}
 static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);}
 static void rejects(Work work)throws Exception{try{work.run();throw new AssertionError("accepted invalid document");}catch(IOException expected){}}
 public static void main(String[] args)throws Exception{
  String text="{\"title\":\"Весняний кубок 🎯\"}\n";
  check(text.equals(OperatorTextDocument.read(new ByteArrayInputStream(OperatorTextDocument.encode(text)))),"UTF-8 exact roundtrip");
  byte[] limit=new byte[OperatorTextDocument.MAX_BYTES];Arrays.fill(limit,(byte)'x');
  check(OperatorTextDocument.read(new ByteArrayInputStream(limit)).length()==limit.length,"exact byte limit");
  rejects(()->OperatorTextDocument.read(new ByteArrayInputStream(new byte[limit.length+1])));
  rejects(()->OperatorTextDocument.read(new ByteArrayInputStream(new byte[]{(byte)0xc3,0x28})));
  rejects(()->OperatorTextDocument.encode("\ud800"));
  char[] multibyte=new char[OperatorTextDocument.MAX_BYTES/2+1];Arrays.fill(multibyte,'Ї');
  rejects(()->OperatorTextDocument.encode(new String(multibyte)));
  check(OperatorTextDocument.encode(new String(multibyte),OperatorTextDocument.MAX_EXPORT_BYTES).length==multibyte.length*2,"history export can exceed import ceiling");
  char[] fullHistory=new char[OperatorTextDocument.MAX_EXPORT_BYTES/2];Arrays.fill(fullHistory,'Ї');
  check(OperatorTextDocument.encode(new String(fullHistory),OperatorTextDocument.MAX_EXPORT_BYTES).length==OperatorTextDocument.MAX_EXPORT_BYTES,"4 MiB history export boundary");
  rejects(()->OperatorTextDocument.encode(new String(fullHistory)+"Ї",OperatorTextDocument.MAX_EXPORT_BYTES));
  rejects(()->OperatorTextDocument.name("../private.json"));rejects(()->OperatorTextDocument.name("a\nb.json"));
  rejects(()->OperatorTextDocument.mime("text/html"));
  check("text/csv".equals(OperatorTextDocument.mime("text/csv")),"history CSV export");
  check("text/markdown".equals(OperatorTextDocument.mime("text/markdown")),"format documentation export");
  System.out.println("PASS bounded operator documents: UTF-8, byte limits, malformed encoding and permitted exports");
 }
}
