package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;

/** LAN-only file transfer. Every accepted file is streamed in Blood-planned,
 * SHA-256-verified chunks over an explicitly fingerprint-pinned TLS session.
 * Each durable resume is authorized by a fresh pairing and consent. */
public final class TransferEngine {
    public interface Listener {
        boolean accept(String name,long bytes);
        default boolean singleBatch(){return false;}
        default void batchFinished(Receiver receiver){}
        // A null offer requests text. Null response always declines.
        default ClipLink link(String host){return null;}
        default byte[] preview(File source,String name){return null;}
        default String clipboard(String host,String offer){return null;}
        default boolean acceptBatch(List<Offer> offers){for(Offer offer:offers)if(!accept(offer.name,offer.bytes))return false;return true;}
        /** Called after consent, only for a different existing regular file. */
        default DuplicatePolicy duplicate(Offer offer,File existing){return DuplicatePolicy.RENAME;}
        default void skipped(String name,long bytes){status("Skipped "+name);}
        void progress(String name,long done,long total);
        void completed(String name,File file);
        void status(String message);
    }
    private static final String CLIP="NEARDROP-CLIP-1";
    private static byte[] clipBytes(String text)throws IOException{
        if(text==null||text.isEmpty()||text.length()>65536)throw new IOException("Clipboard empty or too large");
        byte[] data=text.getBytes(StandardCharsets.UTF_8);
        if(data.length>65536)throw new IOException("Clipboard limit is 64 KiB");
        return data;
    }
    private static String readClip(DataInputStream in)throws IOException{
        int n=in.readInt();
        if(n<1||n>65536)throw new IOException("Invalid clipboard length");
        byte[] bytes=new byte[n];in.readFully(bytes);
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
    }
    /** Explicit exchange over the existing paired channel. Null requests a copy. */
    public static String clipboard(Pairing pair,String text)throws Exception{
        byte[] data=text==null?null:clipBytes(text);
        return connect(pair,null,(in,out)->{
            out.writeUTF(CLIP);out.writeUTF(pair.token);out.writeBoolean(data!=null);
            if(data!=null){out.writeInt(data.length);out.write(data);}
            out.flush();
            if(in.readUnsignedByte()!=OK)throw new IOException("Clipboard declined or pairing expired");
            return data==null?readClip(in):"";
        });
    }
    public static void sync(Pairing pair,ClipLink link)throws Exception{
        try{
            connect(pair,link.stopped,(in,out)->{
                out.writeUTF(ClipLink.MAGIC);out.writeUTF(pair.token);out.flush();
                if(in.readUnsignedByte()!=OK)throw new IOException("Clipboard declined");
                link.run(in,out,true);return null;
            });
        }finally{if(!link.stopped.get())link.finish();}
    }
    public enum DuplicatePolicy {RENAME,SKIP,REPLACE}
    private static final String PREVIEW="NEARDROP-BATCH-3";
    private static final String V4_BATCH="NEARDROP-BATCH-2",V4_GRANTED="NEARDROP-GRANTED-2";
    private static final String MAGIC="NEARDROP-1", BATCH_MAGIC="NEARDROP-BATCH-1", GRANTED_MAGIC="NEARDROP-GRANTED-1";
    private static final int MAX_BATCH=100,MAX_GRANTS=128,MAX_STREAMS=3;
    private static final long LARGE=16L*1024*1024;
    private static final byte REJECT=0,READY=1,ALREADY=2,OK=3,ERROR=4,SKIPPED=5,LOW_SPACE=6;
    private static final int TIMEOUT=120000;
    private static final long MAX_FILE=1L<<40; // 1 TiB bounded protocol
    private static final int MAX_CHUNK=4*1024*1024;
    private static final int BUFFER=128*1024;
    private static final long PAIR_TTL=60*60*1000L;
    private static final int MAX_ACCEPTED=1024;
    static boolean fits(long bytes,long free){
        return bytes>=0&&free>=8L*1024*1024&&bytes<=free-8L*1024*1024;
    }
    private static int response(DataInputStream in)throws IOException{
        int code=in.readUnsignedByte();
        if(code==LOW_SPACE)throw new IOException("Receiver storage is low. Free space there and retry.");
        return code;
    }
    private TransferEngine(){}
    static String hex(byte[] b){
        char[] result=new char[b.length*2];int i=0;
        for(byte x:b){result[i++]=Character.forDigit((x&255)>>>4,16);result[i++]=Character.forDigit(x&15,16);}
        return new String(result);
    }
    static byte[] unhex(String s){if(!Pairing.hex64(s))throw new IllegalArgumentException("Invalid digest");byte[] a=new byte[32];for(int i=0;i<32;i++)a[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return a;}
    static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    static byte[] fileHash(File f,AtomicBoolean cancelled)throws IOException {
        MessageDigest md=digest();byte[] b=new byte[(int)Math.min(BUFFER,Math.max(1,f.length()))];try(InputStream in=new FileInputStream(f)){for(int n;(n=in.read(b))!=-1;){checkCancelled(cancelled);md.update(b,0,n);}}return md.digest();
    }
    static String safeName(String name){
        if(name==null||name.length()<1||name.length()>180||name.equals(".")||name.equals("..")||
              name.endsWith(".")||name.endsWith(" ")||name.matches(".*[\\\\/:*?\"<>|].*")||
              name.codePoints().anyMatch(c->c<32||c==127||Character.getType(c)==Character.FORMAT))
            throw new IllegalArgumentException("Unsafe filename");
        String stem=name.split("\\.",2)[0].trim().toUpperCase(Locale.ROOT);
        if(stem.matches("CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³]")||name.startsWith("."))throw new IllegalArgumentException("Reserved filename");
        return name;
    }
    private static String id(String name,long size,byte[] hash){MessageDigest md=digest();md.update(name.getBytes(StandardCharsets.UTF_8));md.update((byte)0);md.update(Long.toString(size).getBytes(StandardCharsets.US_ASCII));md.update((byte)0);md.update(hash);return hex(md.digest());}
    private static void checkCancelled(AtomicBoolean c)throws InterruptedIOException{if(c!=null&&c.get())throw new InterruptedIOException("Transfer paused. Retry the same file and pairing code to resume.");}
    public static final class Offer {
        public final String name,sha256;public final long bytes;
        public final byte[] preview;
        private Offer(Manifest m){this(m,null);}
        private Offer(Manifest m,byte[] preview){this.preview=preview;name=m.name;bytes=m.size;sha256=hex(m.hash);}
    }
    public static final class SendFile {
        public final File file;public final String name;
        public SendFile(File file,String name){this.file=Objects.requireNonNull(file);this.name=TransferPaths.relative(name==null?file.getName():name);}
    }
    private static final class Manifest {
        final String name,id;final long size;final int chunk;final byte[] hash;
        Manifest(String n,long s,int c,byte[] h){
            name=TransferPaths.relative(n);size=s;chunk=c;hash=h.clone();
            if(s<0||s>MAX_FILE||h.length!=32||c!=ChunkPlan.size(s))throw new IllegalArgumentException("Invalid manifest");
            id=id(n,s,h);
        }
        static Manifest read(DataInputStream in,boolean nested)throws IOException {
            String n=in.readUTF();if(!nested)safeName(n);long s=in.readLong();byte[] h=new byte[32];in.readFully(h);int c=in.readInt();return new Manifest(n,s,c,h);
        }
        void write(DataOutputStream out)throws IOException{out.writeUTF(name);out.writeLong(size);out.write(hash);out.writeInt(chunk);}
    }
    private static final class Prepared {
        final SendFile source;final Manifest manifest;final long modified;
        Prepared(SendFile s,Manifest m,long mod){source=s;manifest=m;modified=mod;}
        void check()throws IOException{
            if(source.file.length()!=manifest.size||source.file.lastModified()!=modified||!TransferPaths.regular(source.file))throw new IOException("Source changed after preparing "+manifest.name);
        }
    }
    private static Prepared prepare(SendFile source,Listener listener,AtomicBoolean cancelled)throws IOException{
        File f=source.file;if(!TransferPaths.regular(f)||!f.canRead())throw new IOException("File is unavailable");
        long size=f.length(),modified=f.lastModified();
        if(size<0||size>MAX_FILE)throw new IOException("File is too large");
        listener.status("Preparing "+source.name+"…");byte[] h=fileHash(f,cancelled);
        Prepared p=new Prepared(source,new Manifest(source.name,size,ChunkPlan.size(size),h),modified);p.check();return p;
    }
    public static List<SendFile> folder(File root)throws IOException{return TransferPaths.folder(root);}
    public static Receiver listen(InetAddress bind,File incomingDir,Listener listener)throws Exception{
        Objects.requireNonNull(listener,"listener");if(!Pairing.isLocalAddress(bind))throw new IllegalArgumentException("Select a local IPv4 Wi-Fi or hotspot address");
        return new Receiver(bind,incomingDir,listener);
    }
    public static final class Receiver implements AutoCloseable {
        private final SSLServerSocket server;
        private final Pairing pairing;
        private final Listener listener;
        private final File dir;
        private final ResumeStore store;
        private final long expires=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(PAIR_TTL);
        private final ConcurrentMap<String,ResumeStore.State> known=new ConcurrentHashMap<>();
        private final Set<String> legacyApproved=ConcurrentHashMap.newKeySet();
        private final ConcurrentMap<String,Grant> grants=new ConcurrentHashMap<>();
        private static final class Grant {final Set<String> ids;final boolean nested;Grant(Set<String> ids,boolean nested){this.ids=ids;this.nested=nested;}}
        private final Set<SSLSocket> active=ConcurrentHashMap.newKeySet();
        private final Object consentLock=new Object(),finalLock=new Object();
        private final Object[] stripes=new Object[64];
        private final ExecutorService workers;
        private volatile boolean closing=false;
        private final Thread thread;
        private Receiver(InetAddress bind,File target,Listener l)throws Exception{
            listener=l;dir=target.getCanonicalFile();
            if((!dir.isDirectory()&&!dir.mkdirs())||!dir.isDirectory())throw new IOException("Cannot use receive folder");
            for(int i=0;i<stripes.length;i++)stripes[i]=new Object();
            TlsIdentity identity=TlsIdentity.fresh();byte[] secret=new byte[32];new SecureRandom().nextBytes(secret);
            store=new ResumeStore(dir);SSLServerSocket candidate=null;
            try{
                candidate=(SSLServerSocket)identity.context.getServerSocketFactory().createServerSocket();
                candidate.setReuseAddress(false);candidate.bind(new InetSocketAddress(bind,0),8);candidate.setSoTimeout(1000);TlsIdentity.tlsOnly(candidate);
            }catch(Exception e){if(candidate!=null)try{candidate.close();}catch(IOException ignored){}store.close();throw e;}
            server=candidate;pairing=new Pairing(bind.getHostAddress(),server.getLocalPort(),hex(secret),identity.fingerprint);
            workers=new ThreadPoolExecutor(MAX_STREAMS+1,MAX_STREAMS+1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(6),r->{Thread t=new Thread(r,"NearDrop receive worker");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
            thread=new Thread(this::loop,"NearDrop receiver");thread.setDaemon(true);thread.start();
        }
        public Pairing pairing(){return pairing;}
        /** Nonblocking stop; wait from a worker/test if immediately restarting. */
        public boolean awaitClosed(long timeoutMillis)throws InterruptedException{thread.join(Math.max(1,timeoutMillis));return !thread.isAlive();}
        private void loop(){
            try{
                while(!closing&&(clipBusy.get()||System.nanoTime()-expires<0)){
                    try{
                        SSLSocket socket=(SSLSocket)server.accept();active.add(socket);
                        if(closing){active.remove(socket);socket.close();break;}
                        try{workers.execute(()->serve(socket));}catch(RejectedExecutionException e){active.remove(socket);socket.close();}
                    }catch(SocketTimeoutException ignored){}catch(IOException e){if(!closing)listener.status("Receiver connection interrupted.");}
                }
                if(!closing)listener.status("Pairing expired. Start Receive again.");
            }finally{
                closing=true;try{server.close();}catch(IOException ignored){}
                for(SSLSocket s:active)try{s.close();}catch(IOException ignored){}
                workers.shutdown();
                try{while(!workers.awaitTermination(1,TimeUnit.SECONDS)){}}
                catch(InterruptedException e){workers.shutdownNow();Thread.currentThread().interrupt();}
                try{store.close();}catch(IOException ignored){}
            }
        }
        private void serve(SSLSocket socket){
            try(SSLSocket s=socket){
                if(closing)return;s.setSoTimeout(15000);s.setTcpNoDelay(true);TlsIdentity.tlsOnly(s);s.startHandshake();handle(s);
            }catch(IOException|RuntimeException e){if(!closing)listener.status("Connection ended. Retry the same file to resume if needed.");}
            finally{active.remove(socket);}
        }
        private static void answer(DataOutputStream out,int code)throws IOException{out.writeByte(code);out.flush();}
        private boolean authenticated(DataInputStream in)throws IOException{
            String secret=in.readUTF();return Pairing.hex64(secret)&&MessageDigest.isEqual(unhex(pairing.token),unhex(secret))&&!closing&&System.nanoTime()-expires<0;
        }
        private final Set<String> processed=ConcurrentHashMap.newKeySet();
        private final AtomicBoolean retired=new AtomicBoolean();
        private final AtomicBoolean clipBusy=new AtomicBoolean();
        private void handle(SSLSocket socket)throws IOException{
            DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream(),BUFFER));
            DataOutputStream out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(),BUFFER));
            String protocol=in.readUTF();
            if(ClipLink.MAGIC.equals(protocol)){
                if(!authenticated(in)||!clipBusy.compareAndSet(false,true)){answer(out,REJECT);return;}
                try{
                    ClipLink link=listener.link(socket.getInetAddress().getHostAddress());
                    if(link==null||closing){if(link!=null)link.finish();answer(out,REJECT);return;}
                    try{answer(out,OK);socket.setSoTimeout(15000);}
                    catch(IOException e){link.finish();throw e;}
                    try{link.run(in,out,false);}catch(IOException ended){if(!closing)listener.status("Clipboard disconnected.");}
                }finally{clipBusy.set(false);}
                return;
            }
            if(CLIP.equals(protocol)){
                if(!authenticated(in)||!clipBusy.compareAndSet(false,true)){answer(out,REJECT);return;}
                try{
                    socket.setSoTimeout(TIMEOUT);
                    String offer=in.readBoolean()?readClip(in):null;
                    String result=listener.clipboard(socket.getInetAddress().getHostAddress(),offer);
                    if(closing||result==null){answer(out,REJECT);return;}
                    byte[] reply=offer==null?clipBytes(result):null;
                    out.writeByte(OK);
                    if(reply!=null){out.writeInt(reply.length);out.write(reply);}
                    out.flush();
                }finally{clipBusy.set(false);}
                return;
            }
            boolean v4=PREVIEW.equals(protocol)||V4_BATCH.equals(protocol)||V4_GRANTED.equals(protocol);
            if(!v4&&!MAGIC.equals(protocol)&&!BATCH_MAGIC.equals(protocol)&&!GRANTED_MAGIC.equals(protocol)){answer(out,REJECT);return;}
            if(retired.get()||!authenticated(in)){answer(out,REJECT);return;}
            socket.setSoTimeout(TIMEOUT);
            if(BATCH_MAGIC.equals(protocol)||V4_BATCH.equals(protocol)||PREVIEW.equals(protocol)){approveBatch(in,out,v4,PREVIEW.equals(protocol));return;}
            String grant=GRANTED_MAGIC.equals(protocol)||V4_GRANTED.equals(protocol)?in.readUTF():null;final Manifest m;
            try{m=Manifest.read(in,v4);}catch(RuntimeException e){answer(out,REJECT);return;}
            if(grant==null&&listener.singleBatch()){answer(out,REJECT);return;}
            if(grant!=null){
                Grant g=Pairing.hex64(grant)?grants.get(grant):null;if(g==null||g.nested!=v4||!g.ids.contains(m.id)){answer(out,REJECT);return;}
            }
            // Stripes bound memory and prevent simultaneous writes to an identical manifest.
            synchronized(stripes[(m.id.hashCode()&0x7fffffff)%stripes.length]){
                if(grant==null&&!legacyApproved.contains(m.id)){
                    synchronized(consentLock){
                        if(closing||legacyApproved.size()>=MAX_ACCEPTED||!listener.accept(m.name,m.size)){answer(out,REJECT);return;}
                        if(closing){answer(out,REJECT);return;}legacyApproved.add(m.id);
                    }
                }
                if(closing||retired.get()){answer(out,REJECT);return;}
                if(receiveFile(m,in,out,v4)&&listener.singleBatch()){
                    processed.add(m.id);
                    if(processed.containsAll(grants.get(grant).ids)&&retired.compareAndSet(false,true)){
                        listener.batchFinished(this);
                        close();
                    }
                }
            }
        }
        private void approveBatch(DataInputStream in,DataOutputStream out,boolean v4,boolean previews)throws IOException{
            int count=in.readInt();if(count<1||count>MAX_BATCH){answer(out,REJECT);return;}
            long needed=0;
            ArrayList<Offer> offers=new ArrayList<>(count);Set<String> ids=new HashSet<>(),names=new HashSet<>();
            try{for(int i=0;i<count;i++){
                Manifest m=Manifest.read(in,v4);if(!ids.add(m.id))throw new IllegalArgumentException("Duplicate manifest");TransferPaths.addUnique(names,m.name);byte[] thumbnail=null;
                if(previews){
                    int len=in.readUnsignedShort();
                    if(len>0){
                        if(i>=12||len!=64*64*3&&len>512)throw new IOException("Invalid preview");
                        thumbnail=new byte[len];in.readFully(thumbnail);
                    }
                }
                // Estimate only. Revalidate the journal and actual allocation after consent.
                File target=TransferPaths.destination(dir,m.name,false);
                if(!TransferPaths.regular(target)||target.length()!=m.size)
                    needed+=Math.max(0,m.size-store.partialBytes(m.id));
                offers.add(new Offer(m,thumbnail));
            }}catch(RuntimeException e){answer(out,REJECT);return;}
            synchronized(consentLock){
                if(!fits(needed,dir.getUsableSpace())){
                    listener.status("Low storage. Free space and retry this batch.");
                    answer(out,LOW_SPACE);return;
                }
                if(listener.singleBatch()&&!grants.isEmpty()){
                    // A pause can reopen the same manifest, never a different batch.
                    Map.Entry<String,Grant> original=grants.entrySet().iterator().next();
                    if(retired.get()||closing||original.getValue().nested!=v4||!original.getValue().ids.equals(ids)){
                        answer(out,REJECT);return;
                    }
                    out.writeByte(READY);out.writeUTF(original.getKey());out.flush();return;
                }
                if(grants.size()>=MAX_GRANTS||closing||!listener.acceptBatch(Collections.unmodifiableList(offers))||closing){answer(out,REJECT);return;}
                byte[] key=new byte[32];new SecureRandom().nextBytes(key);String grant=hex(key);grants.put(grant,new Grant(Collections.unmodifiableSet(ids),v4));
                out.writeByte(READY);out.writeUTF(grant);out.flush();
            }
        }
        private boolean receiveFile(Manifest m,DataInputStream in,DataOutputStream out,boolean v4)throws IOException{
            ResumeStore.State p=known.get(m.id);
            if(p==null){
                synchronized(known){
                    p=known.get(m.id);
                    if(p==null){
                        if(known.size()>=MAX_ACCEPTED){
                            for(ResumeStore.State old:known.values())if(old.completed!=null)known.remove(old.id,old);
                        }
                        if(known.size()>=MAX_ACCEPTED){answer(out,REJECT);return false;}
                        try{p=store.load(m.id,m.name,m.size,m.chunk,m.hash);}catch(IOException e){answer(out,REJECT);throw e;}
                        known.put(m.id,p);
                    }
                }
            }
            try{
                if(p.completed!=null){
                    // Idempotent receipt; never disclose existence before consent/grant.
                    if(TransferPaths.regular(TransferPaths.destination(dir,TransferPaths.relativeTo(dir,p.completed),false))&&p.completed.length()==m.size&&MessageDigest.isEqual(fileHash(p.completed,null),m.hash)){answer(out,ALREADY);return true;}
                    store.reset(p);known.remove(m.id,p);p=store.load(m.id,m.name,m.size,m.chunk,m.hash);known.put(m.id,p);
                }
                File existing;
                try{existing=TransferPaths.destination(dir,m.name,false);}catch(IOException e){answer(out,REJECT);throw e;}
                DuplicatePolicy policy=DuplicatePolicy.RENAME;byte[] originalHash=null;
                if(v4&&Files.exists(existing.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)){
                    if(!TransferPaths.regular(existing)){answer(out,REJECT);return false;}
                    originalHash=fileHash(existing,null);
                    if(existing.length()==m.size&&MessageDigest.isEqual(originalHash,m.hash)){
                        // Existing bytes checked locally; record receipt only after consent.
                        store.reset(p);p=store.load(m.id,m.name,m.size,m.chunk,m.hash);known.put(m.id,p);
                        store.planned(p,existing);store.finished(p,existing);answer(out,ALREADY);listener.completed(m.name,existing);return true;
                    }
                    synchronized(consentLock){if(closing){answer(out,REJECT);return false;}policy=Objects.requireNonNull(listener.duplicate(new Offer(m),existing));}
                    if(closing){answer(out,REJECT);return false;}
                    if(policy==DuplicatePolicy.SKIP){answer(out,SKIPPED);listener.skipped(m.name,m.size);return true;}
                }
                if(!fits(m.size-p.verified,dir.getUsableSpace())){
                    listener.status("Low storage. Free space and retry to resume.");answer(out,LOW_SPACE);return false;
                }
                out.writeByte(READY);out.writeLong(p.verified);out.flush();listener.progress(m.name,p.verified,m.size);
                try(RandomAccessFile f=store.open(p.part);RandomAccessFile hashes=store.open(p.journal)){
                    if(f.length()!=p.verified||hashes.length()!=ChunkPlan.count(p.verified,m.chunk)*32L)throw new IOException("Resume files changed");
                    f.seek(p.verified);hashes.seek(hashes.length());byte[] b=new byte[(int)Math.min(m.chunk,m.size)],actual=new byte[32];
                    // Batch durable writes, but commit pending hashes on pause or disconnect.
                    ByteArrayOutputStream journal=new ByteArrayOutputStream();
                    long checkpoint=p.verified;
                    MessageDigest md=digest();
                    try{
                    while(p.verified<m.size){
                        long offset=in.readLong();int n=in.readInt();
                        if(offset!=p.verified||n!=ChunkPlan.length(m.size,m.chunk,offset)||n<=0||n>b.length)throw new IOException("Invalid chunk");
                        in.readFully(actual);in.readFully(b,0,n);md.update(b,0,n);
                        if(!MessageDigest.isEqual(actual,md.digest()))throw new IOException("Chunk hash mismatch");
                        if(p.verified==checkpoint&&!fits(Math.min(m.size-p.verified,8L*1024*1024),dir.getUsableSpace())){
                            listener.status("Low storage. Free space and resume the transfer.");
                            answer(out,LOW_SPACE);return false;
                        }
                        f.write(b,0,n);
                        journal.write(actual);p.verified+=n;
                        if(p.verified-checkpoint>=8L*1024*1024){
                            store.commit(p,f,hashes,journal);checkpoint=p.verified;
                        }
                        listener.progress(m.name,p.verified,m.size);
                        if(closing)throw new InterruptedIOException("Receiver stopped");
                    }
                    }finally{store.commit(p,f,hashes,journal);}
                }
                if(!MessageDigest.isEqual(fileHash(p.part.toFile(),null),m.hash)){store.reset(p);known.remove(m.id,p);answer(out,ERROR);throw new IOException("File hash mismatch");}
                File destination;
                synchronized(finalLock){
                    File requested=TransferPaths.destination(dir,m.name,true);
                    destination=policy==DuplicatePolicy.REPLACE?requested:unique(m.name);
                    store.planned(p,destination);
                    // Re-check parent path immediately before installation. No symlink is overwritten.
                    destination=TransferPaths.destination(dir,TransferPaths.relativeTo(dir,destination),false);
                    if(policy==DuplicatePolicy.REPLACE){
                        if(originalHash==null||!TransferPaths.regular(destination)||!MessageDigest.isEqual(fileHash(destination,null),originalHash))throw new IOException("Replacement target changed after approval; retry for fresh consent");
                        Files.move(p.part,destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    }else Files.move(p.part,destination.toPath());
                    store.finished(p,destination);
                }
                answer(out,OK);listener.completed(m.name,destination);return true;
            }catch(IOException|RuntimeException e){
                // Reload after any partial failure, validating journaled bytes.
                known.remove(m.id,p);throw e;
            }
        }
        private File unique(String name)throws IOException {
            String path=name.contains("/")?name.substring(0,name.lastIndexOf('/')+1):"";
            name=name.substring(path.length());int dot=name.lastIndexOf('.');String base=dot>0?name.substring(0,dot):name,ext=dot>0?name.substring(dot):"";
            for(int i=0;i<10000;i++){
                String suffix=i==0?"":" ("+i+")";String candidate;
                if(i==0)candidate=name;
                else if(base.length()+suffix.length()+ext.length()>180)candidate=base.substring(0,Math.max(1,180-suffix.length()-ext.length()))+suffix+ext.substring(0,Math.min(ext.length(),180-suffix.length()-1));
                else candidate=base+suffix+ext;
                File f=TransferPaths.destination(dir,path+candidate,true);if(!Files.exists(f.toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))return f;
            }throw new IOException("Too many files with this name");
        }
        @Override public void close(){closing=true;try{server.close();}catch(IOException ignored){}for(SSLSocket s:active)try{s.close();}catch(IOException ignored){}}
    }
    private interface ClientExchange<T>{T run(DataInputStream in,DataOutputStream out)throws Exception;}
    private static <T>T connect(Pairing p,AtomicBoolean cancelled,ClientExchange<T> exchange)throws Exception{
        SSLContext ctx=TlsIdentity.pinnedClient(p.fingerprint);
        try(SSLSocket socket=(SSLSocket)ctx.getSocketFactory().createSocket()){
            AtomicBoolean ended=new AtomicBoolean(false);
            Thread watcher=new Thread(()->{
                try{while(!ended.get()&&cancelled!=null&&!cancelled.get())Thread.sleep(100);}catch(InterruptedException ignored){}
                if(!ended.get()&&cancelled!=null&&cancelled.get())try{socket.close();}catch(IOException ignored){}
            },"NearDrop cancel watcher");watcher.setDaemon(true);watcher.start();
            try{
                checkCancelled(cancelled);socket.connect(new InetSocketAddress(InetAddress.getByName(p.host),p.port),15000);
                socket.setSoTimeout(TIMEOUT);socket.setTcpNoDelay(true);TlsIdentity.tlsOnly(socket);socket.startHandshake();
                DataOutputStream out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(),BUFFER));
                DataInputStream in=new DataInputStream(new BufferedInputStream(socket.getInputStream(),BUFFER));return exchange.run(in,out);
            }catch(IOException e){if(cancelled!=null&&cancelled.get())throw new InterruptedIOException("Transfer paused. Retry the same file and pairing code to resume.");throw e;}
            finally{ended.set(true);watcher.interrupt();}
        }
    }
    public static void send(Pairing pairing,File file,String displayName,Listener listener,AtomicBoolean cancelled)throws Exception{
        Objects.requireNonNull(pairing,"pairing");Objects.requireNonNull(listener,"listener");
        SendFile source=new SendFile(file,displayName);
        if(source.name.contains("/")){sendAdaptiveBatch(pairing,Collections.singletonList(source),listener,cancelled,1);return;}
        sendPrepared(pairing,prepare(source,listener,cancelled),null,listener,cancelled,false,null);
    }
    private static void sendPrepared(Pairing pairing,Prepared p,String grant,Listener listener,AtomicBoolean cancelled,boolean v4,AdaptiveTransfer adaptive)throws Exception{
        for(int attempt=0;;attempt++){
            try{sendOnce(pairing,p,grant,listener,cancelled,v4,adaptive);return;}
            catch(IOException e){
                if(!adaptiveRetry(e)||grant==null||attempt>=3)throw e;
                checkCancelled(cancelled);
                listener.status("Connection lost • reconnecting "+(attempt+1)+"/3");
                for(int i=0;i<(10<<attempt);i++){Thread.sleep(100);checkCancelled(cancelled);}
            }
        }
    }
    private static boolean adaptiveRetry(IOException e){
        return e instanceof SocketException||e instanceof SocketTimeoutException||e instanceof EOFException;
    }
    private static void sendOnce(Pairing pairing,Prepared p,String grant,Listener listener,AtomicBoolean cancelled,boolean v4,AdaptiveTransfer adaptive)throws Exception{
        p.check();Manifest m=p.manifest;
        connect(pairing,cancelled,(in,out)->{
            out.writeUTF(grant==null?MAGIC:v4?V4_GRANTED:GRANTED_MAGIC);out.writeUTF(pairing.token);if(grant!=null)out.writeUTF(grant);
            m.write(out);out.flush();listener.status("Waiting for receiver: "+m.name+"…");
            int answer=response(in);
            if(answer==SKIPPED&&v4){listener.skipped(m.name,m.size);return null;}
            if(answer==ALREADY){listener.progress(m.name,m.size,m.size);listener.completed(m.name,p.source.file);return null;}
            if(answer!=READY)throw new IOException("Receiver rejected the file or pairing expired");
            long offset=in.readLong();if(!ChunkPlan.validOffset(m.size,m.chunk,offset))throw new IOException("Invalid resume offset");
            listener.status(offset>0?"Resuming "+m.name:"Sending "+m.name);listener.progress(m.name,offset,m.size);
            try(RandomAccessFile f=new RandomAccessFile(p.source.file,"r")){
                f.seek(offset);byte[] b=new byte[(int)Math.min(m.chunk,m.size)];MessageDigest md=digest();
                while(offset<m.size){
                    checkCancelled(cancelled);int n=ChunkPlan.length(m.size,m.chunk,offset);f.readFully(b,0,n);md.update(b,0,n);
                    out.writeLong(offset);out.writeInt(n);out.write(md.digest());
                    if(adaptive==null)out.write(b,0,n);
                    else for(int pos=0;pos<n;){int amount=Math.min(adaptive.window(),n-pos);long start=System.nanoTime();out.write(b,pos,amount);adaptive.observeWrite(amount,Math.max(1,System.nanoTime()-start));pos+=amount;checkCancelled(cancelled);}
                    offset+=n;listener.progress(m.name,offset,m.size);
                }
            }
            out.flush();checkCancelled(cancelled);
            if(response(in)!=OK)throw new IOException("Receiver could not verify file");
            listener.completed(m.name,p.source.file);return null;
        });
    }
    /** Approve an exact immutable manifest before file bytes are sent.
     * 1 stream defaults to sequential; 2/3 are opt-in for multiple large files. */
    public static void sendBatch(Pairing pairing,List<SendFile> files,Listener listener,AtomicBoolean cancelled,int parallelism)throws Exception{
        batch(pairing,files,listener,cancelled,parallelism,false);
    }
    public static void sendAdaptiveBatch(Pairing pairing,List<SendFile> files,Listener listener,AtomicBoolean cancelled,int maxStreams)throws Exception{
        batch(pairing,files,listener,cancelled,maxStreams,true);
    }
    private static void batch(Pairing pairing,List<SendFile> files,Listener listener,AtomicBoolean cancelled,int parallelism,boolean adaptive)throws Exception{
        Objects.requireNonNull(pairing,"pairing");Objects.requireNonNull(listener,"listener");
        if(files==null||files.isEmpty()||files.size()>MAX_BATCH||parallelism<1||parallelism>MAX_STREAMS)throw new IllegalArgumentException("Choose 1–100 files and 1–3 streams");
        ArrayList<Prepared> prepared=new ArrayList<>();Set<String> names=new HashSet<>();boolean nested=false;
        for(SendFile file:new ArrayList<>(files)){TransferPaths.addUnique(names,file.name);nested|=file.name.contains("/");prepared.add(prepare(file,listener,cancelled));}
        final boolean v4=nested||adaptive;
        List<byte[]> previews=new ArrayList<>();
        if(adaptive)for(Prepared p:prepared){
            if(previews.size()==12)break;
            byte[] sample=listener.preview(p.source.file,p.manifest.name);
            previews.add(sample!=null&&(sample.length<=512||sample.length==12288)?sample:null);
        }
        boolean show=previews.stream().anyMatch(Objects::nonNull);
        String grant=connect(pairing,cancelled,(in,out)->{
            out.writeUTF(show?PREVIEW:v4?V4_BATCH:BATCH_MAGIC);out.writeUTF(pairing.token);out.writeInt(prepared.size());
            for(int i=0;i<prepared.size();i++){
                prepared.get(i).manifest.write(out);
                if(show){
                    byte[] sample=i<previews.size()?previews.get(i):null;
                    out.writeShort(sample==null?0:sample.length);
                    if(sample!=null)out.write(sample);
                }
            }
            out.flush();listener.status("Waiting for approval of "+prepared.size()+" files…");
            if(response(in)!=READY)throw new IOException("Batch rejected or unsupported; update receiver or request approval");
            String g=in.readUTF();if(!Pairing.hex64(g))throw new IOException("Invalid batch grant");return g;
        });
        long largeCount=prepared.stream().filter(p->p.manifest.size>=LARGE).count();
        int streams=Math.min(parallelism,(int)Math.max(1,largeCount));
        AdaptiveTransfer tuning=adaptive?AdaptiveTransfer.runtime(parallelism):null;
        AtomicBoolean stop=cancelled==null?new AtomicBoolean():cancelled;
        if(tuning!=null&&streams>1)tuning.startParallel();
        if(streams<=1){for(Prepared p:prepared){checkCancelled(stop);sendPrepared(pairing,p,grant,listener,stop,v4,tuning);}return;}
        ExecutorService pool=Executors.newFixedThreadPool(streams,r->{Thread t=new Thread(r,"NearDrop batch sender");t.setDaemon(true);return t;});
        try{
            for(int at=0;at<prepared.size();){
                int use=Math.min(prepared.size()-at,tuning==null?streams:Math.min(streams,tuning.streams()));
                if(tuning!=null&&prepared.get(at).manifest.size<LARGE)use=1;
                long start=System.nanoTime();
                CompletionService<Void> completions=new ExecutorCompletionService<>(pool);
                // Count only newly transmitted bytes (not already-present/skipped/resumed prefixes)
                // by listening to real outbound progress.
                java.util.concurrent.atomic.AtomicLong transferred=new java.util.concurrent.atomic.AtomicLong();
                for(int n=0;n<use;n++){Prepared p=prepared.get(at+n);completions.submit(()->{
                    Listener sample=new Listener(){
                        long last=-1;public boolean accept(String name,long b){return listener.accept(name,b);}
                        public void progress(String name,long d,long t){if(last>=0&&d>last)transferred.addAndGet(d-last);last=d;listener.progress(name,d,t);}
                        public void completed(String name,File f){listener.completed(name,f);}
                        public void skipped(String name,long b){listener.skipped(name,b);}
                        public void status(String m){listener.status(m);}
                    };
                    checkCancelled(stop);sendPrepared(pairing,p,grant,sample,stop,v4,tuning);return null;
                });}
                for(int n=0;n<use;n++)try{completions.take().get();}
                catch(ExecutionException e){stop.set(true);Throwable cause=e.getCause();if(cause instanceof Exception)throw (Exception)cause;throw new IOException("Parallel transfer failed",cause);}
                if(tuning!=null)tuning.observeWave(transferred.get(),System.nanoTime()-start,use);
                at+=use;
            }
        }finally{pool.shutdownNow();pool.awaitTermination(15,TimeUnit.SECONDS);}
    }
    public static final class RecipientResult {
        public final String endpoint,error;public final boolean success;
        RecipientResult(String endpoint,boolean success,String error){this.endpoint=endpoint;this.success=success;this.error=error;}
    }
    /** Bounded sequential recipients, each freshly and independently consented.
     * A failed recipient does not stop the remainder; explicit cancellation does. */
    public static List<RecipientResult> sendToMany(List<Pairing> peers,List<SendFile> files,Listener listener,AtomicBoolean cancelled,int maxStreams)throws Exception{
        if(peers==null||peers.isEmpty()||peers.size()>8)throw new IllegalArgumentException("Choose 1–8 receivers");
        Set<String> endpoints=new HashSet<>();ArrayList<Pairing> recipients=new ArrayList<>(peers);
        for(Pairing peer:recipients)if(!endpoints.add(peer.host+":"+peer.port))throw new IllegalArgumentException("Duplicate receiver");
        ArrayList<RecipientResult> results=new ArrayList<>();
        for(Pairing peer:recipients){
            checkCancelled(cancelled);String endpoint=peer.host+":"+peer.port;
            listener.status("Sending to "+endpoint);
            AtomicBoolean localStop=new AtomicBoolean(false),ended=new AtomicBoolean(false);
            Thread watch=new Thread(()->{try{while(!ended.get()){if(cancelled!=null&&cancelled.get()){localStop.set(true);return;}Thread.sleep(50);}}catch(InterruptedException ignored){}},"NearDrop multi-send cancellation");watch.setDaemon(true);watch.start();
            try{sendAdaptiveBatch(peer,files,listener,localStop,maxStreams);results.add(new RecipientResult(endpoint,true,null));}
            catch(Exception e){if(cancelled!=null&&cancelled.get())throw e;results.add(new RecipientResult(endpoint,false,"Transfer unsuccessful"));listener.status(endpoint+" unsuccessful; continuing to next receiver");}
            finally{ended.set(true);watch.interrupt();}
        }
        return Collections.unmodifiableList(results);
    }
}
