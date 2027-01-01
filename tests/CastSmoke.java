package com.ak.neardrop.core;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.imageio.ImageIO;

/** Loopback only. Real TLS, actual JPEG frames, explicit consent and denial. */
public final class CastSmoke {
    static final InetAddress LOOP;
    static{try{LOOP=InetAddress.getByName("127.0.0.1");}catch(Exception e){throw new ExceptionInInitializerError(e);}}
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static void rejects(Throwing r,String message)throws Exception{try{r.run();throw new AssertionError(message);}catch(IOException|IllegalArgumentException expected){}}
    interface Throwing{void run()throws Exception;}
    static byte[] jpeg(int w,int h)throws Exception{
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();g.setColor(Color.ORANGE);g.fillRect(0,0,w,h);g.setColor(Color.BLACK);g.drawString("Test frame",10,20);g.dispose();
        ByteArrayOutputStream out=new ByteArrayOutputStream();ImageIO.write(image,"jpeg",out);return out.toByteArray();
    }
    static final class Viewer implements CastSession.Viewer {
        final AtomicInteger approvals=new AtomicInteger(),frames=new AtomicInteger();final boolean accept;
        final AtomicReference<byte[]> received=new AtomicReference<>();
        final CountDownLatch requested=new CountDownLatch(1);
        final CountDownLatch unblock;
        volatile String code;
        Viewer(boolean accept){this(accept,null);}
        Viewer(boolean accept,CountDownLatch unblock){this.accept=accept;this.unblock=unblock;}
        public boolean approve(String c)throws InterruptedException{code=c;approvals.incrementAndGet();requested.countDown();if(unblock!=null)unblock.await();return accept;}
        public void frame(byte[] bytes)throws IOException{received.set(bytes);frames.incrementAndGet();}
        public void status(String msg){}
    }
    public static void main(String[] args)throws Exception{
        byte[] img=jpeg(640,360);
        check(Arrays.equals(CastSession.jpegDimensions(img),new int[]{640,360}),"dimensions");
        rejects(()->CastSession.jpegDimensions(jpeg(1300,1)),"large dimensions accepted");
        rejects(()->CastSession.jpegDimensions(new byte[CastSession.MAX_FRAME+1]),"oversized frame accepted");
        rejects(()->CastSession.jpegDimensions(new byte[]{1,2,3}),"invalid bytes accepted");
        Viewer v=new Viewer(true);
        try(CastSession.Receiver r=CastSession.listen(LOOP,v)){
            Pairing p=r.pairing();
            String raw=CastSession.code(p);
            check(CastSession.parse(raw).encode().equals(p.encode()),"roundtrip QR/manual");
            rejects(()->CastSession.parse(p.encode()),"transfer code accepted");
            rejects(()->CastSession.parse(raw.replace("127.0.0.1","8.8.8.8")),"public IP accepted");
            String zero=String.join("",Collections.nCopies(64,"0"));
            try(CastSession.Sender badPin=new CastSession.Sender(new Pairing(p.host,p.port,p.token,zero),"12345678")){
                try{badPin.connect();throw new AssertionError("wrong pin");}catch(javax.net.ssl.SSLException expected){}
            }
            try(CastSession.Sender badToken=new CastSession.Sender(new Pairing(p.host,p.port,zero,p.fingerprint),"12345678")){
                rejects(badToken::connect,"wrong token accepted");
            }
            check(v.approvals.get()==0,"approval exposed before authentication");
            try(CastSession.Sender sender=new CastSession.Sender(CastSession.parse(raw),"12345678")){
                rejects(()->sender.sendFrame(img),"pre-approval frame accepted");
            }
            try(CastSession.Sender sender=new CastSession.Sender(CastSession.resolve(r.pin(),"001234"),"001234")){
                sender.connect();check(v.approvals.get()==1&&"001234".equals(v.code),"matched request code");
                sender.sendFrame(img);sender.sendFrame(null);sender.sendFrame(img);
                check(v.frames.get()==2&&Arrays.equals(img,v.received.get()),"exact JPEG, heartbeat");
            }
            check(r.awaitClosed(5000),"receiver closed");
            try(CastSession.Sender again=new CastSession.Sender(p,"12345678")){rejects(again::connect,"one-use token reused");}
        }
        Viewer denied=new Viewer(false);
        try(CastSession.Receiver r=CastSession.listen(LOOP,denied);CastSession.Sender s=new CastSession.Sender(r.pairing(),"12345678")){
            rejects(s::connect,"denial ignored");check(denied.approvals.get()==1&&denied.frames.get()==0,"no data when denied");
        }
        Viewer late=new Viewer(true,new CountDownLatch(1));
        try(CastSession.Receiver r=CastSession.listen(LOOP,late);CastSession.Sender s=new CastSession.Sender(r.pairing(),"12345678")){
            ExecutorService ex=Executors.newSingleThreadExecutor();
            try{
                Future<Boolean> f=ex.submit(()->{try{s.connect();return true;}catch(Exception e){return false;}});
                check(late.requested.await(8,TimeUnit.SECONDS),"pending approval reached");
                r.close();late.unblock.countDown();
                check(!f.get(8,TimeUnit.SECONDS)&&late.frames.get()==0,"stop prevented late approval");
                check(r.awaitClosed(3000),"stop released viewer");
            }finally{ex.shutdownNow();}
        }
        System.out.println("CastSmoke passed: exact JPEG TLS loopback, bounded JPEG dimensions, private IP restriction, distinct protocol, wrong pin/token, denial, no data before approval, heartbeats, one-use code and stop before approval.");
    }
}
