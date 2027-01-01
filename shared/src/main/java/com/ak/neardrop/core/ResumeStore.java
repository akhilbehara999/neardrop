package com.ak.neardrop.core;

import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.security.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.*;

/** Receiver-local durable chunk journal. No pairing credentials are persisted.
 * The caller must obtain fresh consent before loading any manifest. */
final class ResumeStore implements Closeable {
    private static final int MAGIC=0x4e445233;
    private static final long RETENTION=7L*24*60*60*1000;
    private static final int MAX_RECORDS=1024;
    private final File target, root;
    private final FileChannel lockChannel;
    private final FileLock lock;
    ResumeStore(File target)throws IOException {
        this.target=target.getCanonicalFile();root=new File(this.target,".neardrop-resume");Path path=root.toPath();
        if(!Files.exists(path,NOFOLLOW_LINKS)){
            try{Files.createDirectory(path);}catch(FileAlreadyExistsException ignored){}
            try{Files.setPosixFilePermissions(path,EnumSet.of(PosixFilePermission.OWNER_READ,PosixFilePermission.OWNER_WRITE,PosixFilePermission.OWNER_EXECUTE));}
            catch(UnsupportedOperationException ignored){}
        }
        if(!Files.isDirectory(path,NOFOLLOW_LINKS)||Files.isSymbolicLink(path))throw new IOException("Unsafe resume directory");
        FileChannel ch=FileChannel.open(child(".lock"),CREATE,WRITE,NOFOLLOW_LINKS);FileLock lk=null;
        try{lk=ch.tryLock();if(lk==null)throw new IOException("Receive folder is already in use");}
        catch(OverlappingFileLockException e){try{ch.close();}catch(IOException ignored){}throw new IOException("Receive folder is already in use",e);}
        catch(IOException|RuntimeException e){try{ch.close();}catch(IOException ignored){}throw e;}
        lockChannel=ch;lock=lk;
        try{prune();}catch(IOException|RuntimeException e){try{close();}catch(IOException ignored){}throw e;}
    }
    private Path child(String name)throws IOException {
        Path p=root.toPath().resolve(name);
        if(!p.normalize().getParent().equals(root.toPath())||Files.isSymbolicLink(p))throw new IOException("Unsafe resume file");
        return p;
    }
    private void prune()throws IOException{
        long cutoff=System.currentTimeMillis()-RETENTION;
        try(DirectoryStream<Path> stream=Files.newDirectoryStream(root.toPath())){
            for(Path p:stream){
                String n=p.getFileName().toString();
                if(!n.matches("[0-9a-f]{64}\\.(meta|meta\\.tmp|part|chunks)"))continue;
                if(Files.isRegularFile(p,NOFOLLOW_LINKS)&&Files.getLastModifiedTime(p,NOFOLLOW_LINKS).toMillis()<cutoff){
                    Path meta=child(n.substring(0,64)+".meta");
                    if(!Files.exists(meta,NOFOLLOW_LINKS)||Files.getLastModifiedTime(meta,NOFOLLOW_LINKS).toMillis()<cutoff)Files.deleteIfExists(p);
                }
            }
        }
    }
    // Bound the receipt cache without discarding incomplete transfers. Only
    // metadata with a planned destination and no partial data can be evicted.
    private final LinkedHashSet<Path> receipts=new LinkedHashSet<>();
    private int recordCount=-1;
    private synchronized void makeRoom()throws IOException{
        if(recordCount<0){
            int count=0;
            try(DirectoryStream<Path> stream=Files.newDirectoryStream(root.toPath(),"*.meta")){
                for(Path p:stream){
                    String name=p.getFileName().toString();
                    if(name.length()!=69||!Pairing.hex64(name.substring(0,64))||!Files.isRegularFile(p,NOFOLLOW_LINKS))continue;
                    count++;
                    String id=name.substring(0,64);
                    if(Files.exists(child(id+".part"),NOFOLLOW_LINKS)||Files.exists(child(id+".chunks"),NOFOLLOW_LINKS))continue;
                    try(DataInputStream in=new DataInputStream(Files.newInputStream(p,READ,NOFOLLOW_LINKS))){
                        if(in.readInt()!=MAGIC)continue;
                        in.readUTF();in.readLong();in.readInt();in.readFully(new byte[32]);
                        if(!in.readUTF().isEmpty()&&in.read()==-1)receipts.add(p);
                    }catch(IOException ignored){}
                }
            }
            recordCount=count;
        }
        Iterator<Path> it=receipts.iterator();
        while(recordCount>=MAX_RECORDS&&it.hasNext()){
            Path p=it.next();it.remove();
            String id=p.getFileName().toString().substring(0,64);
            if(!Files.exists(child(id+".part"),NOFOLLOW_LINKS)&&!Files.exists(child(id+".chunks"),NOFOLLOW_LINKS)
                &&Files.deleteIfExists(p))recordCount--;
        }
        if(recordCount>=MAX_RECORDS)throw new IOException("Finish pending transfers to free resume storage");
    }
    long partialBytes(String id)throws IOException{
        Path part=child(id+".part");
        return Files.isRegularFile(part,NOFOLLOW_LINKS)?Files.size(part):0;
    }
    static final class State {
        final String id,name;final long size;final int chunk;final byte[] expected;final Path part,journal,meta;
        long verified;String planned="";File completed;
        State(String id,String name,long size,int chunk,byte[] expected,Path p,Path j,Path m) {
            this.id=id;this.name=name;this.size=size;this.chunk=chunk;this.expected=expected.clone();part=p;journal=j;meta=m;
        }
    }
    /** Trust only the exact local manifest and verify every persisted chunk. */
    synchronized State load(String id,String name,long size,int chunk,byte[] expected)throws IOException{
        if(!Pairing.hex64(id))throw new IOException("Invalid manifest");
        State s=new State(id,name,size,chunk,expected,child(id+".part"),child(id+".chunks"),child(id+".meta"));
        boolean existing=false;
        if(Files.isRegularFile(s.meta,NOFOLLOW_LINKS)){
            try(DataInputStream in=new DataInputStream(Files.newInputStream(s.meta,READ,NOFOLLOW_LINKS))){
                byte[] h=new byte[32];int magic=in.readInt();String n=in.readUTF();long t=in.readLong();int c=in.readInt();in.readFully(h);String planned=in.readUTF();
                existing=magic==MAGIC&&name.equals(n)&&size==t&&chunk==c&&MessageDigest.isEqual(h,expected)&&in.read()==-1;
                if(existing&&!planned.isEmpty())s.planned=TransferPaths.relative(planned);
            }catch(IOException|RuntimeException ignored){existing=false;}
        }
        if(!existing){
            if(Files.exists(s.meta,NOFOLLOW_LINKS))reset(s);makeRoom();
            Files.deleteIfExists(s.part);Files.deleteIfExists(s.journal);writeMeta(s);recordCount++;return s;
        }
        // A recorded destination is never trusted by name alone.
        if(!s.planned.isEmpty()){
            File f=TransferPaths.destination(target,s.planned,false);
            if(!Files.exists(s.part,NOFOLLOW_LINKS)&&Files.isRegularFile(f.toPath(),NOFOLLOW_LINKS)&&f.length()==size&&MessageDigest.isEqual(TransferEngine.fileHash(f,null),expected)){
                s.completed=f;s.verified=size;Files.deleteIfExists(s.journal);touch(s);return s;
            }
            receipts.remove(s.meta);s.planned="";writeMeta(s);
        }
        verifyPrefix(s);touch(s);return s;
    }
    private void verifyPrefix(State s)throws IOException {
        long verified=0,validRecords=0;
        byte[] b=new byte[Math.min(s.chunk,4*1024*1024)],actual=new byte[32];
        try(RandomAccessFile f=open(s.part);RandomAccessFile hashes=open(s.journal)){
            long records=Math.min(hashes.length()/32,ChunkPlan.count(s.size,s.chunk));
            while(validRecords<records&&verified<s.size){
                int n=ChunkPlan.length(s.size,s.chunk,verified);
                if(n<=0||f.length()<verified+n)break;
                f.readFully(b,0,n);hashes.readFully(actual);MessageDigest md=TransferEngine.digest();md.update(b,0,n);
                if(!MessageDigest.isEqual(md.digest(),actual))break;
                verified+=n;validRecords++;
            }
            if(f.length()!=verified){f.setLength(verified);f.getFD().sync();}
            if(hashes.length()!=validRecords*32){hashes.setLength(validRecords*32);hashes.getFD().sync();}
        }
        s.verified=verified;
    }
    RandomAccessFile open(Path p)throws IOException {
        if(Files.exists(p,NOFOLLOW_LINKS)&&!Files.isRegularFile(p,NOFOLLOW_LINKS))throw new IOException("Unsafe resume file");
        return new RandomAccessFile(p.toFile(),"rw");
    }
    void commit(State s,RandomAccessFile data,RandomAccessFile hashes,ByteArrayOutputStream pending)throws IOException{
        // Data reaches stable storage before its journal record.
        if(pending.size()==0)return;
        data.getFD().sync();
        byte[] records=pending.toByteArray();
        pending.reset();
        hashes.write(records);
        hashes.getFD().sync();
        touch(s);
    }
    private void touch(State s)throws IOException{
        Files.setLastModifiedTime(s.meta,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
    }
    private void writeMeta(State s)throws IOException{
        Path tmp=child(s.id+".meta.tmp");Files.deleteIfExists(tmp);
        try(FileChannel channel=FileChannel.open(tmp,CREATE_NEW,WRITE,NOFOLLOW_LINKS);DataOutputStream out=new DataOutputStream(Channels.newOutputStream(channel))){
            out.writeInt(MAGIC);out.writeUTF(s.name);out.writeLong(s.size);out.writeInt(s.chunk);out.write(s.expected);out.writeUTF(s.planned);out.flush();channel.force(true);
        }
        try{Files.move(tmp,s.meta,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        catch(AtomicMoveNotSupportedException e){Files.deleteIfExists(tmp);throw new IOException("Receive storage does not support atomic resume metadata",e);}
    }
    void planned(State s,File destination)throws IOException{s.planned=TransferPaths.relativeTo(target,destination);writeMeta(s);}
    synchronized void finished(State s,File destination)throws IOException{s.completed=destination;s.verified=s.size;Files.deleteIfExists(s.journal);touch(s);receipts.add(s.meta);}
    synchronized void reset(State s)throws IOException{receipts.remove(s.meta);if(Files.deleteIfExists(s.meta)&&recordCount>0)recordCount--;Files.deleteIfExists(s.part);Files.deleteIfExists(s.journal);}
    @Override public void close()throws IOException{try{lock.release();}finally{lockChannel.close();}}
}

