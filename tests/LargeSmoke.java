import com.ak.neardrop.core.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.*;
public final class LargeSmoke {
 static class L implements TransferEngine.Listener{
   volatile File done;public boolean accept(String n,long b){return true;}
   public void progress(String n,long d,long t){}public void completed(String n,File f){done=f;}public void status(String s){}
 }
 static byte[] hash(File f)throws Exception{MessageDigest m=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))>0)m.update(b,0,n);}return m.digest();}
 public static void main(String[] args)throws Exception{
   int mib=Integer.getInteger("near.mib",80);
   if(mib<1||mib>51200)throw new IllegalArgumentException("Choose 1 to 51200 MiB");
   Path tmp=Files.createTempDirectory("near-large-");File input=tmp.resolve("large.bin").toFile();File dir=tmp.resolve("received").toFile();dir.mkdir();Random r=new Random(73);
   boolean sparse=Boolean.getBoolean("near.sparse");
   if(tmp.toFile().getUsableSpace()<((sparse?1L:2L)*mib+128)*1048576)throw new IOException("Insufficient test space");
   System.out.println("Test files: "+tmp);
   if(sparse){
     System.out.println("Sparse input, random data at both ends, full TLS stream and receiver allocation");
     try(RandomAccessFile output=new RandomAccessFile(input,"rw")){
       byte[] bytes=new byte[65536];r.nextBytes(bytes);output.write(bytes);
       output.seek(mib*1048576L-bytes.length);r.nextBytes(bytes);output.write(bytes);
     }
   }else try(OutputStream out=new FileOutputStream(input)){byte[] b=new byte[1048576];for(int i=0;i<mib;i++){r.nextBytes(b);out.write(b);}}
   L receiver=new L();long t=System.nanoTime();
   try(TransferEngine.Receiver server=TransferEngine.listen(InetAddress.getLoopbackAddress(),dir,receiver)){
     long start=System.nanoTime();TransferEngine.send(server.pairing(),input,input.getName(),new L(),new AtomicBoolean());
     for(int i=0;i<100&&receiver.done==null;i++)Thread.sleep(20);
     if(receiver.done==null||!Arrays.equals(hash(input),hash(receiver.done)))throw new AssertionError("wrong output");
     double sec=(System.nanoTime()-start)/1e9;System.out.printf(Locale.US,"%d MiB loopback TLS, Blood chunk=%d, SHA match, %.2fs wall incl preparation and verification, %.1f MiB/s effective%n",mib,ChunkPlan.size(input.length()),sec,mib/sec);
   }
 }
}
