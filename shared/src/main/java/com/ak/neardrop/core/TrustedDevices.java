package com.ak.neardrop.core;

import java.io.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.util.*;

/** Saved receiver identities, not transfer capabilities or automatic approvals.
 * Only successful Discovery.VerifiedConnection objects can populate the store.
 * Exact full pins and no name/IP-based trust; revoking takes effect on next connection.
 */
public final class TrustedDevices {
    private static final int MAGIC=0x4e445431; // NDT1
    private static final int MAX_DEVICES=64,MAX_BYTES=64*1024;
    public static final class Entry{
        public final String name,fingerprint;
        public final long verifiedAt;
        private Entry(String name,String fp,long at){this.name=name;this.fingerprint=fp;this.verifiedAt=at;}
    }
    private final Path path,lockPath;
    private List<Entry> entries;
    public TrustedDevices(File privateStateDir)throws IOException{
        Path dir=PrivateState.secureDirectory(privateStateDir);
        path=dir.resolve("trusted-devices-v1.bin");lockPath=dir.resolve("trusted-devices-v1.lock");
        entries=read();
    }
    public synchronized List<Entry> list(){return Collections.unmodifiableList(new ArrayList<>(entries));}
    public synchronized boolean matches(Discovery.Nearby nearby){
        if(nearby==null)return false;
        // Re-read to honor revocations even if another store/process was used.
        try{entries=read();}catch(IOException e){entries=Collections.emptyList();return false;}
        for(Entry e:entries)if(e.fingerprint.equals(nearby.fingerprint))return true;
        return false;
    }
    public void rememberVerified(Discovery.VerifiedConnection verified)throws IOException{
        Objects.requireNonNull(verified);
        change(current->{
            Iterator<Entry> i=current.iterator();while(i.hasNext())if(i.next().fingerprint.equals(verified.fingerprint))i.remove();
            if(current.size()>=MAX_DEVICES)throw new IOException("Trusted device list is full; forget a device first");
            current.add(0,new Entry(verified.name,verified.fingerprint,System.currentTimeMillis()));
        });
    }
    public void forget(String fingerprint)throws IOException{
        if(!Pairing.hex64(fingerprint))throw new IllegalArgumentException("Invalid fingerprint");
        String fp=fingerprint.toLowerCase(Locale.ROOT);
        change(current->{Iterator<Entry> i=current.iterator();while(i.hasNext())if(i.next().fingerprint.equals(fp))i.remove();});
    }
    private interface Mutation{void mutate(List<Entry> entries)throws IOException;}
    private synchronized void change(Mutation mutation)throws IOException{
        // Class lock prevents overlapping FileLocks within one process; file lock
        // handles a concurrent app instance sharing the same app-private storage.
        synchronized(TrustedDevices.class){
            if(Files.isSymbolicLink(lockPath))throw new IOException("Invalid trust lock");
            try(FileChannel channel=FileChannel.open(lockPath,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
                FileLock lock=channel.lock()){
                PrivateState.restrictFile(lockPath);
                List<Entry> current=read();
                mutation.mutate(current);
                PrivateState.write(path,stream->{
                    DataOutputStream out=new DataOutputStream(stream);
                    out.writeInt(MAGIC);out.writeInt(current.size());
                    for(Entry e:current){out.writeUTF(e.name);out.writeUTF(e.fingerprint);out.writeLong(e.verifiedAt);}
                    out.flush();
                });
                entries=current;
            }
        }
    }
    private List<Entry> read()throws IOException{
        ArrayList<Entry> result=new ArrayList<>();
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS))return result;
        PrivateState.requireRegular(path,MAX_BYTES);
        PrivateState.restrictFile(path);
        try(DataInputStream in=new DataInputStream(Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS))){
            if(in.readInt()!=MAGIC)throw new IOException("Unknown trusted device store");
            int count=in.readInt();if(count<0||count>MAX_DEVICES)throw new IOException("Invalid trusted device count");
            HashSet<String> seen=new HashSet<>();
            for(int i=0;i<count;i++){
                String name=in.readUTF(),fp=in.readUTF();long at=in.readLong();
                if(name.isEmpty()||name.codePointCount(0,name.length())>32||!fp.matches("[0-9a-f]{64}")||
                        !seen.add(fp)||at<=0||!name.codePoints().allMatch(c->Character.isLetterOrDigit(c)||c==' '||c=='-'||c=='_'||c=='.'))
                    throw new IOException("Invalid saved trusted device");
                result.add(new Entry(name,fp,at));
            }
            if(in.read()!=-1)throw new IOException("Invalid trailing trust store data");
        }
        return result;
    }
}
