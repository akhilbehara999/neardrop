package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;

/** LAN-only file transfer. Every accepted file is streamed in Blood-planned,
 * SHA-256-verified chunks over an explicitly fingerprint-pinned TLS session.
 * Resume is supported within the same receiver session. */
public final class TransferEngine {
    public interface Listener {
        boolean accept(String name,long bytes);
        void progress(String name,long done,long total);
        void completed(String name,File file);
        void status(String message);
    }
    private static final String MAGIC="NEARDROP-1";
    private static final byte REJECT=0,READY=1,ALREADY=2,OK=3,ERROR=4;
    private static final int TIMEOUT=120000;
    private static final long MAX_FILE=1L<<40; // 1 TiB bounded protocol
    private static final int MAX_CHUNK=4*1024*1024;
    private static final int BUFFER=128*1024;
    private static final long PAIR_TTL=60*60*1000L;
    private static final int MAX_ACCEPTED=1024;
    private TransferEngine(){}
    static String hex(byte[] b){StringBuilder s=new StringBuilder(b.length*2);for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    static byte[] unhex(String s){if(!Pairing.hex64(s))throw new IllegalArgumentException("Invalid digest");byte[] a=new byte[32];for(int i=0;i<32;i++)a[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return a;}
    private static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static byte[] fileHash(File f,AtomicBoolean cancelled)throws IOException {
        MessageDigest md=digest();byte[] b=new byte[BUFFER];try(InputStream in=new BufferedInputStream(new FileInputStream(f),BUFFER)){for(int n;(n=in.read(b))!=-1;){checkCancelled(cancelled);md.update(b,0,n);}}return md.digest();
    }
    static String safeName(String name){
        if(name==null||name.length()<1||name.length()>180||name.equals(".")||name.equals("..")||
              name.endsWith(".")||name.endsWith(" ")||name.matches(".*[\\\\/:*?\"<>|].*")||
              name.codePoints().anyMatch(c->c<32||c==127||c==0x202e||c==0x202d))
            throw new IllegalArgumentException("Unsafe filename");
        String stem=name.split("\\.",2)[0].trim().toUpperCase(Locale.ROOT);
        if(stem.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")||name.startsWith("."))throw new IllegalArgumentException("Reserved filename");
        return name;
    }
    private static String id(String name,long size,byte[] hash){MessageDigest md=digest();md.update(name.getBytes(StandardCharsets.UTF_8));md.update((byte)0);md.update(Long.toString(size).getBytes(StandardCharsets.US_ASCII));md.update((byte)0);md.update(hash);return hex(md.digest());}
    private static void checkCancelled(AtomicBoolean c)throws InterruptedIOException{if(c!=null&&c.get())throw new InterruptedIOException("Transfer paused. Retry the same file and pairing code to resume.");}
    public static Receiver listen(InetAddress bind,File incomingDir,Listener listener)throws Exception{
        Objects.requireNonNull(listener,"listener");
        if(!Pairing.isLocalAddress(bind))throw new IllegalArgumentException("Select a local IPv4 Wi-Fi or hotspot address");
        return new Receiver(bind,incomingDir,listener);
    }
    public static final class Receiver implements AutoCloseable {
        private final SSLServerSocket server;
        private final Pairing pairing;
        private final Listener listener;
        private final File dir,partials;
        private final long expires=System.currentTimeMillis()+PAIR_TTL;
        private final Map<String,Partial> known=new HashMap<>();
        private volatile boolean closing=false;
        private volatile SSLSocket active;
        private final Thread thread;
        private Receiver(InetAddress bind,File target,Listener l)throws Exception{
            listener=l;dir=target.getCanonicalFile();
            if((!dir.isDirectory()&&!dir.mkdirs())||!dir.isDirectory())throw new IOException("Cannot use receive folder");
            TlsIdentity identity=TlsIdentity.fresh();byte[] secret=new byte[32];new SecureRandom().nextBytes(secret);
            partials=Files.createTempDirectory(dir.toPath(),".neardrop-").toFile();
            server=(SSLServerSocket)identity.context.getServerSocketFactory().createServerSocket();
            try{server.setReuseAddress(false);server.bind(new InetSocketAddress(bind,0),8);server.setSoTimeout(1000);TlsIdentity.tlsOnly(server);}
            catch(Exception e){try{server.close();}catch(IOException ignored){}partials.delete();throw e;}
            pairing=new Pairing(bind.getHostAddress(),server.getLocalPort(),hex(secret),identity.fingerprint);
            thread=new Thread(this::loop,"NearDrop receiver");thread.setDaemon(true);thread.start();
        }
        public Pairing pairing(){return pairing;}
        private void loop(){
            try{
                while(!closing&&System.currentTimeMillis()<expires){
                    try(SSLSocket socket=(SSLSocket)server.accept()){
                        active=socket;socket.setSoTimeout(TIMEOUT);socket.setTcpNoDelay(true);TlsIdentity.tlsOnly(socket);
                        try{socket.startHandshake();handle(socket);}
                        catch(IOException|RuntimeException e){if(!closing)listener.status("Connection ended. Retry the same file to resume if needed.");}
                        finally{active=null;}
                    }catch(SocketTimeoutException ignored){}catch(IOException e){if(!closing)listener.status("Receiver connection interrupted.");}
                }
                if(!closing)listener.status("Pairing expired. Start Receive again.");
            }finally{closing=true;try{server.close();}catch(IOException ignored){}cleanup();}
        }
        private void handle(SSLSocket socket)throws IOException{
            DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream(),BUFFER));
            DataOutputStream out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(),BUFFER));
            // Token only accepted after encrypted handshake; use constant-time equality.
            if(!MAGIC.equals(in.readUTF())){out.writeByte(REJECT);out.flush();return;}
            String secret=in.readUTF();
            if(!Pairing.hex64(secret)||!MessageDigest.isEqual(unhex(pairing.token),unhex(secret))){out.writeByte(REJECT);out.flush();return;}
            String rawName=in.readUTF(),name;long size=in.readLong();byte[] expected=new byte[32];in.readFully(expected);
            int chunk=in.readInt();
            try{name=safeName(rawName);if(size<0||size>MAX_FILE||chunk!=ChunkPlan.size(size))throw new IllegalArgumentException();}
            catch(RuntimeException e){out.writeByte(REJECT);out.flush();return;}
            String id=id(name,size,expected);Partial p=known.get(id);
            if(p!=null&&p.finished!=null&&p.finished.isFile()){out.writeByte(ALREADY);out.flush();return;}
            if(p==null){
                if(known.size()>=MAX_ACCEPTED||size>dir.getUsableSpace()||closing){out.writeByte(REJECT);out.flush();return;}
                if(!listener.accept(name,size)||closing){out.writeByte(REJECT);out.flush();return;}
                p=new Partial(new File(partials,id+".part"),size,chunk);known.put(id,p);
            }
            if(size-p.verified>dir.getUsableSpace()){out.writeByte(REJECT);out.flush();return;}
            // Only an explicitly accepted exact file manifest can resume.
            out.writeByte(READY);out.writeLong(p.verified);out.flush();
            listener.progress(name,p.verified,size);
            try(RandomAccessFile f=new RandomAccessFile(p.path,"rw")){
                if(f.length()!=p.verified){known.remove(id);p.path.delete();throw new IOException("Partial file changed");}
                f.seek(p.verified);
                byte[] b=new byte[Math.min(MAX_CHUNK,chunk)],actual=new byte[32];
                while(p.verified<size){
                    long offset=in.readLong();int n=in.readInt();
                    if(offset!=p.verified||n!=ChunkPlan.length(size,chunk,offset)||n<=0||n>b.length)throw new IOException("Invalid chunk");
                    in.readFully(actual);in.readFully(b,0,n);MessageDigest md=digest();md.update(b,0,n);
                    if(!MessageDigest.isEqual(actual,md.digest()))throw new IOException("Chunk hash mismatch");
                    f.write(b,0,n);p.verified+=n;
                    listener.progress(name,p.verified,size);
                    if(closing)throw new InterruptedIOException("Receiver stopped");
                }
                f.getFD().sync();
            }
            // Validate complete content before making file visible. No overwrite.
            if(!MessageDigest.isEqual(fileHash(p.path,null),expected)){
                known.remove(id);p.path.delete();out.writeByte(ERROR);out.flush();throw new IOException("File hash mismatch");
            }
            File finalFile=unique(name);
            Files.move(p.path.toPath(),finalFile.toPath());p.finished=finalFile;
            out.writeByte(OK);out.flush();listener.completed(name,finalFile);
        }
        private File unique(String name)throws IOException {
            int dot=name.lastIndexOf('.');String base=dot>0?name.substring(0,dot):name,ext=dot>0?name.substring(dot):"";
            for(int i=0;i<10000;i++){String candidate=i==0?name:base+" ("+i+")"+ext;File f=new File(dir,candidate);if(!f.exists()&&!Files.isSymbolicLink(f.toPath()))return f;}
            throw new IOException("Too many files with this name");
        }
        @Override public void close(){
            closing=true;try{server.close();}catch(IOException ignored){}
            SSLSocket s=active;if(s!=null)try{s.close();}catch(IOException ignored){}
        }
        private void cleanup(){for(Partial p:known.values())if(p.finished==null)p.path.delete();partials.delete();}
    }
    private static final class Partial {
        final File path;final long total;final int chunk;long verified;File finished;
        Partial(File p,long t,int c){path=p;total=t;chunk=c;}
    }
    public static void send(Pairing pairing,File file,String displayName,Listener listener,AtomicBoolean cancelled)throws Exception{
        Objects.requireNonNull(pairing,"pairing");Objects.requireNonNull(listener,"listener");
        final String name=safeName(displayName==null?file.getName():displayName);
        if(!file.isFile()||!file.canRead())throw new IOException("File is unavailable");
        long total=file.length();if(total<0||total>MAX_FILE)throw new IOException("File is too large");
        listener.status("Preparing "+name+"…");long modified=file.lastModified();byte[] fullHash=fileHash(file,cancelled);
        if(file.length()!=total||file.lastModified()!=modified)throw new IOException("Source changed while preparing");
        int chunk=ChunkPlan.size(total);SSLContext ctx=TlsIdentity.pinnedClient(pairing.fingerprint);
        try(SSLSocket socket=(SSLSocket)ctx.getSocketFactory().createSocket()){
            AtomicBoolean ended=new AtomicBoolean(false);
            Thread watcher=new Thread(()->{
                try{while(!ended.get()&&cancelled!=null&&!cancelled.get())Thread.sleep(100);}
                catch(InterruptedException ignored){}
                if(!ended.get()&&cancelled!=null&&cancelled.get())try{socket.close();}catch(IOException ignored){}
            },"NearDrop cancel watcher");watcher.setDaemon(true);watcher.start();
            try{
            checkCancelled(cancelled);socket.connect(new InetSocketAddress(InetAddress.getByName(pairing.host),pairing.port),15000);
            socket.setSoTimeout(TIMEOUT);socket.setTcpNoDelay(true);TlsIdentity.tlsOnly(socket);socket.startHandshake();
            DataOutputStream out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(),BUFFER));
            DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream(),BUFFER));
            out.writeUTF(MAGIC);out.writeUTF(pairing.token);out.writeUTF(name);out.writeLong(total);out.write(fullHash);out.writeInt(chunk);out.flush();
            listener.status("Waiting for receiver…");
            int answer=in.readUnsignedByte();
            if(answer==ALREADY){listener.progress(name,total,total);listener.completed(name,file);return;}
            if(answer!=READY)throw new IOException("Receiver rejected the file or pairing expired");
            long offset=in.readLong();
            if(!ChunkPlan.validOffset(total,chunk,offset))throw new IOException("Invalid resume offset");
            listener.status(offset>0?"Resuming "+name:"Sending "+name);listener.progress(name,offset,total);
            try(RandomAccessFile f=new RandomAccessFile(file,"r")){
                f.seek(offset);byte[] b=new byte[chunk];
                while(offset<total){
                    checkCancelled(cancelled);
                    int n=ChunkPlan.length(total,chunk,offset);f.readFully(b,0,n);
                    MessageDigest md=digest();md.update(b,0,n);
                    out.writeLong(offset);out.writeInt(n);out.write(md.digest());out.write(b,0,n);
                    // Flush each chunk so the receiver can verify it and persist a resume checkpoint.
                    out.flush();offset+=n;listener.progress(name,offset,total);
                }
            }
            out.flush();checkCancelled(cancelled);
            if(in.readUnsignedByte()!=OK)throw new IOException("Receiver could not verify file");
            listener.completed(name,file);
            }catch(IOException e){if(cancelled!=null&&cancelled.get())throw new InterruptedIOException("Transfer paused. Retry the same file and pairing code to resume.");throw e;}
            finally{ended.set(true);watcher.interrupt();}
        }
    }
}
