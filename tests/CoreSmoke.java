import com.ak.neardrop.core.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public final class CoreSmoke {
 static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static class Log implements TransferEngine.Listener {
  int accepts; volatile File received; volatile long resumed=-1; volatile long progress; boolean allow=true;
  public boolean accept(String n,long b){accepts++;return allow;}
  public void progress(String n,long d,long t){if(resumed<0)resumed=d;progress=d;}
  public void completed(String n,File f){received=f;}
  public void status(String s){System.out.println("status: "+s);}
 }
 static void same(File a,File b)throws Exception{require(Arrays.equals(Files.readAllBytes(a.toPath()),Files.readAllBytes(b.toPath())),"bytes mismatch");}
 static void waitFile(Log log)throws Exception{for(int i=0;i<100&&log.received==null;i++)Thread.sleep(20);require(log.received!=null,"not delivered");}
 static class PauseLog extends Log {
   final AtomicBoolean flag;PauseLog(AtomicBoolean f){flag=f;}
   public void progress(String n,long d,long t){super.progress(n,d,t);if(d>=2*1024*1024&&d<t)flag.set(true);}
 }
 public static void main(String[]args)throws Exception{
   Path p=Files.createTempDirectory("neardrop-smoke-");
   File out=Files.createDirectory(p.resolve("received")).toFile();
   File input=p.resolve("random.bin").toFile();byte[] data=new byte[8*1024*1024+123];new Random(42).nextBytes(data);Files.write(input.toPath(),data);
   File empty=p.resolve("empty.txt").toFile();Files.write(empty.toPath(),new byte[0]);
   Log recv=new Log();try(TransferEngine.Receiver server=TransferEngine.listen(InetAddress.getByName("127.0.0.1"),out,recv)){
     Pairing pair=Pairing.parse(server.pairing().encode());require(pair.port==server.pairing().port,"QR round trip");
     // Wrong token and certificate must never reach receiver consent.
     for(Pairing wrong:new Pairing[]{new Pairing(pair.host,pair.port,"0".repeat(64),pair.fingerprint),new Pairing(pair.host,pair.port,pair.token,"0".repeat(64))}){
       try{TransferEngine.send(wrong,input,"random.bin",new Log(),new AtomicBoolean());throw new AssertionError("accepted bad pairing");}catch(IOException|GeneralSecurityException expected){System.out.println("bad pairing rejected");}
     }
     require(recv.accepts==0,"bad credential prompted receive");
     // Denial never leaves a final file.
     recv.allow=false;
     try{TransferEngine.send(pair,input,"denied.bin",new Log(),new AtomicBoolean());throw new AssertionError("accepted denied");}catch(IOException expected){}
     require(!new File(out,"denied.bin").exists(),"denied file written");
     recv.allow=true;int before=recv.accepts;
     // Pause after two chunks, then retry (same digest / name / session).
     AtomicBoolean stop=new AtomicBoolean();PauseLog pauser=new PauseLog(stop);
     try{TransferEngine.send(pair,input,"random.bin",pauser,stop);throw new AssertionError("did not pause");}catch(IOException expected){System.out.println("pause confirmed: "+expected.getMessage());}
     Thread.sleep(150);
     Log retry=new Log();long begin=System.nanoTime();
     TransferEngine.send(pair,input,"random.bin",retry,new AtomicBoolean());waitFile(recv);
     require(retry.resumed>0&&retry.resumed<input.length(),"resume offset invalid "+retry.resumed);
     require(recv.accepts==before+1,"resume asked again unexpectedly");
     same(input,recv.received);
     System.out.println("Resume offset="+retry.resumed+"; sha/byte equality OK; remaining transfer wall ms="+(System.nanoTime()-begin)/1000000);
     // Idempotent exact retry: no duplicate final file and no new approval.
     TransferEngine.send(pair,input,"random.bin",new Log(),new AtomicBoolean());require(recv.accepts==before+1,"duplicate accepted");
     // New content with same name must not overwrite existing.
     File second=p.resolve("second.bin").toFile();Files.write(second.toPath(),new byte[]{8,6,7,5,3});
     recv.received=null;TransferEngine.send(pair,second,"random.bin",new Log(),new AtomicBoolean());waitFile(recv);
     require(!recv.received.getName().equals("random.bin"),"overwritten");same(second,recv.received);same(input,new File(out,"random.bin"));
     recv.received=null;TransferEngine.send(pair,empty,"empty.txt",new Log(),new AtomicBoolean());waitFile(recv);require(recv.received.length()==0,"empty file wrong");
     try{TransferEngine.send(pair,second,"../escape.txt",new Log(),new AtomicBoolean());throw new AssertionError("unsafe name");}catch(IllegalArgumentException expected){}
     try{Pairing.parse("ND1|8.8.8.8|8080|"+"a".repeat(64)+"|"+"b".repeat(64));throw new AssertionError("public endpoint");}catch(IllegalArgumentException expected){}
   }
   System.out.println("ALL CORE TESTS PASSED");
 }
}
