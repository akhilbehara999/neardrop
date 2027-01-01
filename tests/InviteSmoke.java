import com.ak.neardrop.core.*;
import java.net.*;
import java.nio.file.*;
import java.util.concurrent.atomic.*;
import java.io.*;

public class InviteSmoke {
    static String scan(String payload)throws Exception{
        com.google.zxing.common.BitMatrix bits=new com.google.zxing.qrcode.QRCodeWriter()
            .encode(payload,com.google.zxing.BarcodeFormat.QR_CODE,220,220);
        int[] pixels=new int[220*220];
        for(int y=0;y<220;y++)for(int x=0;x<220;x++)pixels[220*y+x]=bits.get(x,y)?0xff132125:0xffffffff;
        com.google.zxing.RGBLuminanceSource image=new com.google.zxing.RGBLuminanceSource(220,220,pixels);
        return new com.google.zxing.qrcode.QRCodeReader().decode(new com.google.zxing.BinaryBitmap(
            new com.google.zxing.common.HybridBinarizer(image))).getText();
    }
    public static void main(String[] args)throws Exception {
        InetAddress ip=InetAddress.getLocalHost();
        AtomicReference<Pairing> connected=new AtomicReference<>();
        AtomicReference<String> clip=new AtomicReference<>();
        AtomicBoolean permit=new AtomicBoolean(true);
        CoreSmoke.Log listener=new CoreSmoke.Log(){
            public String clipboard(String host,String text){
                if(!permit.get())return null;
                if(text!=null)clip.set(text);
                return clip.get();
            }
        };
        Path dir=Files.createTempDirectory("nd-invite");
        try(TransferEngine.Receiver receiver=TransferEngine.listen(ip,dir.toFile(),listener);
            Discovery.Advertiser sender=Discovery.invite(ip,"PC",(name,host,code)->code.equals("123456"),connected::set)){
            String qr=scan(sender.invitation());
            if(!qr.equals(sender.invitation()))throw new AssertionError("QR round trip");
            try{
                Discovery.join(receiver.pairing(),"Phone",null,qr,"123457",null);
                throw new AssertionError("Denied sender request accepted");
            }catch(SecurityException expected){}
            if(connected.get()!=null)throw new AssertionError("Denied receiver registered");
            Discovery.join(receiver.pairing(),"Phone",null,qr,"123456",null);
            for(int i=0;i<100&&connected.get()==null;i++)Thread.sleep(10);
            Pairing p=connected.get();
            if(!p.encode().equals(receiver.pairing().encode()))throw new AssertionError();
            String text="Hello 🌏";
            TransferEngine.clipboard(p,text);
            if(!text.equals(TransferEngine.clipboard(p,null)))throw new AssertionError();
            permit.set(false);
            try{TransferEngine.clipboard(p,null);throw new AssertionError();}catch(IOException expected){}
            try{TransferEngine.clipboard(p,"x".repeat(65537));throw new AssertionError();}catch(IOException expected){}
            File source=Files.createTempFile("nd-file",".bin").toFile();
            Files.writeString(source.toPath(),text);
            TransferEngine.send(p,source,"hello.txt",new CoreSmoke.Log(),new AtomicBoolean());
            CoreSmoke.same(source,dir.resolve("hello.txt").toFile());
            connected.set(null);
            Discovery.join(receiver.pairing(),"Phone",null,sender.pin(),"123456",null);
            for(int i=0;i<100&&connected.get()==null;i++)Thread.sleep(10);
            if(connected.get()==null)throw new AssertionError();
            System.out.println("PASS sender QR, PIN discovery, file, clipboard push/pull, denial and size limit");
        }
    }
}
