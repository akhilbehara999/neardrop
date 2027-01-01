package com.ak.neardrop;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;
/** Private read-only provider, accessible solely with explicit Android URI grants. */
public final class ReceivedProvider extends ContentProvider {
 static Uri uri(String filename){return new Uri.Builder().scheme("content").authority("com.ak.neardrop.received").appendPath(filename).build();}
 private File resolve(Uri uri)throws FileNotFoundException{
  List<String> segments=uri.getPathSegments();if(segments.size()!=1)throw new FileNotFoundException();
  String n=segments.get(0);if(n.isEmpty()||n.startsWith(".")||n.indexOf('/')>=0||n.indexOf(92)>=0)throw new FileNotFoundException();
  try{File root=new File(getContext().getFilesDir(),"received").getCanonicalFile();File f=new File(root,n);if(!root.equals(f.getCanonicalFile().getParentFile())||!f.isFile()||java.nio.file.Files.isSymbolicLink(f.toPath()))throw new FileNotFoundException();return f;}catch(IOException e){throw new FileNotFoundException("Unavailable local file");}
 }
 @Override public boolean onCreate(){return true;}
 @Override public String getType(Uri uri){try{String n=resolve(uri).getName();int dot=n.lastIndexOf('.');String mime=dot<0?null:MimeTypeMap.getSingleton().getMimeTypeFromExtension(n.substring(dot+1).toLowerCase(Locale.ROOT));return mime==null?"application/octet-stream":mime;}catch(Exception e){return "application/octet-stream";}}
 @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{if(!"r".equals(mode))throw new FileNotFoundException("Read only");return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY);}
 @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){String[] cols=projection!=null?projection:new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};MatrixCursor c=new MatrixCursor(cols);try{File f=resolve(uri);Object[] v=new Object[cols.length];for(int i=0;i<cols.length;i++)v[i]=OpenableColumns.DISPLAY_NAME.equals(cols[i])?f.getName():OpenableColumns.SIZE.equals(cols[i])?f.length():null;c.addRow(v);}catch(Exception ignored){}return c;}
 @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
 @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
 @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
