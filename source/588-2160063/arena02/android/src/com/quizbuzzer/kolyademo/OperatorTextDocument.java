package com.quizbuzzer.kolyademo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Bounded byte-exact text exchange; the canonical editor validates the scenario schema. */
final class OperatorTextDocument {
 static final int MAX_BYTES=1024*1024,MAX_EXPORT_BYTES=4*1024*1024;
 private OperatorTextDocument(){}
 static byte[] encode(String text)throws IOException{
  return encode(text,MAX_BYTES);
 }
 static byte[] encode(String text,int limit)throws IOException{
  if(limit!=MAX_BYTES&&limit!=MAX_EXPORT_BYTES)throw new IllegalArgumentException("document limit");
  String oversized="Файл завеликий: максимум "+(limit/(1024*1024))+" МБ";
  if(text==null||text.length()>limit)throw new IOException(oversized);
  ByteBuffer encoded=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text));
  if(encoded.remaining()>limit)throw new IOException(oversized);
  byte[] bytes=new byte[encoded.remaining()];encoded.get(bytes);return bytes;
 }
 static String read(InputStream input)throws IOException{
  if(input==null)throw new IOException("Файл недоступний");
  ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];
  for(int n;(n=input.read(buffer))!=-1;){
   if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
   if(n>MAX_BYTES-out.size())throw new IOException("Файл завеликий: максимум 1 МБ");
   out.write(buffer,0,n);
  }
  return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString();
 }
 static String mime(String value)throws IOException{
  if("application/json".equals(value)||"application/x-ndjson".equals(value)||
      "application/jsonl".equals(value)||"text/plain".equals(value)||"text/csv".equals(value)||"text/markdown".equals(value))return value;
  throw new IOException("Підтримуються текстові JSON або JSONL файли");
 }
 static String name(String value)throws IOException{
  if(value==null||value.trim().isEmpty())return "BrainRing-scenario.json";
  if(value.length()>120||value.indexOf('/')>=0||value.indexOf('\\')>=0)throw new IOException("Некоректна назва файлу");
  for(int i=0;i<value.length();i++)if(Character.isISOControl(value.charAt(i)))throw new IOException("Некоректна назва файлу");
  return value;
 }
}
