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
   Path tmp=Files.createTempDirectory("near-large-");File input=tmp.resolve("large.bin").toFile();File dir=tmp.resolve("received").toFile();dir.mkdir();Random r=new Random(73);
   try(OutputStream out=new FileOutputStream(input)){byte[] b=new byte[1048576];for(int i=0;i<80;i++){r.nextBytes(b);out.write(b);}}
   L receiver=new L();long t=System.nanoTime();
   try(TransferEngine.Receiver server=TransferEngine.listen(InetAddress.getLoopbackAddress(),dir,receiver)){
     long start=System.nanoTime();TransferEngine.send(server.pairing(),input,input.getName(),new L(),new AtomicBoolean());
     for(int i=0;i<100&&receiver.done==null;i++)Thread.sleep(20);
     if(receiver.done==null||!Arrays.equals(hash(input),hash(receiver.done)))throw new AssertionError("wrong output");
     double sec=(System.nanoTime()-start)/1e9;System.out.printf(Locale.US,"80 MiB loopback TLS, Blood chunk=%d, SHA match, %.2fs wall incl preparation and verification, %.1f MiB/s effective%n",ChunkPlan.size(input.length()),sec,80.0/sec);
   }
 }
}
