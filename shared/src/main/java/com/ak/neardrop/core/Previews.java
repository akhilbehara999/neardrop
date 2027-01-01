package com.ak.neardrop.core;

import java.io.*;
import java.util.Locale;
import java.nio.charset.StandardCharsets;

/** Display-only, sender-provided hints. No archive parsing or remote image codecs. */
public final class Previews {
    public static String category(String name){
        String n=name.toLowerCase(Locale.ROOT);
        if(n.matches(".*[.](jpg|jpeg|png|gif|bmp|webp|heic)"))return "Photos";
        if(n.matches(".*[.](mp4|webm|mkv|avi|mov|3gp)"))return "Videos";
        if(n.matches(".*[.](apk|apks|exe|msi|aab)"))return "Apps";
        return "Documents";
    }
    public static byte[] text(File file,String name){
        if(!name.toLowerCase(Locale.ROOT).matches(".*[.](txt|csv|md|log|json)"))return null;
        try(InputStream input=new FileInputStream(file)){
            byte[] b=new byte[512];int n=input.read(b);
            return n<=0?null:java.util.Arrays.copyOf(b,n);
        }catch(IOException e){return null;}
    }
    public static String excerpt(byte[] b){
        return new String(b,StandardCharsets.UTF_8).replaceAll("[\\p{Cc}\\p{Cf}]"," ");
    }
    public static byte[] encode(int[] pixels){
        byte[] rgb=new byte[12288];
        for(int i=0;i<4096;i++){
            rgb[3*i]=(byte)(pixels[i]>>16);rgb[3*i+1]=(byte)(pixels[i]>>8);rgb[3*i+2]=(byte)pixels[i];
        }
        return rgb;
    }
    public static int[] decode(byte[] rgb){
        if(rgb.length!=12288)throw new IllegalArgumentException();
        int[] pixels=new int[4096];
        for(int i=0;i<4096;i++)pixels[i]=0xff000000|((rgb[3*i]&255)<<16)|((rgb[3*i+1]&255)<<8)|(rgb[3*i+2]&255);
        return pixels;
    }
}
