package com.quizbuzzer.kolyademo;
import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
public final class AppUpdateProvider extends ContentProvider {
 static final String AUTH="com.quizbuzzer.kolyademo.arena.bletest.updates";
 static File file(Context c){return new File(c.getCacheDir(),"brainring-update.apk");}
 static final Uri URI=Uri.parse("content://"+AUTH+"/update.apk");
 public boolean onCreate(){return true;}
 private File checked(Uri u){if(!URI.equals(u)||getContext()==null)throw new SecurityException("Invalid update URI");return file(getContext());}
 public String getType(Uri u){checked(u);return "application/vnd.android.package-archive";}
 public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
  if(!"r".equals(mode))throw new SecurityException("Read only");
  return ParcelFileDescriptor.open(checked(u),ParcelFileDescriptor.MODE_READ_ONLY);
 }
 public Cursor query(Uri u,String[] p,String s,String[] a,String o){
  File f=checked(u);String[] cols=p==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:p;
  MatrixCursor c=new MatrixCursor(cols);Object[] values=new Object[cols.length];
  for(int i=0;i<cols.length;i++){if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))values[i]="BrainRing.apk";else if(OpenableColumns.SIZE.equals(cols[i]))values[i]=f.length();}
  c.addRow(values);return c;
 }
 public Uri insert(Uri u,ContentValues v){throw new SecurityException();}
 public int update(Uri u,ContentValues v,String s,String[]a){throw new SecurityException();}
 public int delete(Uri u,String s,String[]a){throw new SecurityException();}
}
