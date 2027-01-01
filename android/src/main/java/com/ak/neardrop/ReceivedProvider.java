package com.ak.neardrop;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;
/** Private read-only provider; nested files accessible only through explicit URI grants. */
public final class ReceivedProvider extends ContentProvider {
 static Uri uri(Context context,String relativeName){
  Uri.Builder builder=new Uri.Builder().scheme("content").authority(context.getPackageName()+".received");
  for(String component:relativeName.split("/",-1))builder.appendPath(component);
  return builder.build();
 }
 private File resolve(Uri uri)throws FileNotFoundException{
  List<String> segments=uri.getPathSegments();if(segments.isEmpty()||segments.size()>16)throw new FileNotFoundException();
  if(segments.size()==2&&segments.get(0).equals(".clip")&&segments.get(1).matches("clip-[a-zA-Z0-9-]+[.]png")){
   File image=new File(getContext().getCacheDir(),segments.get(1));
   if(image.isFile()&&!java.nio.file.Files.isSymbolicLink(image.toPath()))return image;throw new FileNotFoundException();
  }
  try{
   File root=new File(getContext().getFilesDir(),"received").getCanonicalFile(),f=root;
   for(String n:segments){
    if(n.isEmpty()||n.length()>180||n.startsWith(".")||n.endsWith(".")||n.endsWith(" ")||n.indexOf('/')>=0||n.indexOf(92)>=0||n.codePoints().anyMatch(c->c<32||c==127||Character.getType(c)==Character.FORMAT))throw new FileNotFoundException();
    f=new File(f,n);if(java.nio.file.Files.isSymbolicLink(f.toPath()))throw new FileNotFoundException();
   }
   if(!f.getCanonicalFile().toPath().startsWith(root.toPath())||!f.isFile())throw new FileNotFoundException();return f;
  }catch(IOException e){throw new FileNotFoundException("Unavailable local file");}
 }
 @Override public boolean onCreate(){return true;}
 @Override public String getType(Uri uri){try{String n=resolve(uri).getName();int dot=n.lastIndexOf('.');String mime=dot<0?null:MimeTypeMap.getSingleton().getMimeTypeFromExtension(n.substring(dot+1).toLowerCase(Locale.ROOT));return mime==null?"application/octet-stream":mime;}catch(Exception e){return "application/octet-stream";}}
 @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{if(!"r".equals(mode))throw new FileNotFoundException("Read only");return ParcelFileDescriptor.open(resolve(uri),ParcelFileDescriptor.MODE_READ_ONLY);}
 @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){String[] cols=projection!=null?projection:new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};MatrixCursor c=new MatrixCursor(cols);try{File f=resolve(uri);Object[] v=new Object[cols.length];for(int i=0;i<cols.length;i++)v[i]=OpenableColumns.DISPLAY_NAME.equals(cols[i])?f.getName():OpenableColumns.SIZE.equals(cols[i])?f.length():null;c.addRow(v);}catch(Exception ignored){}return c;}
 @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
 @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
 @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
