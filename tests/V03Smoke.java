package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.*;

public final class V03Smoke {
    static final InetAddress LOOP=InetAddress.getLoopbackAddress();static final int MIB=1024*1024;
    static void require(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static class Log implements TransferEngine.Listener{
        AtomicInteger accepts=new AtomicInteger(),batches=new AtomicInteger();
        ConcurrentMap<String,File> completed=new ConcurrentHashMap<>();
        ConcurrentMap<String,Long> first=new ConcurrentHashMap<>(),last=new ConcurrentHashMap<>();
        volatile List<TransferEngine.Offer> offered=Collections.emptyList();volatile boolean allow=true;
        public boolean accept(String n,long b){accepts.incrementAndGet();return allow;}
        public boolean acceptBatch(List<TransferEngine.Offer> o){batches.incrementAndGet();offered=new ArrayList<>(o);return allow;}
        public void progress(String n,long d,long t){first.putIfAbsent(n,d);last.put(n,d);}
        public void completed(String n,File f){completed.put(n,f);}
        public void status(String s){}
    }
    static class Pause extends Log{
        final AtomicBoolean stop;Pause(AtomicBoolean s){stop=s;}
        public void progress(String n,long d,long t){super.progress(n,d,t);if(d>=5L*MIB&&d<t)stop.set(true);}
    }
    static File file(Path dir,String name,int mb,long seed)throws Exception{
        File f=dir.resolve(name).toFile();Random r=new Random(seed);byte[] b=new byte[MIB];
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(f))){for(int i=0;i<mb;i++){r.nextBytes(b);out.write(b);}}return f;
    }
    static void same(File a,File b)throws Exception{require(b!=null&&b.isFile()&&a.length()==b.length()&&MessageDigest.isEqual(TransferEngine.fileHash(a,null),TransferEngine.fileHash(b,null)),"digest mismatch "+a.getName());}
    static void waitUntil(Callable<Boolean> condition)throws Exception{for(int i=0;i<300;i++){if(condition.call())return;Thread.sleep(20);}throw new AssertionError("condition not reached");}
    static TransferEngine.Receiver receiver(Path dest,Log l)throws Exception{return TransferEngine.listen(LOOP,dest.toFile(),l);}
    static void close(TransferEngine.Receiver r)throws Exception{r.close();require(r.awaitClosed(5000),"receiver close failed");}
    static void denied(Callable<Void> fn)throws Exception{try{fn.call();throw new AssertionError("unexpected acceptance");}catch(IOException|GeneralSecurityException expected){}}
    static Path single(Path dir,String glob)throws Exception{
        try(DirectoryStream<Path> stream=Files.newDirectoryStream(dir,glob)){Iterator<Path> it=stream.iterator();require(it.hasNext(),"missing "+glob);Path p=it.next();require(!it.hasNext(),"duplicate "+glob);return p;}
    }
    static void restart(Path base,boolean corrupt)throws Exception{
        Path dst=Files.createDirectory(base.resolve(corrupt?"corruption":"restart"));File src=file(base,corrupt?"corrupt.bin":"resume.bin",12,25);
        String n=src.getName();AtomicBoolean stop=new AtomicBoolean();Log first=new Log();
        TransferEngine.Receiver r=receiver(dst,first);Pairing old=r.pairing();
        try{denied(()->{TransferEngine.send(old,src,n,new Pause(stop),stop);return null;});waitUntil(()->first.last.getOrDefault(n,0L)>=2L*MIB);}
        finally{close(r);}
        require(!Files.exists(dst.resolve(n)),"incomplete final file exposed");
        Path state=dst.resolve(".neardrop-resume"),part=single(state,"*.part"),journal=single(state,"*.chunks");long durable=Files.size(journal)/32*MIB;
        require(durable>=2L*MIB&&durable<src.length(),"invalid durable offset");
        if(corrupt){
            try(RandomAccessFile f=new RandomAccessFile(part.toFile(),"rw")){f.seek(MIB+10);int b=f.readUnsignedByte();f.seek(MIB+10);f.write(b^255);f.seek(f.length());f.write(new byte[300]);}
            try(RandomAccessFile f=new RandomAccessFile(journal.toFile(),"rw")){f.seek(f.length());f.write(new byte[9]);}
        }
        Log recv=new Log();r=receiver(dst,recv);Pairing fresh=r.pairing();
        try{
            require(!old.fingerprint.equals(fresh.fingerprint)&&!old.token.equals(fresh.token),"pair reused");
            Pairing stale=new Pairing(fresh.host,fresh.port,old.token,fresh.fingerprint);
            denied(()->{TransferEngine.send(stale,src,n,new Log(),new AtomicBoolean());return null;});
            require(recv.accepts.get()==0,"old token prompted");
            recv.allow=false;denied(()->{TransferEngine.send(fresh,src,n,new Log(),new AtomicBoolean());return null;});
            require(recv.accepts.get()==1&&recv.first.isEmpty(),"resume leaked before consent");
            recv.allow=true;Log send=new Log();TransferEngine.send(fresh,src,n,send,new AtomicBoolean());
            waitUntil(()->recv.completed.containsKey(n));same(src,recv.completed.get(n));
            long offset=send.first.get(n);require(offset==(corrupt?MIB:durable),"wrong verified prefix "+offset);
            require(recv.accepts.get()==2,"consent count mismatch");System.out.println((corrupt?"Corruption recovery":"Restart resume")+" offset="+offset+"; fresh consent and SHA verified");
        }finally{close(r);}
        Log complete=new Log();r=receiver(dst,complete);
        try{
            Log send=new Log();TransferEngine.send(r.pairing(),src,n,send,new AtomicBoolean());
            require(complete.accepts.get()==1&&send.first.get(n)==src.length(),"completed record not idempotent");
            int count=0;try(DirectoryStream<Path> stream=Files.newDirectoryStream(dst)){for(Path p:stream)if(Files.isRegularFile(p))count++;}
            require(count==1,"duplicate final output");
        }finally{close(r);}
    }
    static void manifest(DataOutputStream out,File src,String n)throws Exception{out.writeUTF(n);out.writeLong(src.length());out.write(TransferEngine.fileHash(src,null));out.writeInt(ChunkPlan.size(src.length()));}
    static String rawBatch(Pairing p,File src,String n)throws Exception{
        SSLContext c=TlsIdentity.pinnedClient(p.fingerprint);
        try(SSLSocket s=(SSLSocket)c.getSocketFactory().createSocket(p.host,p.port)){
            s.setSoTimeout(5000);TlsIdentity.tlsOnly(s);s.startHandshake();DataOutputStream o=new DataOutputStream(s.getOutputStream());DataInputStream i=new DataInputStream(s.getInputStream());
            o.writeUTF("NEARDROP-BATCH-1");o.writeUTF(p.token);o.writeInt(1);manifest(o,src,n);o.flush();require(i.readUnsignedByte()==1,"raw batch rejected");return i.readUTF();
        }
    }
    static int rawGrant(Pairing p,String grant,File src,String n)throws Exception{
        SSLContext c=TlsIdentity.pinnedClient(p.fingerprint);
        try(SSLSocket s=(SSLSocket)c.getSocketFactory().createSocket(p.host,p.port)){
            s.setSoTimeout(5000);TlsIdentity.tlsOnly(s);s.startHandshake();DataOutputStream o=new DataOutputStream(s.getOutputStream());DataInputStream i=new DataInputStream(s.getInputStream());
            o.writeUTF("NEARDROP-GRANTED-1");o.writeUTF(p.token);o.writeUTF(grant);manifest(o,src,n);o.flush();return i.readUnsignedByte();
        }
    }
    static void batch(Path base)throws Exception{
        File a=file(base,"batch-a.bin",1,41),b=file(base,"batch-b.bin",2,42);
        List<TransferEngine.SendFile> files=Arrays.asList(new TransferEngine.SendFile(a,a.getName()),new TransferEngine.SendFile(b,b.getName()));
        Log recv=new Log();TransferEngine.Receiver r=receiver(Files.createDirectory(base.resolve("batch")),recv);
        try{
            Pairing p=r.pairing();recv.allow=false;
            denied(()->{TransferEngine.sendBatch(p,files,new Log(),new AtomicBoolean(),1);return null;});
            require(recv.batches.get()==1&&recv.accepts.get()==0&&recv.completed.isEmpty(),"denial moved bytes");
            recv.allow=true;String grant=rawBatch(p,a,a.getName());
            require(rawGrant(p,grant,b,b.getName())==0,"changed manifest accepted");
            require(rawGrant(p,"0".repeat(64),a,a.getName())==0,"unknown grant accepted");
            require(recv.accepts.get()==0&&recv.completed.isEmpty(),"invalid grant received bytes");
            Log send=new Log();TransferEngine.sendBatch(p,files,send,new AtomicBoolean(),1);
            waitUntil(()->recv.completed.size()==2);
            require(recv.batches.get()==3&&recv.accepts.get()==0,"wrong batch approvals");
            require(recv.offered.size()==2&&recv.offered.get(0).name.equals(a.getName())&&recv.offered.get(0).bytes==a.length()&&recv.offered.get(0).sha256.equals(TransferEngine.hex(TransferEngine.fileHash(a,null))),"not an exact manifest");
            same(a,recv.completed.get(a.getName()));same(b,recv.completed.get(b.getName()));
            try{TransferEngine.sendBatch(p,Arrays.asList(files.get(0),files.get(0)),send,new AtomicBoolean(),1);throw new AssertionError("duplicate names accepted");}catch(IllegalArgumentException expected){}
            System.out.println("Batch rejection; exact manifest approval; spoofed grant/manifest rejected; SHA verified");
        }finally{close(r);}
    }
    static void retention(Path base)throws Exception{
        Path dest=Files.createDirectory(base.resolve("retention")),state=Files.createDirectory(dest.resolve(".neardrop-resume"));String id="a".repeat(64);
        for(String suffix:Arrays.asList(".meta",".part",".chunks")){
            Path f=Files.write(state.resolve(id+suffix),new byte[]{1});Files.setLastModifiedTime(f,FileTime.fromMillis(System.currentTimeMillis()-8L*24*60*60*1000));
        }
        Path other=Files.write(state.resolve("user-file.txt"),new byte[]{1});TransferEngine.Receiver r=receiver(dest,new Log());
        try{
            for(String suffix:Arrays.asList(".meta",".part",".chunks"))require(!Files.exists(state.resolve(id+suffix)),"expired journal retained");
            require(Files.exists(other),"unrelated file deleted");
            denied(()->{TransferEngine.Receiver second=receiver(dest,new Log());second.close();return null;});
        }finally{close(r);}
        Path symlink=Files.createDirectory(base.resolve("symlink"));
        try{Files.createSymbolicLink(symlink.resolve(".neardrop-resume"),state);}catch(UnsupportedOperationException|IOException permission){System.out.println("Symlink regression skipped");return;}
        denied(()->{TransferEngine.Receiver second=receiver(symlink,new Log());second.close();return null;});
        System.out.println("Expired state removed; unrelated file retained; second listener and symlink rejected");
    }
    static void bench(Path base)throws Exception{
        List<TransferEngine.SendFile> files=new ArrayList<>();for(int i=0;i<3;i++){File f=file(base,"speed-"+i+".bin",20,71+i);files.add(new TransferEngine.SendFile(f,f.getName()));}
        for(int streams=1;streams<=3;streams++){
            Path dst=Files.createDirectory(base.resolve("bench-"+streams));Log l=new Log();TransferEngine.Receiver r=receiver(dst,l);long start=System.nanoTime();
            try{
                TransferEngine.sendBatch(r.pairing(),files,new Log(),new AtomicBoolean(),streams);waitUntil(()->l.completed.size()==files.size());double sec=(System.nanoTime()-start)/1e9;
                for(TransferEngine.SendFile f:files)same(f.file,l.completed.get(f.name));require(l.batches.get()==1&&l.accepts.get()==0,"benchmark not one approval");
                System.out.printf(Locale.US,"Host loopback only: %d stream(s), 60 MiB, %.2fs, %.1f MiB/s; SHA verified%n",streams,sec,60/sec);
            }finally{close(r);}
        }
    }
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("near03-v03-smoke-");
        try{restart(base,false);restart(base,true);batch(base);retention(base);bench(base);System.out.println("ALL V0.3 HOST TESTS PASSED");}
        finally{try(java.util.stream.Stream<Path> paths=Files.walk(base)){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
    }
}

