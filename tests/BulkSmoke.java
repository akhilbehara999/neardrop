import com.ak.neardrop.core.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;

public class BulkSmoke {
    public static void main(String[] args)throws Exception{
        int count=Integer.getInteger("near.files",100);
        if(count<1||count>10000)throw new IllegalArgumentException();
        Path root=Files.createTempDirectory("nd-bulk"),out=root.resolve("out");
        AtomicInteger approvals=new AtomicInteger();
        CoreSmoke.Log receiver=new CoreSmoke.Log(){
            public void status(String message){}
            public boolean acceptBatch(List<TransferEngine.Offer> items){approvals.incrementAndGet();return true;}
            public void progress(String n,long d,long t){}
            public void completed(String n,File f){}
        };
        long start=System.nanoTime();
        try(TransferEngine.Receiver r=TransferEngine.listen(InetAddress.getLoopbackAddress(),out.toFile(),receiver)){
            for(int i=0;i<count;i+=100){
                List<TransferEngine.SendFile> batch=new ArrayList<>();
                for(int j=i;j<Math.min(i+100,count);j++){
                    Path file=Files.writeString(root.resolve("item"+j),"Small file "+j);
                    batch.add(new TransferEngine.SendFile(file.toFile(),"bulk/"+file.getFileName()));
                }
                TransferEngine.sendAdaptiveBatch(r.pairing(),batch,receiver,new AtomicBoolean(),3);
                for(var item:batch)CoreSmoke.same(item.file,out.resolve(item.name).toFile());
                System.out.println("Verified "+(i+batch.size()));
            }
        }
        if(approvals.get()!=(count+99)/100)throw new AssertionError();
        System.out.println("PASS "+count+" files in "+approvals+" batches, "+(System.nanoTime()-start)/1e9+" seconds");
    }
}
