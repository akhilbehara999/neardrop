import com.ak.neardrop.core.*;
import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;

public class LiveSmoke {
    static final class Memory implements ClipLink.Adapter {
        volatile ClipLink.Item current;
        volatile int reads,writes;
        volatile boolean focused=true;
        public boolean available(){return focused;}
        Memory(String text){current=ClipLink.Item.text(text,null);}
        public ClipLink.Item read(){reads++;return current;}
        public void write(ClipLink.Item item){current=item;writes++;}
    }
    static void waitFor(BooleanSupplier condition)throws Exception{
        for(int i=0;i<200;i++){if(condition.getAsBoolean())return;Thread.sleep(50);}
        throw new AssertionError("Timed out");
    }
    public static void main(String[] args)throws Exception{
        Memory a=new Memory("local before consent"),b=new Memory("remote before consent");
        AtomicBoolean allowed=new AtomicBoolean();
        AtomicInteger prompts=new AtomicInteger();
        Path root=Files.createTempDirectory("neardrop-live-");
        int[] rgb=new int[4096];Arrays.fill(rgb,0xff432198);
        byte[] sample=Previews.encode(rgb);
        if(!Arrays.equals(rgb,Previews.decode(sample)))throw new AssertionError();
        CoreSmoke.Log sink=new CoreSmoke.Log(){
            public ClipLink link(String host){return allowed.get()?new ClipLink(b):null;}
            public boolean acceptBatch(List<TransferEngine.Offer> files){
                prompts.incrementAndGet();
                return files.size()==2&&Arrays.equals(files.get(0).preview,sample)&&
                    "hello".equals(Previews.excerpt(files.get(1).preview));
            }
        };
        try(TransferEngine.Receiver r=TransferEngine.listen(InetAddress.getLoopbackAddress(),root.resolve("incoming").toFile(),sink)){
            try{TransferEngine.sync(r.pairing(),new ClipLink(a));throw new AssertionError();}
            catch(IOException expected){}
            if(a.reads+b.reads!=0)throw new AssertionError("Read before consent");
            allowed.set(true);
            ClipLink session=new ClipLink(a);
            CompletableFuture<Void> done=CompletableFuture.runAsync(()->{
                try{TransferEngine.sync(r.pairing(),session);}
                catch(Exception e){if(!session.stopped.get())throw new RuntimeException(e);}
            });
            waitFor(()->a.reads>=2&&b.reads>=2);
            if(a.writes+b.writes!=0)throw new AssertionError("Old clipboard sent");
            a.current=ClipLink.Item.text("hi","<b>hi</b><img src=x>");
            waitFor(()->b.writes==1);
            if(!"<b>hi</b>".equals(b.current.html))throw new AssertionError("Markup");
            b.current=ClipLink.Item.text("https://example.org",null);
            waitFor(()->a.writes==1);
            ByteArrayOutputStream png=new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(4,4,2),"png",png);
            a.current=ClipLink.Item.image(png.toByteArray());waitFor(()->b.writes==2);
            if(!Arrays.equals(b.current.png,png.toByteArray()))throw new AssertionError("Wrong image");
            if(ClipLink.Item.text("123456",null)!=null||ClipLink.Item.text("password: hi",null)!=null)throw new AssertionError("Sensitive");
            File x=Files.writeString(root.resolve("x.jpg"),"photo").toFile();
            File y=Files.writeString(root.resolve("y.txt"),"hello").toFile();
            TransferEngine.sendAdaptiveBatch(r.pairing(),List.of(new TransferEngine.SendFile(x,null),new TransferEngine.SendFile(y,null)),
                new CoreSmoke.Log(){public byte[] preview(File f,String name){return name.equals("x.jpg")?sample:Previews.text(f,name);}},
                new AtomicBoolean(),3);
            a.focused=false;
            Thread.sleep(1000);
            int reads=a.reads;
            b.current=ClipLink.Item.text("received on return",null);
            Thread.sleep(1900);
            if(a.reads!=reads||a.writes!=1||session.stopped.get())throw new AssertionError("Background access or disconnect");
            a.focused=true;
            waitFor(()->a.writes==2);
            if(!"received on return".equals(a.current.text))throw new AssertionError("Deferred copy lost");
            a.focused=false;
            Thread.sleep(1000);
            a.current=ClipLink.Item.text("new copy while away",null);
            Thread.sleep(1200);
            if(b.writes!=2)throw new AssertionError("Read phone clipboard without focus");
            a.focused=true;
            waitFor(()->b.writes==3);
            if(!"new copy while away".equals(b.current.text))throw new AssertionError("New local copy lost");
            session.stop();done.get(5,TimeUnit.SECONDS);
            if(prompts.get()!=1||a.writes!=2||b.writes!=3)throw new AssertionError("Unexpected writes or prompts");
            CoreSmoke.same(x,root.resolve("incoming/x.jpg").toFile());
            System.out.println("PASS session consent, initial clipboard isolation, bidirectional changes, formatting, PNG, filtering, concurrent file offers and previews");
        }
    }
}
