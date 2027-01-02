import com.ak.neardrop.core.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;

public class SingleBatchSmoke {
    static void expectRefused(Pairing receiver,String qr)throws Exception{
        try {
            Discovery.join(receiver,"Phone",null,qr,"123456",null);
            throw new AssertionError("Invalid or reused invitation worked");
        }catch(IOException|SecurityException expected){}
    }
    public static void main(String[] args)throws Exception{
        InetAddress ip=InetAddress.getLocalHost();
        Path root=Files.createTempDirectory("nd-two-batches");
        File source=Files.writeString(root.resolve("hello.txt"),"First and repeated file").toFile();
        AtomicInteger completed=new AtomicInteger(),dialogs=new AtomicInteger();
        String previous=null;
        for(int i=0;i<2;i++){
            AtomicReference<Pairing> connected=new AtomicReference<>();
            CoreSmoke.Log listener=new CoreSmoke.Log(){
                public boolean singleBatch(){return true;}
                public void batchFinished(TransferEngine.Receiver r){completed.incrementAndGet();}
            };
            try(TransferEngine.Receiver r=TransferEngine.listen(ip,root.resolve("out").toFile(),listener);
                Discovery.Advertiser ad=Discovery.invite(ip,"PC",(n,h,c)->{dialogs.incrementAndGet();return false;},connected::set)){
                String qr=InviteSmoke.scan(ad.directInvitation(false));
                if(qr.equals(previous))throw new AssertionError("Same QR");
                if(previous!=null)expectRefused(r.pairing(),previous);
                previous=qr;
                expectRefused(r.pairing(),qr.substring(0,qr.length()-1)+(qr.endsWith("0")?"1":"0"));
                Discovery.join(r.pairing(),"Phone",null,qr,"123456",null);
                LiveSmoke.waitFor(()->connected.get()!=null);
                expectRefused(r.pairing(),qr);
                if(dialogs.get()!=0||listener.accepts!=0)throw new AssertionError("QR prompted or submitted files");
                File second=Files.writeString(root.resolve("batch"+i+".txt"),"Batch "+i).toFile();
                List<TransferEngine.SendFile> files=List.of(new TransferEngine.SendFile(source,null),new TransferEngine.SendFile(second,null));
                TransferEngine.sendAdaptiveBatch(connected.get(),files,new CoreSmoke.Log(),new AtomicBoolean(),3);
                if(!r.awaitClosed(4000)||completed.get()!=i+1)throw new AssertionError("File connection persisted");
                CoreSmoke.same(source,root.resolve("out/hello.txt").toFile());
                CoreSmoke.same(second,root.resolve("out/"+second.getName()).toFile());
                try{
                    TransferEngine.sendAdaptiveBatch(connected.get(),files,new CoreSmoke.Log(),new AtomicBoolean(),1);
                    throw new AssertionError("Old file pairing accepted");
                }catch(IOException expected){}
            }
        }
        System.out.println("PASS two one-shot batches, repeated file, independent QR, replay rejected, no pairing popup");
    }
}
