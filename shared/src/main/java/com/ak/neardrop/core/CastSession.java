package com.ak.neardrop.core;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One explicitly approved, read-only screen cast over pinned TLS.
 * Separate protocol and credentials from file transfer. No remote input, recording,
 * background reconnect or internet relay.
 */
public final class CastSession {
    private CastSession() {}
    public static final int MAX_EDGE=1280, MAX_PIXELS=1280*1280, MAX_FRAME=2*1024*1024, FRAME_INTERVAL_MS=83;
    private static final int PAIR_TTL=5*60*1000, IO_TIMEOUT=20000, APPROVAL_TIMEOUT=90000, MAX_SESSION=2*60*60*1000;
    private static final int MAGIC=0x4e444331, ACK=1, REJECT=0;
    private static final SecureRandom RANDOM=new SecureRandom();
    public interface Viewer {
        /** Invoked after authentication, before any frames. Match the sender's visible code. */
        boolean approve(String requestCode) throws InterruptedException;
        void frame(byte[] jpeg) throws IOException;
        void status(String message);
    }
    public static String code(Pairing p){return "NDCAST1"+p.encode().substring(3);}
    public static Pairing parse(String value){
        if(value==null||value.length()>512||!value.trim().startsWith("NDCAST1|"))throw new IllegalArgumentException("Not a NearDrop Cast code");
        return Pairing.parse("ND1"+value.trim().substring(7));
    }
    public static Pairing resolve(String value,String request)throws Exception{
        if(value.matches("[0-9]{6}"))return Discovery.byPin(null,value,"NearDrop Cast",request,null,true).pairing;
        return parse(value);
    }
    public static String newRequestCode(){return String.format(Locale.ROOT,"%06d",RANDOM.nextInt(1000000));}
    public static List<InetAddress> localAddresses(){
        ArrayList<InetAddress> result=new ArrayList<>();
        try{
            Enumeration<NetworkInterface> it=NetworkInterface.getNetworkInterfaces();
            while(it!=null&&it.hasMoreElements()){
                NetworkInterface ni=it.nextElement();
                if(!ni.isUp()||ni.isLoopback()||!lan(ni))continue;
                for(InterfaceAddress ia:ni.getInterfaceAddresses()){
                    InetAddress a=ia.getAddress();
                    if(Pairing.isLocalAddress(a)&&!result.contains(a))result.add(a);
                }
            }
        }catch(SocketException ignored){}
        return result;
    }
    private static boolean lan(NetworkInterface ni){
        String n=ni.getName().toLowerCase(Locale.ROOT);
        return !n.matches("^(rmnet|ccmni|pdp|v4-|wwan|tun|tap|utun|ppp|wg).*");
    }
    private static int prefix(InetAddress a)throws IOException{
        if(!Pairing.isLocalAddress(a))throw new IOException("Select a local IPv4 address");
        NetworkInterface ni=NetworkInterface.getByInetAddress(a);
        if(ni==null||!ni.isUp()||(!ni.isLoopback()&&!lan(ni)))throw new IOException("Select a Wi-Fi, Ethernet or hotspot interface");
        for(InterfaceAddress ia:ni.getInterfaceAddresses())if(a.equals(ia.getAddress())&&ia.getNetworkPrefixLength()>0&&ia.getNetworkPrefixLength()<=32)return ia.getNetworkPrefixLength();
        throw new IOException("Local network unavailable");
    }
    private static final class Clock {
        final long start=System.nanoTime();
        boolean elapsed(long ms){return System.nanoTime()-start>=TimeUnit.MILLISECONDS.toNanos(ms);}
    }
    public static Receiver listen(InetAddress address, Viewer viewer)throws Exception{return new Receiver(address,Objects.requireNonNull(viewer));}
    public static final class Receiver implements AutoCloseable {
        private final SSLServerSocket server;
        private final Pairing pairing;
        private final Viewer viewer;
        private final Discovery.Advertiser discovery;
        public String pin(){return discovery==null?"":discovery.pin();}
        private final AtomicBoolean stopped=new AtomicBoolean();
        private final Thread worker;
        private volatile SSLSocket peer;
        private final int subnet;
        Receiver(InetAddress address,Viewer viewer)throws Exception{
            this.viewer=viewer;subnet=prefix(address);
            TlsIdentity id=TlsIdentity.fresh();
            byte[] token=new byte[32];RANDOM.nextBytes(token);
            SSLServerSocket s=(SSLServerSocket)id.context.getServerSocketFactory().createServerSocket();
            try{s.bind(new InetSocketAddress(address,0),2);s.setSoTimeout(1000);TlsIdentity.tlsOnly(s);}
            catch(Exception e){s.close();throw e;}
            server=s;pairing=new Pairing(address.getHostAddress(),s.getLocalPort(),TransferEngine.hex(token),id.fingerprint);
            Discovery.Advertiser service=null;
            try { service=Discovery.castViewer(pairing); } catch(Exception unavailable){ /* QR remains available */ }
            discovery=service;
            worker=new Thread(this::loop,"NearDrop Cast viewer");worker.setDaemon(true);worker.start();
        }
        public Pairing pairing(){return pairing;}
        public boolean active(){return !stopped.get();}
        public boolean awaitClosed(long milliseconds)throws InterruptedException{worker.join(Math.max(1,milliseconds));return !worker.isAlive();}
        private void loop(){
            Clock waiting=new Clock();
            try{
                while(active()&&!waiting.elapsed(PAIR_TTL)){
                    boolean authenticated=false;
                    SSLSocket s=null;
                    try{
                        s=(SSLSocket)server.accept();peer=s;
                        if(!active())break;
                        if(!Discovery.sameSubnet(server.getInetAddress(),s.getInetAddress(),subnet))continue;
                        s.setSoTimeout(8000);s.setTcpNoDelay(true);
                        TlsIdentity.tlsOnly(s);s.startHandshake();
                        DataInputStream in=new DataInputStream(new BufferedInputStream(s.getInputStream()));
                        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                        if(in.readInt()!=MAGIC)continue;
                        byte[] token=new byte[32];in.readFully(token);
                        if(!MessageDigest.isEqual(token,TransferEngine.unhex(pairing.token)))continue;
                        int request=in.readInt();
                        if(request<0||request>=100000000)continue;
                        authenticated=true;
                        if(discovery!=null)discovery.close();
                        // One use only, even when denied. Close the listening socket now.
                        server.close();
                        String code=String.format(Locale.ROOT,request<1000000?"%06d":"%08d",request);
                        if(!viewer.approve(code)||!active()){if(active()){out.writeByte(REJECT);out.flush();}break;}
                        out.writeByte(ACK);out.flush();s.setSoTimeout(IO_TIMEOUT);
                        viewer.status("Connected • screen only");
                        Clock duration=new Clock();
                        while(active()&&!duration.elapsed(MAX_SESSION)){
                            long frameStart=System.nanoTime();int n=in.readInt();
                            if(n==-1){out.writeByte(ACK);out.flush();break;}
                            if(n<0||n>MAX_FRAME)throw new IOException("Invalid Cast frame length");
                            if(n>0){byte[] frame=new byte[n];in.readFully(frame);jpegDimensions(frame);viewer.frame(frame);}
                            // Bound the work rate even for a misbehaving approved peer.
                            long delay=FRAME_INTERVAL_MS-TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-frameStart);
                            if(delay>0)Thread.sleep(delay);
                            if(!active())break;out.writeByte(ACK);out.flush();
                        }
                        break;
                    }catch(SocketTimeoutException e){if(authenticated)break;}
                    catch(IOException|RuntimeException e){if(authenticated){if(active())viewer.status("Cast interrupted");break;}}
                    finally{closeQuietly(s);peer=null;}
                }
            }catch(InterruptedException e){Thread.currentThread().interrupt();}
            finally{close();viewer.status("Cast ended • create a new code to reconnect");}
        }
        @Override public void close(){
            if(discovery!=null)discovery.close();
            stopped.set(true);closeQuietly(server);closeQuietly(peer);
            if(Thread.currentThread()!=worker)worker.interrupt();
        }
    }
    public static final class Sender implements AutoCloseable {
        private final Pairing pairing;
        private final int request;
        private final AtomicBoolean stopped=new AtomicBoolean();
        private final ScheduledExecutorService watchdog=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"NearDrop Cast timeout");t.setDaemon(true);return t;});
        private volatile SSLSocket peer;
        private volatile long lastProgress=System.nanoTime();
        private DataInputStream in;private DataOutputStream out;
        private volatile boolean connected;
        private final Clock life=new Clock();
        public Sender(Pairing pairing,String requestCode){
            this.pairing=Objects.requireNonNull(pairing);
            if(requestCode==null||!requestCode.matches("[0-9]{6}|[0-9]{8}"))throw new IllegalArgumentException("Invalid Cast verification code");
            request=Integer.parseInt(requestCode);
            watchdog.scheduleWithFixedDelay(()->{if(System.nanoTime()-lastProgress>TimeUnit.MILLISECONDS.toNanos(connected?IO_TIMEOUT+2000:APPROVAL_TIMEOUT+20000))close();},5,5,TimeUnit.SECONDS);
        }
        public boolean active(){return !stopped.get();}
        /** Call from a worker. No capture may start before connect returns. */
        public void connect()throws Exception{
            if(!active()||connected)throw new IOException("Cast stopped or already connected");
            try{
                InetAddress remote=InetAddress.getByName(pairing.host);
                SSLSocket s=(SSLSocket)TlsIdentity.pinnedClient(pairing.fingerprint).getSocketFactory().createSocket();peer=s;
                if(!active())throw new IOException("Cast stopped");
                // Ensure outbound capture is routed through a selected local subnet, not a private WAN/VPN.
                InetAddress bind=null;
                List<InetAddress> options=remote.isLoopbackAddress()?Collections.singletonList(remote):localAddresses();
                for(InetAddress a:options){try{if(Discovery.sameSubnet(a,remote,prefix(a))){bind=a;break;}}catch(IOException ignored){}}
                if(bind==null)throw new IOException("Connect both devices to the same local network");
                s.bind(new InetSocketAddress(bind,0));s.connect(new InetSocketAddress(remote,pairing.port),10000);
                s.setSoTimeout(10000);s.setTcpNoDelay(true);TlsIdentity.tlsOnly(s);s.startHandshake();
                in=new DataInputStream(new BufferedInputStream(s.getInputStream()));
                out=new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
                out.writeInt(MAGIC);out.write(TransferEngine.unhex(pairing.token));out.writeInt(request);out.flush();
                s.setSoTimeout(APPROVAL_TIMEOUT);
                if(in.readUnsignedByte()!=ACK)throw new IOException("Cast not accepted");
                if(!active())throw new IOException("Cast stopped");
                s.setSoTimeout(IO_TIMEOUT);lastProgress=System.nanoTime();connected=true;
            }catch(Exception e){close();throw e;}
        }
        /** null is a heartbeat. No backlog: one frame waits for the viewer's ACK. */
        public void sendFrame(byte[] jpeg)throws IOException{
            if(!active()||!connected||life.elapsed(MAX_SESSION)){close();throw new IOException("Cast ended");}
            if(jpeg!=null)jpegDimensions(jpeg);
            out.writeInt(jpeg==null?0:jpeg.length);if(jpeg!=null)out.write(jpeg);out.flush();
            if(in.readUnsignedByte()!=ACK)throw new IOException("Viewer ended the cast");lastProgress=System.nanoTime();
        }
        @Override public void close(){stopped.set(true);closeQuietly(peer);watchdog.shutdownNow();}
    }
    private static void closeQuietly(Closeable c){if(c!=null)try{c.close();}catch(IOException ignored){}}
    /** Read JPEG SOF dimensions before invoking a platform decoder; reject oversized images. */
    public static int[] jpegDimensions(byte[] b)throws IOException{
        if(b==null||b.length<12||b.length>MAX_FRAME||(b[0]&255)!=255||(b[1]&255)!=216)throw new IOException("Invalid Cast JPEG");
        int off=2;
        while(off+3<b.length){
            if((b[off++]&255)!=255)throw new IOException("Invalid Cast JPEG marker");
            while(off<b.length&&(b[off]&255)==255)off++;
            if(off>=b.length)break;
            int marker=b[off++]&255;
            if(marker==216||marker==217||marker==218||marker==0||off+2>b.length)break;
            int len=((b[off]&255)<<8)|(b[off+1]&255);
            if(len<2||off+len>b.length)throw new IOException("Invalid Cast JPEG segment");
            if(marker==192||marker==193||marker==194){
                if(len<8)throw new IOException("Invalid Cast JPEG dimensions");
                int h=((b[off+3]&255)<<8)|(b[off+4]&255),w=((b[off+5]&255)<<8)|(b[off+6]&255);
                if(w<1||h<1||w>MAX_EDGE||h>MAX_EDGE||(long)w*h>MAX_PIXELS)throw new IOException("Cast image exceeds maximum resolution");
                return new int[]{w,h};
            }
            // Reject alternate SOF classes rather than let decoder reinterpret data.
            if(marker>=192&&marker<=207&&marker!=196&&marker!=204)throw new IOException("Unsupported Cast JPEG format");
            off+=len;
        }
        throw new IOException("Missing Cast JPEG dimensions");
    }
}
