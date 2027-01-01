package com.ak.neardrop.desktop;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.util.*;

/** Local-only UI state. Never stores pairing credentials. */
final class LocalState {
    private static final int MAX_QUEUE=256, MAX_HISTORY=160, MAX_BYTES=1024*1024;
    static final class Entry {
        final File file; final long size,modified; final String name;
        Entry(File f){this(f,f.length(),f.lastModified(),f.getName());}
        Entry(File f,String name){this(f,f.length(),f.lastModified(),name);}
        Entry(File f,long s,long m,String n){file=f;size=s;modified=m;name=n;}
        boolean valid(){return file.isFile()&&file.canRead()&&file.length()==size&&file.lastModified()==modified;}
    }
    static final class Receipt {
        final long date,size; final String direction,name; final File file;
        Receipt(long date,String direction,String name,long size,File file){
            this.date=date;this.direction=direction;this.name=name;this.size=size;this.file=file;
        }
        @Override public String toString(){return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(date))+"  ·  "+direction+"  ·  "+name;}
    }
    final File path;
    final List<Entry> queue=new ArrayList<>();
    final List<Receipt> history=new ArrayList<>();
    boolean clips,updates;
    long checked;
    boolean dark=false,parallel=true,visible=true,previews=false,follow=true;
    File destination;
    String warning="";
    static LocalState load(boolean preview)throws IOException {
        File location=null;
        if(!preview){
            String local=System.getenv("LOCALAPPDATA");
            File dir=(local!=null&&!local.isBlank())?new File(local,"NearDrop"):new File(System.getProperty("user.home"),".neardrop");
            location=new File(dir,"state-v3.properties");
        }
        return load(location);
    }
    static LocalState load(File path)throws IOException {
        LocalState s=new LocalState(path);
        if(path==null||!path.exists())return s;
        if(path.length()>MAX_BYTES)throw new IOException("Local transfer state exceeded its size limit");
        Properties p=new Properties();
        try(InputStream in=new BufferedInputStream(new FileInputStream(path))){p.load(in);}
        catch(IllegalArgumentException e){throw new IOException("Invalid local state",e);}
        s.dark=Boolean.parseBoolean(p.getProperty("dark","false"));
        s.parallel=Boolean.parseBoolean(p.getProperty("parallel","true"));
        s.visible=Boolean.parseBoolean(p.getProperty("visible","true"));
        s.previews=Boolean.parseBoolean(p.getProperty("previews","false"));
        s.clips=Boolean.parseBoolean(p.getProperty("clips","false"));
        s.updates=Boolean.parseBoolean(p.getProperty("updates","false"));
        try{s.checked=Long.parseLong(p.getProperty("checked","0"));}catch(NumberFormatException ignored){}
        s.follow=Boolean.parseBoolean(p.getProperty("follow","false"));
        String dest=p.getProperty("destination","");if(!dest.isEmpty())s.destination=new File(dest);
        for(int i=0;i<count(p,"queue.count",MAX_QUEUE);i++){
            try{
                String prefix="queue."+i+".",raw=p.getProperty(prefix+"path","");
                if(raw.isEmpty())continue;File f=new File(raw);
                Entry e=new Entry(f,Long.parseLong(p.getProperty(prefix+"size","-1")),Long.parseLong(p.getProperty(prefix+"modified","-1")),p.getProperty(prefix+"name",f.getName()));
                if(e.valid())s.queue.add(e);else s.warning="Some queued files changed or moved. Select them again.";
            }catch(RuntimeException e){s.warning="Some saved files could not be restored.";}
        }
        for(int i=0;i<count(p,"history.count",MAX_HISTORY);i++){
            try{
                String prefix="history."+i+".",direction=p.getProperty(prefix+"direction","");
                String name=p.getProperty(prefix+"name",""),raw=p.getProperty(prefix+"path","");
                if(raw.isEmpty()||name.isEmpty()||(!direction.equals("Sent")&&!direction.equals("Received")))continue;
                long date=Long.parseLong(p.getProperty(prefix+"date","0")),size=Long.parseLong(p.getProperty(prefix+"size","-1"));
                if(date>0&&size>=0)s.history.add(new Receipt(date,direction,name,size,new File(raw)));
            }catch(RuntimeException e){/* Skip malformed local history entries. */}
        }
        return s;
    }
    private LocalState(File path){this.path=path;}
    private static int count(Properties p,String key,int max){
        try{return Math.max(0,Math.min(max,Integer.parseInt(p.getProperty(key,"0"))));}catch(RuntimeException e){return 0;}
    }
    void setQueue(Collection<Entry> files){queue.clear();for(Entry e:files){if(queue.size()==MAX_QUEUE)break;queue.add(e);}}
    void record(String direction,String name,long size,File file){
        history.add(0,new Receipt(System.currentTimeMillis(),direction,name,size,file));
        while(history.size()>MAX_HISTORY)history.remove(history.size()-1);
    }
    void save()throws IOException {
        if(path==null)return;
        File parent=path.getParentFile();
        if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Cannot create NearDrop data folder");
        Properties p=new Properties();p.setProperty("dark",Boolean.toString(dark));p.setProperty("parallel",Boolean.toString(parallel));
        p.setProperty("visible",Boolean.toString(visible));
        p.setProperty("previews",Boolean.toString(previews));
        p.setProperty("clips",Boolean.toString(clips));
        p.setProperty("updates",Boolean.toString(updates));
        p.setProperty("checked",Long.toString(checked));
        p.setProperty("follow",Boolean.toString(follow));
        if(destination!=null)p.setProperty("destination",destination.getAbsolutePath());
        p.setProperty("queue.count",Integer.toString(queue.size()));
        for(int i=0;i<queue.size();i++){
            Entry e=queue.get(i);String key="queue."+i+".";
            p.setProperty(key+"name",e.name);p.setProperty(key+"path",e.file.getAbsolutePath());p.setProperty(key+"size",Long.toString(e.size));p.setProperty(key+"modified",Long.toString(e.modified));
        }
        p.setProperty("history.count",Integer.toString(history.size()));
        for(int i=0;i<history.size();i++){
            Receipt r=history.get(i);String key="history."+i+".";
            p.setProperty(key+"date",Long.toString(r.date));p.setProperty(key+"direction",r.direction);p.setProperty(key+"name",r.name);
            p.setProperty(key+"size",Long.toString(r.size));p.setProperty(key+"path",r.file.getAbsolutePath());
        }
        Path tmp=Files.createTempFile(parent.toPath(),"state-",".tmp");
        try{
            try{Files.setPosixFilePermissions(tmp,EnumSet.of(PosixFilePermission.OWNER_READ,PosixFilePermission.OWNER_WRITE));}catch(UnsupportedOperationException ignored){}
            try(FileOutputStream out=new FileOutputStream(tmp.toFile())){p.store(out,"NearDrop desktop local preferences and verified receipts");out.getFD().sync();}
            if(Files.size(tmp)>MAX_BYTES)throw new IOException("NearDrop local state exceeds its size limit");
            try{Files.move(tmp,path.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,path.toPath(),StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
}
