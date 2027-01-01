package com.ak.neardrop.desktop;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class LaunchInboxSmoke {
    public static void main(String[] args)throws Exception{
        if(args.length>0){
            try(LaunchInbox item=LaunchInbox.start(Paths.get(args[0]),new String[]{"--share",args[1]})){
                if(item.isPrimary())throw new AssertionError("Unexpected secondary became primary");
            }
            return;
        }
        Path temp=Files.createTempDirectory("neardrop-inbox-");
        Path path=Files.writeString(temp.resolve("Telugu తెలుగు & 100% mixed space.txt"),"file remains untouched");
        Path root=temp.resolve("state");
        try{
            try(LaunchInbox owner=LaunchInbox.start(root,new String[0])){
                if(!owner.isPrimary())throw new AssertionError("First process not primary");
                String javaExe=System.getProperty("java.home")+"/bin/java";
                Process secondary=new ProcessBuilder(javaExe,"-cp",System.getProperty("java.class.path"),
                    LaunchInboxSmoke.class.getName(),root.toString(),path.toString()).inheritIO().start();
                if(secondary.waitFor()!=0)throw new AssertionError("Secondary failed");
                List<File> seen=new ArrayList<>();
                owner.drain(seen::addAll);
                if(!seen.equals(List.of(path.toFile())))throw new AssertionError("Unicode/space/symbol handoff failed: "+seen);
                owner.drain(seen::addAll);
                if(seen.size()!=1)throw new AssertionError("Duplicate request");
                Path corrupt=root.resolve("launch-inbox").resolve("corrupt.nearshare");
                Files.writeString(corrupt,"malformed");
                owner.drain(x->{throw new AssertionError("Corrupt request staged");});
                if(Files.exists(corrupt))throw new AssertionError("Corrupt request retained");
                try{LaunchInbox.start(root,new String[]{"--share","relative-file"});throw new AssertionError("Relative path accepted");}
                catch(IOException expected){}
                try{LaunchInbox.start(root,new String[]{"--self-test"});throw new AssertionError("Invalid arg accepted");}
                catch(IOException expected){}
                try(LaunchInbox same=LaunchInbox.start(root,new String[]{"--share",path.toString()})){
                    if(same.isPrimary())throw new AssertionError("Duplicate local instance");
                }
                Process secondaryAfterDuplicate=new ProcessBuilder(javaExe,"-cp",System.getProperty("java.class.path"),
                    LaunchInboxSmoke.class.getName(),root.toString(),path.toString()).inheritIO().start();
                if(secondaryAfterDuplicate.waitFor()!=0)throw new AssertionError("Primary lock was released by same-JVM duplicate");
                owner.drain(seen::addAll); // drain one of the two exact pending file requests
                for(int i=0;i<63;i++)try(LaunchInbox same=LaunchInbox.start(root,new String[0])){if(same.isPrimary())throw new AssertionError();}
                try{LaunchInbox.start(root,new String[0]);throw new AssertionError("Queue bound exceeded");}
                catch(IOException expected){}
            }
            try(LaunchInbox restarted=LaunchInbox.start(root,new String[0])){
                if(!restarted.isPrimary())throw new AssertionError("Lock not released");
                List<File> seen=new ArrayList<>();
                for(int i=0;i<64;i++)restarted.drain(seen::addAll);
                if(!seen.equals(List.of(path.toFile())))throw new AssertionError("Restart did not restore exactly one pending file");
                if(!Files.readString(path).equals("file remains untouched"))throw new AssertionError("Selected file altered");
            }
            System.out.println("LaunchInboxSmoke passed: real secondary-process exclusive lock, Unicode/path forwarding, one-time drain, malformed input rejection, bounded inbox and restart.");
        }finally{try(var walk=Files.walk(temp)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
}
