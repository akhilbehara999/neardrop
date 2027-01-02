import com.ak.neardrop.core.*;
import java.net.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** PC initiates sync. The phone loses focus, copies text and comes back. */
public class ClipboardReturnSmoke {
    public static void main(String[] args)throws Exception{
        InetAddress ip=InetAddress.getLocalHost();
        LiveSmoke.Memory pc=new LiveSmoke.Memory("initial pc"), phone=new LiveSmoke.Memory("initial phone");
        AtomicBoolean busy=new AtomicBoolean();
        ClipLink.Adapter desktop=new ClipLink.Adapter(){
            public ClipLink.Item read(){return pc.read();}
            public void write(ClipLink.Item item){
                if(busy.getAndSet(false))throw new IllegalStateException("Clipboard busy");
                pc.write(item);
            }
        };
        AtomicReference<Pairing> target=new AtomicReference<>();
        CoreSmoke.Log incoming=new CoreSmoke.Log(){
            public boolean accept(String name,long size){return false;}
            public ClipLink link(String host){return new ClipLink(phone,null,true);}
        };
        try(TransferEngine.Receiver r=TransferEngine.listen(ip,Files.createTempDirectory("nd-sync").toFile(),incoming);
            Discovery.Advertiser ad=Discovery.invite(ip,"PC",(n,h,c)->false,target::set)){
            ad.visible(false);
            String qr=InviteSmoke.scan(ad.directInvitation(true));
            if(!qr.startsWith("NDC2|"))throw new AssertionError("Wrong invitation");
            Discovery.join(r.pairing(),"Android",null,qr,"123456",null);
            LiveSmoke.waitFor(()->target.get()!=null);
            ClipLink link=new ClipLink(desktop,null,true);
            CompletableFuture<Void> done=CompletableFuture.runAsync(()->{
                try{TransferEngine.sync(target.get(),link);}
                catch(Exception e){if(!link.stopped.get())throw new CompletionException(e);}
            });
            LiveSmoke.waitFor(()->phone.reads>=2&&pc.reads>=2);
            phone.focused=false;
            Thread.sleep(400);
            phone.current=ClipLink.Item.text("copied in another app",null);
            Thread.sleep(450);
            if(pc.writes!=0)throw new AssertionError("App accessed background clipboard");
            busy.set(true);
            long start=System.nanoTime();
            phone.focused=true;
            LiveSmoke.waitFor(()->pc.writes==1);
            if(!phone.current.text.equals(pc.current.text))throw new AssertionError("Copy dropped on retry");
            long retryMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
            start=System.nanoTime();
            phone.current=ClipLink.Item.text("second phone copy",null);
            LiveSmoke.waitFor(()->pc.writes==2);
            long nextMs=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
            if(!"second phone copy".equals(pc.current.text))throw new AssertionError("Second copy lost");
            pc.current=ClipLink.Item.text("copy back to phone",null);
            LiveSmoke.waitFor(()->phone.writes==1);
            link.stop();done.get(5,TimeUnit.SECONDS);
            System.out.println("PASS QR clipboard link, focus return with busy Windows clipboard "+retryMs+" ms, next copy "+nextMs+" ms on loopback");
        }
    }
}
