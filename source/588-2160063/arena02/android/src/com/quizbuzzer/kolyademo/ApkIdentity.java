package com.quizbuzzer.kolyademo;
import java.io.IOException;
final class ApkIdentity {
 static void check(String own,long installed,long expected,String version,String pkg,long code,String actual)throws IOException{
  if(!own.equals(pkg))throw new IOException("APK має інший ідентифікатор застосунку");
  if(code!=expected)throw new IOException("Версія APK не збігається з каталогом: "+code+" / "+expected);
  if(code<=installed)throw new IOException("APK не новіший за встановлену версію: "+code+" / "+installed);
  if(!version.equals(actual))throw new IOException("Назва версії APK не збігається з каталогом");
 }
}
