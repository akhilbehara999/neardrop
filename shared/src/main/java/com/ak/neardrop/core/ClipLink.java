package com.ak.neardrop.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** A foreground session. Only changes after both users opt in are exchanged. */
public final class ClipLink {
    static final String MAGIC="ND-CLIP-LIVE-1";
    public static final int MAX=2*1024*1024;
    public interface Adapter {
        // Keep the transport alive while the OS disallows clipboard access.
        default boolean available(){return true;}
        Item read() throws Exception;
        void write(Item value) throws Exception;
        default void ended(){}
    }
    public static final class Item {
        public final byte[] png;
        public final String text,html;
        private Item(String text,String html,byte[] png){this.text=text;this.html=html;this.png=png;}
        public static Item image(byte[] data){
            if(data==null||data.length<24||data.length>MAX)return null;
            java.nio.ByteBuffer b=java.nio.ByteBuffer.wrap(data);
            if(b.getLong()!=0x89504e470d0a1a0aL||b.getInt()!=13||b.getInt()!=0x49484452)return null;
            int w=b.getInt(),h=b.getInt();
            return w>0&&h>0&&w<=2048&&h<=2048?new Item(null,null,data):null;
        }
        public static Item text(String text,String html){
            if(text==null||text.trim().isEmpty()||text.length()>65536||text.getBytes(StandardCharsets.UTF_8).length>65536)return null;
            String value=text.trim();
            if(value.matches("(?is).*(?:[?&#](?:access_token|token|code|password|signature|sig|key|auth)=|https?://[^/\\s]+@|\\b(?:ND1|NDS1|NDS2|NDC2)\\|).*"))return null;
            if(value.matches("[0-9 -]{4,24}")||value.matches("(?is).*\\b(password|passcode|otp|verification code|private key|bearer|secret|api[_ -]?key)\\b.*")
                ||value.matches("\\S+")&&value.length()>=8&&value.matches(".*[0-9].*")&&value.matches(".*[a-zA-Z].*")&&!value.matches("https?://.*"))return null;
            // Admit basic formatting only. Strip attributes, embeds and active content.
            String safe="";
            if(html!=null&&html.length()<65536){
                StringBuilder clean=new StringBuilder();int tags=0;
                for(int at=0;at<html.length();){
                    if(html.charAt(at)!='<'){clean.append(html.charAt(at++));continue;}
                    int end=html.indexOf('>',at);
                    if(end<0||++tags>256){clean.setLength(0);break;}
                    String tag=html.substring(at+1,end).trim().toLowerCase(Locale.ROOT);
                    if(tag.matches("/?(b|i|u|strong|em|br|p|div)"))clean.append('<').append(tag).append('>');
                    at=end+1;
                }
                safe=clean.toString();
                // Never send hidden text from an alternate clipboard representation.
                if(!safe.replaceAll("<[^>]*>","").trim().equals(value))safe="";
                if(safe.getBytes(StandardCharsets.UTF_8).length>65536)safe="";
            }
            return new Item(text,safe,null);
        }
        boolean same(Item other){return other!=null&&(text!=null?text.equals(other.text):Arrays.equals(png,other.png));}
    }
    // The system clipboard may be busy or lose focus between checking and reading.
    public static final class Unavailable extends IOException {}
    private final boolean continuous;
    private final Adapter adapter;
    public final AtomicBoolean stopped=new AtomicBoolean();
    private final ClipHistory history;
    public ClipLink(Adapter adapter){this(adapter,null);}
    public ClipLink(Adapter adapter,ClipHistory history){this(adapter,history,false);}
    public ClipLink(Adapter adapter,ClipHistory history,boolean continuous){
        this.adapter=adapter;this.history=history;this.continuous=continuous;
    }
    public void stop(){stopped.set(true);}
    private static void bytes(DataOutputStream out,byte[] data)throws IOException{out.writeInt(data.length);out.write(data);}
    private static byte[] bytes(DataInputStream in,int max)throws IOException{
        int length=in.readInt();if(length<0||length>max)throw new IOException("Clipboard limit");
        byte[] data=new byte[length];in.readFully(data);return data;
    }
    private static void send(DataOutputStream out,Item item)throws IOException{
        if(item==null)out.writeByte(0);
        else if(item.png!=null){out.writeByte(2);bytes(out,item.png);}
        else{out.writeByte(1);bytes(out,item.text.getBytes(StandardCharsets.UTF_8));bytes(out,item.html.getBytes(StandardCharsets.UTF_8));}
        out.flush();
    }
    private static Item receive(DataInputStream in)throws IOException{
        int type=in.readUnsignedByte();
        if(type==0)return null;
        if(type==1)return Item.text(new String(bytes(in,65536),StandardCharsets.UTF_8),new String(bytes(in,65536),StandardCharsets.UTF_8));
        if(type==2)return Item.image(bytes(in,MAX));
        throw new IOException("Clipboard stopped");
    }
    void run(DataInputStream in,DataOutputStream out,boolean leader)throws IOException{
        try{
            boolean baseline=false;
            Item previous=null;
            if(adapter.available())try{previous=adapter.read();baseline=true;}catch(Unavailable|IllegalStateException busy){}
            Item pending=null;
            long last=System.nanoTime();
            while(!stopped.get()&&(continuous||System.nanoTime()-last<TimeUnit.MINUTES.toNanos(5))){
                Item incoming=leader?null:receive(in);
                if(stopped.get())break;
                Item update=null;
                if(adapter.available())try{
                    Item now=adapter.read();
                    if(baseline&&now!=null&&!now.same(previous))update=now;
                    previous=now;
                    baseline=true;
                }catch(Unavailable|IllegalStateException busy){}
                if(!leader&&incoming!=null)update=null;
                send(out,update);
                if(leader)incoming=receive(in);
                if(stopped.get())break;
                if(history!=null&&update!=null)history.record(update);
                if(update!=null||incoming!=null)last=System.nanoTime();
                // Local changes on return supersede older deferred remote content.
                if(update!=null)pending=null;
                if(incoming!=null)pending=incoming;
                if(pending!=null&&adapter.available()&&!stopped.get())try{
                    adapter.write(pending);
                    if(history!=null)history.record(pending);
                    previous=pending;pending=null;baseline=true;
                    Item applied=adapter.read();
                    if(applied!=null)previous=applied;
                }catch(Unavailable|IllegalStateException busy){/* Retry pending writes on the next round. */}
                if(leader)Thread.sleep(160);
            }
        }catch(Exception e){if(!stopped.get())throw new IOException("Clipboard disconnected",e);}
        finally{finish();}
    }
    void finish(){stopped.set(true);adapter.ended();}
}
