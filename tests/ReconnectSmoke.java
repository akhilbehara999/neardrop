import com.ak.neardrop.core.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Disconnect a real loopback TLS socket mid-file, retaining the same receiver and grant. */
public final class ReconnectSmoke {
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("nd-reconnect");
        byte[] content=new byte[24*1024*1024+5];new Random(723).nextBytes(content);
        File file=Files.write(root.resolve("source.bin"),content).toFile();
        AtomicReference<TransferEngine.Receiver> ref=new AtomicReference<>();
        AtomicBoolean dropped=new AtomicBoolean(),didResume=new AtomicBoolean();
        AtomicInteger approvals=new AtomicInteger();
        CoreSmoke.Log sink=new CoreSmoke.Log(){
            public boolean acceptBatch(List<TransferEngine.Offer> files){approvals.incrementAndGet();return true;}
            public void progress(String name,long done,long size){
                if(done>0&&done<size&&dropped.compareAndSet(false,true)){
                    try{
                        var field=ref.get().getClass().getDeclaredField("active");field.setAccessible(true);
                        for(Object connection:(Set<?>)field.get(ref.get()))((Socket)connection).close();
                    }catch(Exception e){throw new AssertionError(e);}
                }
            }
        };
        try(TransferEngine.Receiver receiver=TransferEngine.listen(InetAddress.getLoopbackAddress(),root.resolve("out").toFile(),sink)){
            ref.set(receiver);
            CoreSmoke.Log log=new CoreSmoke.Log(){
                public void status(String message){
                    super.status(message);
                    if(message.startsWith("Resuming "))didResume.set(true);
                }
            };
            TransferEngine.sendAdaptiveBatch(receiver.pairing(),List.of(new TransferEngine.SendFile(file,null)),log,new AtomicBoolean(),3);
            if(!dropped.get()||!didResume.get()||approvals.get()!=1)throw new AssertionError("Retry missing, restarted, or requested additional approval");
            CoreSmoke.same(file,root.resolve("out/source.bin").toFile());
            System.out.println("PASS automatic reconnect with verified resume and original grant");
        }
    }
}
