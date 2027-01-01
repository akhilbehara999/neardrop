package com.ak.neardrop.core;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;

/** Platform is responsible for selecting an app-private directory, never a shared/receive folder. */
final class PrivateState {
    private PrivateState(){}
    static Path secureDirectory(File file)throws IOException{
        if(file==null)throw new IllegalArgumentException("Private state directory required");
        Path dir=file.toPath().toAbsolutePath().normalize();
        Files.createDirectories(dir);
        if(Files.isSymbolicLink(dir)||!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Invalid private state directory");
        try{Files.setPosixFilePermissions(dir,EnumSet.of(PosixFilePermission.OWNER_READ,PosixFilePermission.OWNER_WRITE,PosixFilePermission.OWNER_EXECUTE));}
        catch(UnsupportedOperationException ignored){} // Windows uses the user's private LOCALAPPDATA ACL.
        return dir;
    }
    static void restrictFile(Path file)throws IOException{
        if(Files.isSymbolicLink(file))throw new IOException("Invalid state file");
        try{Files.setPosixFilePermissions(file,EnumSet.of(PosixFilePermission.OWNER_READ,PosixFilePermission.OWNER_WRITE));}
        catch(UnsupportedOperationException ignored){}
    }
    static void requireRegular(Path file,long max)throws IOException{
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>max)
            throw new IOException("Invalid or oversized state file");
    }
    interface Writer{void write(OutputStream out)throws IOException;}
    static void write(Path path,Writer writer)throws IOException{
        if(Files.isSymbolicLink(path))throw new IOException("Refusing to overwrite linked state file");
        Path tmp=Files.createTempFile(path.getParent(),".nd-state-",".tmp");
        try{
            restrictFile(tmp);
            try(FileOutputStream out=new FileOutputStream(tmp.toFile())){writer.write(out);out.flush();out.getFD().sync();}
            try{Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
}
