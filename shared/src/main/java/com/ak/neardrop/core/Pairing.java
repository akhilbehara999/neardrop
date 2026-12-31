package com.ak.neardrop.core;

import java.net.InetAddress;
import java.util.Locale;

/** Temporary QR pairing payload: an explicitly entered local endpoint and
 *  cryptographic session capability. Do not log its token. */
public final class Pairing {
    public final String host,token,fingerprint;
    public final int port;
    public Pairing(String host,int port,String token,String fingerprint) {
        if(!localIpv4(host)|| port<1024||port>65535||!hex64(token)||!hex64(fingerprint))
            throw new IllegalArgumentException("Invalid or non-local pairing code");
        this.host=host;this.port=port;this.token=token.toLowerCase(Locale.ROOT);this.fingerprint=fingerprint.toLowerCase(Locale.ROOT);
    }
    public String encode(){return "ND1|"+host+"|"+port+"|"+token+"|"+fingerprint;}
    public static Pairing parse(String raw){
        if(raw==null||raw.length()>512) throw new IllegalArgumentException("Invalid pairing code");
        String[] p=raw.trim().split("\\|",-1);
        if(p.length!=5||!p[0].equals("ND1"))throw new IllegalArgumentException("Not a NearDrop pairing code");
        try{return new Pairing(p[1],Integer.parseInt(p[2]),p[3],p[4]);}catch(NumberFormatException e){throw new IllegalArgumentException("Invalid pairing port");}
    }
    static boolean hex64(String v){ return v!=null && v.matches("[a-fA-F0-9]{64}"); }
    static boolean localIpv4(String host){
        if(host==null||!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))return false;
        String[] p=host.split("\\.");int[] b=new int[4];
        for(int i=0;i<4;i++){try{b[i]=Integer.parseInt(p[i]);}catch(NumberFormatException e){return false;}if(b[i]>255||(!p[i].equals(Integer.toString(b[i]))))return false;}
        // Only private, link-local, or loopback addresses; no DNS lookup of QR host.
        return b[0]==10 || b[0]==127 || (b[0]==172 && b[1]>=16 && b[1]<=31) ||
               (b[0]==192 && b[1]==168) || (b[0]==169 && b[1]==254);
    }
    public static boolean isLocalAddress(InetAddress a){return a!=null&&localIpv4(a.getHostAddress());}
}
