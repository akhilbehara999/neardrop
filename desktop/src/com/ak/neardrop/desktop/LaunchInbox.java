package com.ak.neardrop.desktop;

import java.awt.Frame;
import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.JFrame;
import javax.swing.Timer;

/**
 * Single-instance, same-user Explorer handoff. No listener/socket, credentials,
 * automatic send, remote requests, execution of selected files, or shell parsing.
 * Queued requests survive restart; only the active UI modifies its transfer state.
 */
final class LaunchInbox implements AutoCloseable {
    private static final int MAGIC = 0x4e445348, MAX_ARGS = 32, MAX_PATH_BYTES = 8192,
            MAX_REQUEST_BYTES = 65536, MAX_REQUESTS = 64;
    private static final String REQUEST_SUFFIX = ".nearshare";
    // On POSIX, opening and closing another descriptor for the same locked inode
    // can release this JVM's existing locks. Avoid duplicate instance descriptors.
    private static final Set<Path> JVM_OWNED = new HashSet<>();
    private final Path directory;
    private final FileChannel channel;
    private final FileLock instanceLock;
    private Timer timer;
    private boolean closed;
    private Thread shutdownHook;
    private LaunchInbox(Path root, FileChannel channel, FileLock lock) {
        directory=root;this.channel=channel;instanceLock=lock;
    }
    static LaunchInbox start(String[] args) throws IOException {
        String appData = System.getenv("LOCALAPPDATA");
        Path root = appData != null && !appData.isBlank()
                ? Paths.get(appData,"NearDrop")
                : Paths.get(System.getProperty("user.home"),".neardrop");
        return start(root,args);
    }
    static synchronized LaunchInbox start(Path root,String[] args) throws IOException {
        Objects.requireNonNull(root);Objects.requireNonNull(args);
        List<Path> paths = parse(args);
        Path base = root.toAbsolutePath().normalize();
        privateDirectory(base);
        Path inbox = base.resolve("launch-inbox");
        privateDirectory(inbox);
        if(JVM_OWNED.contains(base)){
            LaunchInbox secondary=new LaunchInbox(inbox,null,null);
            secondary.enqueue(paths);
            return secondary;
        }
        FileChannel fc = openLock(base.resolve("instance.lock"));
        FileLock held = null;
        try {
            held=tryLock(fc);
            LaunchInbox result = new LaunchInbox(inbox,fc,held);
            // An empty secondary request simply activates the current window.
            if(held==null || !paths.isEmpty()) result.enqueue(paths);
            if(held==null){fc.close();return result;}
            result.shutdownHook = new Thread(() -> { try { result.close(); } catch(IOException ignored){} }, "neardrop-instance-release");
            Runtime.getRuntime().addShutdownHook(result.shutdownHook);
            JVM_OWNED.add(base);
            return result;
        } catch(IOException|RuntimeException e) {
            if(held!=null&&held.isValid())held.release();
            fc.close();
            throw e;
        }
    }
    boolean isPrimary(){return instanceLock!=null;}
    private static List<Path> parse(String[] args) throws IOException {
        if(args.length==0)return List.of();
        if(args.length<2 || args.length>MAX_ARGS+1 || !args[0].equals("--share"))
            throw new IOException("NearDrop accepts only --share followed by explicitly selected local paths.");
        List<Path> paths=new ArrayList<>();
        for(int i=1;i<args.length;i++){
            String raw=args[i];Path p=validPath(raw);
            if(p==null)throw new IOException("Selected path is unavailable or is not a local file/folder.");
            if(!paths.contains(p))paths.add(p);
        }
        return paths;
    }
    private static Path validPath(String raw) {
        if(raw==null||raw.isBlank()||raw.getBytes(StandardCharsets.UTF_8).length>MAX_PATH_BYTES
                ||raw.startsWith("\\\\")||raw.startsWith("//"))return null;
        try {
            Path p=Paths.get(raw);
            if(!p.isAbsolute())return null;
            p=p.normalize();
            if(Files.isSymbolicLink(p)||!Files.isReadable(p))return null;
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)&&!Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS))return null;
            return p;
        }catch(InvalidPathException|SecurityException e){return null;}
    }
    private static void privateDirectory(Path path) throws IOException {
        Files.createDirectories(path);
        if(!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(path))
            throw new IOException("NearDrop local state is not a safe directory.");
        try{Files.setPosixFilePermissions(path,EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,PosixFilePermission.OWNER_EXECUTE));}
        catch(UnsupportedOperationException ignored){/* Inherit the current Windows user's profile ACL. */}
    }
    private static void privateFile(Path path) throws IOException {
        try{Files.setPosixFilePermissions(path,EnumSet.of(PosixFilePermission.OWNER_READ,PosixFilePermission.OWNER_WRITE));}
        catch(UnsupportedOperationException ignored){}
    }
    private static FileChannel openLock(Path path) throws IOException {
        FileChannel fc=FileChannel.open(path,StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
        try{privateFile(path);return fc;}catch(IOException e){fc.close();throw e;}
    }
    private static FileLock tryLock(FileChannel fc) throws IOException {
        try{return fc.tryLock(0,1,false);}catch(OverlappingFileLockException e){return null;}
    }
    private FileLock waitForQueue(FileChannel fc) throws IOException {
        long deadline=System.nanoTime()+2_000_000_000L;
        do {
            FileLock lock=tryLock(fc);if(lock!=null)return lock;
            try{Thread.sleep(20);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("NearDrop request interrupted",e);}
        }while(System.nanoTime()<deadline);
        throw new IOException("NearDrop is busy accepting another selected file. Please try again.");
    }
    private byte[] encode(List<Path> paths) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(MAGIC);out.writeInt(paths.size());
            for(Path p:paths){
                byte[] value=p.toString().getBytes(StandardCharsets.UTF_8);
                if(value.length>MAX_PATH_BYTES)throw new IOException("Selected path is too long.");
                out.writeInt(value.length);out.write(value);
            }
        }
        if(bytes.size()>MAX_REQUEST_BYTES)throw new IOException("Too many selected paths.");
        return bytes.toByteArray();
    }
    private void enqueue(List<Path> paths) throws IOException {
        byte[] data=encode(paths);
        try(FileChannel q=openLock(directory.resolve("queue.lock"));FileLock guard=waitForQueue(q)){
            int count=0;
            try(DirectoryStream<Path> batch=Files.newDirectoryStream(directory,"*"+REQUEST_SUFFIX)){
                for(Path ignored:batch)if(++count>=MAX_REQUESTS)throw new IOException("NearDrop's local share queue is full. Open NearDrop before trying again.");
            }
            Path temp=Files.createTempFile(directory,"request-",".tmp");
            try{
                privateFile(temp);
                try(FileOutputStream stream=new FileOutputStream(temp.toFile())){
                    stream.write(data);stream.getFD().sync();
                }
                Path dest=directory.resolve(UUID.randomUUID()+REQUEST_SUFFIX);
                try{Files.move(temp,dest,StandardCopyOption.ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException e){Files.move(temp,dest);}
            }finally{Files.deleteIfExists(temp);}
        }
    }
    private static List<File> decode(Path request) throws IOException {
        if(!Files.isRegularFile(request,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(request))throw new IOException("Not a local request");
        byte[] data;
        try(InputStream in=Files.newInputStream(request,LinkOption.NOFOLLOW_LINKS)){data=in.readNBytes(MAX_REQUEST_BYTES+1);}
        if(data.length>MAX_REQUEST_BYTES)throw new IOException("Request exceeds limit");
        List<File> selected=new ArrayList<>();
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
            if(in.readInt()!=MAGIC)throw new IOException("Invalid magic");
            int n=in.readInt();if(n<0||n>MAX_ARGS)throw new IOException("Invalid count");
            for(int i=0;i<n;i++){
                int len=in.readInt();if(len<=0||len>MAX_PATH_BYTES||len>in.available())throw new IOException("Invalid path length");
                byte[] encoded=in.readNBytes(len);
                String raw=new String(encoded,StandardCharsets.UTF_8);
                if(!Arrays.equals(encoded,raw.getBytes(StandardCharsets.UTF_8)))throw new IOException("Invalid UTF-8");
                Path p=validPath(raw);if(p!=null&&!selected.contains(p.toFile()))selected.add(p.toFile());
            }
            if(in.available()!=0)throw new IOException("Trailing request bytes");
        }
        return selected;
    }
    /** Only the owning UI calls this. Keep at most one request per poll. */
    void drain(Consumer<List<File>> stage) throws IOException {
        if(!isPrimary()||closed)return;
        try(FileChannel q=openLock(directory.resolve("queue.lock"))){
            try(FileLock guard=tryLock(q)){
                if(guard==null)return;
                try(DirectoryStream<Path> batch=Files.newDirectoryStream(directory,"*"+REQUEST_SUFFIX)){
                    for(Path request:batch){
                        if(!Files.isRegularFile(request,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(request)){
                            if(Files.isSymbolicLink(request))Files.deleteIfExists(request);
                            continue;
                        }
                        List<File> paths;
                        try{paths=decode(request);}
                        catch(IOException malformed){Files.deleteIfExists(request);continue;}
                        // Allow UI staging to persist first; leave a valid request if consumer throws.
                        stage.accept(Collections.unmodifiableList(paths));
                        Files.deleteIfExists(request);
                        return;
                    }
                }
            }
        }
    }
    /** Attach on the Swing EDT after loading app state. */
    void attach(JFrame frame,Consumer<List<File>> stage,BooleanSupplier ready) {
        if(!isPrimary()||closed)throw new IllegalStateException("No primary instance");
        if(timer!=null)throw new IllegalStateException("Already attached");
        timer=new Timer(650,e->{
            if(!ready.getAsBoolean())return;
            try {
                drain(files->{
                    if(frame!=null){frame.setState(Frame.NORMAL);frame.toFront();frame.requestFocus();}
                    if(!files.isEmpty())stage.accept(files);
                });
            } catch(IOException blocked) {
                // Transient queue access errors retry without inventing or sending data.
            }
        });
        timer.setInitialDelay(0);timer.start();
    }
    @Override public synchronized void close() throws IOException {
        if(closed)return;closed=true;if(timer!=null)timer.stop();
        synchronized(LaunchInbox.class){
            try{if(instanceLock!=null&&instanceLock.isValid())instanceLock.release();}
            finally{
                try{if(channel!=null)channel.close();}
                finally{if(instanceLock!=null)JVM_OWNED.remove(directory.getParent());}
            }
        }
        if(shutdownHook!=null&&Thread.currentThread()!=shutdownHook){
            try{Runtime.getRuntime().removeShutdownHook(shutdownHook);}catch(IllegalStateException ignored){}
        }
    }
}
