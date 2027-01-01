package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.*;

public final class V04TransferSmoke {
    static void require(boolean b,String m){if(!b)throw new AssertionError(m);}
    static final int MB=1024*1024;
    static class Log implements TransferEngine.Listener {
        AtomicInteger batches=new AtomicInteger(),duplicates=new AtomicInteger(),skips=new AtomicInteger();
        volatile TransferEngine.DuplicatePolicy policy=TransferEngine.DuplicatePolicy.RENAME;
        volatile boolean allow=true;volatile List<TransferEngine.Offer> offers;
        final Map<String,Long> first=Collections.synchronizedMap(new HashMap<>());
        public boolean accept(String n,long b){return allow;}
        public boolean acceptBatch(List<TransferEngine.Offer> o){offers=o;batches.incrementAndGet();return allow;}
        public TransferEngine.DuplicatePolicy duplicate(TransferEngine.Offer o,File f){require(batches.get()>0,"duplicate prompt before consent");duplicates.incrementAndGet();return policy;}
        public void progress(String n,long d,long t){first.putIfAbsent(n,d);}
        public void completed(String n,File f){}
        public void skipped(String n,long b){skips.incrementAndGet();}
        public void status(String s){}
    }
    interface Checked{void run()throws Exception;}
    static void expect(Checked code)throws Exception {boolean denied=false;try{code.run();}catch(IOException|IllegalArgumentException expected){denied=true;}require(denied,"expected rejection");}
    static TransferEngine.Receiver receive(Path p,Log l)throws Exception{return TransferEngine.listen(InetAddress.getLoopbackAddress(),p.toFile(),l);}
    static void close(TransferEngine.Receiver r)throws Exception{r.close();require(r.awaitClosed(5000),"close");}
    static void send(TransferEngine.Receiver r,List<TransferEngine.SendFile> files,Log l)throws Exception{TransferEngine.sendAdaptiveBatch(r.pairing(),files,l,new AtomicBoolean(),3);}
    static void same(Path a,Path b)throws IOException{require(Arrays.equals(Files.readAllBytes(a),Files.readAllBytes(b)),"different files: "+b);}
    static Path write(Path p,int seed,int bytes)throws IOException{Files.createDirectories(p.getParent());byte[] b=new byte[bytes];new Random(seed).nextBytes(b);return Files.write(p,b);}
    static void safety(Path base)throws Exception{
        Path file=write(base.resolve("input.txt"),1,10);
        for(String name:new String[]{"../evil","a/../evil","a//b","/a","a/","a\\b","C:/foo","CON.txt","root/LPT².log","a/hidden.",".private/file","a/evil\u202ename"}){
            expect(()->new TransferEngine.SendFile(file.toFile(),name));
        }
        Path folder=Files.createDirectory(base.resolve("linked"));
        Files.createSymbolicLink(folder.resolve("link.txt"),file);
        expect(()->TransferEngine.folder(folder.toFile()));
        Path dest=Files.createDirectory(base.resolve("unsafe-dest")),outside=Files.createDirectory(base.resolve("outside"));
        Files.createSymbolicLink(dest.resolve("escape"),outside);
        Log l=new Log();TransferEngine.Receiver r=receive(dest,l);
        try{
            expect(()->send(r,Collections.singletonList(new TransferEngine.SendFile(file.toFile(),"escape/evil.txt")),new Log()));
            require(!Files.exists(outside.resolve("evil.txt")),"escaped root");
            expect(()->send(r,Arrays.asList(new TransferEngine.SendFile(file.toFile(),"folder"),new TransferEngine.SendFile(file.toFile(),"FOLDER/file.txt")),new Log()));
            expect(()->send(r,Arrays.asList(new TransferEngine.SendFile(file.toFile(),"a.txt"),new TransferEngine.SendFile(file.toFile(),"A.txt")),new Log()));
            // Wire v1 must still reject nested paths.
            Pairing p=r.pairing();try(SSLSocket s=(SSLSocket)TlsIdentity.pinnedClient(p.fingerprint).getSocketFactory().createSocket(p.host,p.port)){
                s.setSoTimeout(5000);TlsIdentity.tlsOnly(s);s.startHandshake();
                DataInputStream in=new DataInputStream(s.getInputStream());DataOutputStream out=new DataOutputStream(s.getOutputStream());
                out.writeUTF("NEARDROP-BATCH-1");out.writeUTF(p.token);out.writeInt(1);
                out.writeUTF("folder/f.txt");out.writeLong(10);out.write(TransferEngine.fileHash(file.toFile(),null));out.writeInt(ChunkPlan.size(10));out.flush();
                require(in.readUnsignedByte()==0,"legacy accepted nested manifest");
            }
        }finally{close(r);}
        System.out.println("Path controls passed: traversal/absolute/reserved names, symlink source and receiver, prefix/case collisions, legacy path spoofing");
    }
    static void folders(Path base)throws Exception{
        Path b=write(base.resolve("Photos/2026/a.jpg"),1,10000),c=write(base.resolve("Photos/2027/a.jpg"),2,10000),d=write(base.resolve("Photos/z.txt"),3,0);
        List<TransferEngine.SendFile> files=TransferEngine.folder(base.resolve("Photos").toFile());
        require(files.size()==3&&files.get(0).name.equals("Photos/2026/a.jpg"),"folder expansion");
        Path dest=Files.createDirectory(base.resolve("folder-dest"));Log l=new Log();TransferEngine.Receiver r=receive(dest,l);
        try{send(r,files,new Log());same(b,dest.resolve("Photos/2026/a.jpg"));same(c,dest.resolve("Photos/2027/a.jpg"));same(d,dest.resolve("Photos/z.txt"));require(l.batches.get()==1,"manifest approved once");}
        finally{close(r);}
        r=receive(dest,new Log());try{Log send=new Log();send(r,files,send);require(send.first.get("Photos/2026/a.jpg")==Files.size(b),"nested receipt not reusable");}finally{close(r);}
        System.out.println("Nested files, duplicate basenames in separate directories, zero bytes and nested idempotent receipt verified");
    }
    static void duplicates(Path base)throws Exception{
        Path src=write(base.resolve("different.txt"),3,4000),dest=Files.createDirectory(base.resolve("duplicate-dest")),existing=write(dest.resolve("data.txt"),1,2000);
        List<TransferEngine.SendFile> files=Collections.singletonList(new TransferEngine.SendFile(src.toFile(),"data.txt"));
        Log l=new Log(),sent=new Log();TransferEngine.Receiver r=receive(dest,l);
        try{
            l.allow=false;TransferEngine.Receiver first=r;expect(()->send(first,files,new Log()));require(l.duplicates.get()==0,"prompt before consent");
            l.allow=true;l.policy=TransferEngine.DuplicatePolicy.SKIP;send(r,files,sent);require(sent.skips.get()==1&&Files.size(existing)==2000,"skip changed data");
            l.policy=TransferEngine.DuplicatePolicy.RENAME;send(r,files,sent);same(src,dest.resolve("data (1).txt"));require(Files.size(existing)==2000,"rename replaced");
        }finally{close(r);}
        Path src2=write(base.resolve("newer.txt"),4,3500);List<TransferEngine.SendFile> replace=Collections.singletonList(new TransferEngine.SendFile(src2.toFile(),"data.txt"));
        l=new Log();l.policy=TransferEngine.DuplicatePolicy.REPLACE;r=receive(dest,l);
        try{send(r,replace,new Log());same(src2,existing);require(l.duplicates.get()==1,"replace was not explicitly prompted");}
        finally{close(r);}
        Path extra=write(dest.resolve("already.txt"),5,1024);
        l=new Log();r=receive(dest,l);
        try{send(r,Collections.singletonList(new TransferEngine.SendFile(extra.toFile(),"already.txt")),new Log());require(l.duplicates.get()==0,"identical bytes prompted conflict");}
        finally{close(r);}
        System.out.println("Duplicate consent, skip, rename, replace, SHA-verified reuse passed");
    }
    static void resume(Path base)throws Exception{
        Path p=write(base.resolve("resume-source.txt"),7,10*MB),dest=Files.createDirectory(base.resolve("resume-dest"));
        List<TransferEngine.SendFile> files=Collections.singletonList(new TransferEngine.SendFile(p.toFile(),"project/folder/big.txt"));
        TransferEngine.Receiver r=receive(dest,new Log());AtomicBoolean cancel=new AtomicBoolean();TransferEngine.Receiver rr=r;
        try{expect(()->TransferEngine.sendAdaptiveBatch(rr.pairing(),files,new Log(){public void progress(String n,long d,long t){if(d>=5L*MB&&d<t)cancel.set(true);}},cancel,2));}
        finally{close(r);}
        require(!Files.exists(dest.resolve("project/folder/big.txt")),"partial output exposed");
        Log resumed=new Log();r=receive(dest,new Log());try{send(r,files,resumed);same(p,dest.resolve("project/folder/big.txt"));require(resumed.first.get("project/folder/big.txt")>0,"not resumed");}finally{close(r);}
        System.out.println("Interrupted nested adaptive transfer resumed at verified offset "+resumed.first.get("project/folder/big.txt"));
    }
    static void tuningAndMany(Path base)throws Exception {
        AdaptiveTransfer a=new AdaptiveTransfer(3,128L*MB);
        a.observeWrite(512*1024,1_000_000);require(a.window()==AdaptiveTransfer.MAX_WINDOW,"fast write window");
        AdaptiveTransfer slow=new AdaptiveTransfer(3,128L*MB);slow.observeWrite(256*1024,500_000_000);require(slow.window()==AdaptiveTransfer.MIN_WINDOW,"slow write window");
        a.observeWave(16L*MB,1_000_000_000L,1);require(a.streams()==2,"growth");
        a.observeWave(32L*MB,1_000_000_000L,2);require(a.streams()==3,"second growth");
        a.observeWave(32L*MB,10_000_000_000L,3);require(a.streams()==2,"shrink");
        AdaptiveTransfer memory=new AdaptiveTransfer(3,8L*MB);memory.observeWave(64L*MB,1_000_000_000L,1);require(memory.streams()==1,"memory cap");
        Path src=write(base.resolve("multi.txt"),10,32000),d1=Files.createDirectory(base.resolve("multi1")),d2=Files.createDirectory(base.resolve("multi2")),d3=Files.createDirectory(base.resolve("multi3"));
        Log denied=new Log();denied.allow=false;
        TransferEngine.Receiver r1=receive(d1,new Log()),r2=receive(d2,denied),r3=receive(d3,new Log());
        try{
            List<TransferEngine.RecipientResult> results=TransferEngine.sendToMany(Arrays.asList(r1.pairing(),r2.pairing(),r3.pairing()),Collections.singletonList(new TransferEngine.SendFile(src.toFile(),"multi.txt")),new Log(),new AtomicBoolean(),3);
            require(results.get(0).success&&!results.get(1).success&&results.get(2).success,"one-to-many results");
            same(src,d1.resolve("multi.txt"));same(src,d3.resolve("multi.txt"));require(!Files.exists(d2.resolve("multi.txt")),"denied recipient received");
        }finally{close(r1);close(r2);close(r3);}
        System.out.println("Adaptive bounded write/concurrency policy exercised; one-to-many independent consent and continuation verified");
    }
    public static void main(String[] args)throws Exception{Path b=Files.createTempDirectory("near-v04-transfer-");
        try{safety(b);folders(b);duplicates(b);resume(b);tuningAndMany(b);System.out.println("ALL V0.4 TRANSFER SMOKE TESTS PASSED");}
        finally{try(java.util.stream.Stream<Path>s=Files.walk(b)){s.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
    }
}
