package com.ak.neardrop.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Portable relative paths. Never accept absolute paths or follow any link in
 * the receive subtree. No archive extraction or arbitrary path decoding. */
final class TransferPaths {
    static final int MAX_DEPTH=16,MAX_PATH=1024,MAX_NODES=1000;
    private TransferPaths(){}
    static String relative(String name) {
        if(name==null||name.length()>MAX_PATH)throw new IllegalArgumentException("Unsafe relative path");
        String[] components=name.split("/",-1);
        if(components.length>MAX_DEPTH)throw new IllegalArgumentException("Folder nesting exceeds "+MAX_DEPTH);
        for(String c:components)TransferEngine.safeName(c);
        return name;
    }
    static String key(String name) {
        return java.text.Normalizer.normalize(name,java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }
    static void addUnique(Set<String> paths,String name) {
        String k=key(name);
        for(String previous:paths)
            if(previous.equals(k)||previous.startsWith(k+"/")||k.startsWith(previous+"/"))
                throw new IllegalArgumentException("Conflicting display paths");
        paths.add(k);
    }
    static boolean regular(File f) {
        return Files.isRegularFile(f.toPath(),NOFOLLOW_LINKS)&&!Files.isSymbolicLink(f.toPath());
    }
    /** Verify all existing components are actual directories, not symlinks or
     * redirected real paths (including Windows junctions). Create only after consent. */
    static File destination(File root,String name,boolean create)throws IOException {
        relative(name);
        Path base=root.toPath().toAbsolutePath().normalize();
        if(!Files.isDirectory(base,NOFOLLOW_LINKS)||Files.isSymbolicLink(base)||!base.toRealPath().equals(base))
            throw new IOException("Unsafe receive root");
        Path parent=base;String[] parts=name.split("/");
        for(int i=0;i<parts.length-1;i++){
            parent=parent.resolve(parts[i]);
            if(!Files.exists(parent,NOFOLLOW_LINKS)){
                if(!create)continue;
                try{Files.createDirectory(parent);}catch(FileAlreadyExistsException ignored){}
            }
            if(!Files.isDirectory(parent,NOFOLLOW_LINKS)||Files.isSymbolicLink(parent)||!parent.toRealPath().equals(parent))
                throw new IOException("Unsafe receive folder");
        }
        Path result=parent.resolve(parts[parts.length-1]);
        if(Files.isSymbolicLink(result))throw new IOException("Unsafe destination link");
        return result.toFile();
    }
    static String relativeTo(File root,File path)throws IOException {
        Path base=root.toPath().toAbsolutePath().normalize(),p=path.toPath().toAbsolutePath().normalize();
        if(!p.startsWith(base)||p.equals(base))throw new IOException("Destination outside receive root");
        return relative(base.relativize(p).toString().replace(File.separatorChar,'/'));
    }
    static List<TransferEngine.SendFile> folder(File input)throws IOException {
        Path root=input.toPath().toAbsolutePath().normalize();
        if(!Files.isDirectory(root,NOFOLLOW_LINKS)||Files.isSymbolicLink(root)||!root.toRealPath().equals(root))
            throw new IOException("Choose a real folder (not a link)");
        String prefix=relative(root.getFileName().toString());
        ArrayList<TransferEngine.SendFile> result=new ArrayList<>();
        Set<String> paths=new HashSet<>();final int[] nodes={0};
        Files.walkFileTree(root,EnumSet.noneOf(FileVisitOption.class),MAX_DEPTH,new SimpleFileVisitor<Path>(){
            private void count()throws IOException {if(++nodes[0]>MAX_NODES)throw new IOException("Folder too large");}
            @Override public FileVisitResult preVisitDirectory(Path path,java.nio.file.attribute.BasicFileAttributes attrs)throws IOException {
                count();
                if(attrs.isSymbolicLink()||!path.toRealPath().equals(path))throw new IOException("Linked folder not allowed");
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path path,java.nio.file.attribute.BasicFileAttributes attrs)throws IOException {
                count();
                if(!attrs.isRegularFile()||attrs.isSymbolicLink()||!path.toRealPath().equals(path))throw new IOException("Linked or unsupported file");
                if(result.size()>=100)throw new IOException("Folder exceeds 100 files");
                String name=relative(prefix+"/"+root.relativize(path).toString().replace(File.separatorChar,'/'));
                addUnique(paths,name);result.add(new TransferEngine.SendFile(path.toFile(),name));return FileVisitResult.CONTINUE;
            }
        });
        if(result.isEmpty())throw new IOException("Folder has no files");
        result.sort(Comparator.comparing(f->f.name));return Collections.unmodifiableList(result);
    }
}
