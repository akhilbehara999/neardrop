package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;

/** Local-only diagnostics: do not ping public services, test Internet connectivity,
 * disable firewalls, scan ports or transmit transfer tokens. Reports distinguish
 * observed facts from possible network isolation/firewall causes.
 */
public final class NetworkDiagnostics{
    private NetworkDiagnostics(){}
    public static final class Report{
        public final List<String> findings;
        public final boolean localAddressReady,storageReady;
        public final long usableBytes;
        private Report(List<String> f,boolean local,boolean store,long bytes){
            findings=Collections.unmodifiableList(new ArrayList<>(f));localAddressReady=local;storageReady=store;usableBytes=bytes;
        }
        /** Explicit allowlist. Do not include adapter names, addresses, paths or log messages. */
        public String export(boolean android){
            return "NearDrop 0.6.0 • "+(android?"Android":"Desktop")+
                "\nLocal network ready: "+localAddressReady+
                "\nStorage ready: "+storageReady+
                "\nFree space: "+(usableBytes/(1024*1024*1024L))+" GiB";
        }
        public String summary(){StringBuilder b=new StringBuilder();for(String line:findings){if(b.length()>0)b.append('\n');b.append(line);}return b.toString();}
    }
    public static Report inspect(File targetDir,InetAddress selected,long requiredBytes){
        ArrayList<String> findings=new ArrayList<>();
        boolean local=false,store=false;
        long usable=0;
        try{
            if(selected!=null){
                NetworkInterface ni=NetworkInterface.getByInetAddress(selected);
                local=Pairing.isLocalAddress(selected)&&!selected.isLoopbackAddress()&&ni!=null&&ni.isUp();
                findings.add(local?"Local adapter ready: "+selected.getHostAddress():"Selected local adapter is not currently available.");
            }else{
                Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
                while(all!=null&&all.hasMoreElements()){
                    NetworkInterface ni=all.nextElement();
                    if(!ni.isUp()||ni.isLoopback())continue;
                    for(InetAddress address:Collections.list(ni.getInetAddresses())){
                        if(Pairing.isLocalAddress(address)&&!address.isLoopbackAddress()){local=true;findings.add("Local IPv4: "+address.getHostAddress());}
                    }
                }
                if(!local)findings.add("No active local IPv4 address.");
            }
        }catch(SocketException|SecurityException e){findings.add("Could not read local adapter status.");}
        if(!local)findings.add("Connect both devices to the same Wi-Fi or hotspot; Internet is not required.");
        else findings.add("Same-network access is not guaranteed: guest Wi-Fi isolation or a firewall can block device links.");
        if(targetDir==null)findings.add("No save folder selected.");
        else{
            try{
                usable=targetDir.getUsableSpace();
                store=targetDir.isDirectory()&&targetDir.canWrite()&&requiredBytes>=0&&usable>=requiredBytes&&usable>0;
                findings.add("Available space: "+formatBytes(usable));
                if(!targetDir.isDirectory())findings.add("Save folder is missing.");
                else if(!targetDir.canWrite())findings.add("Save folder is not writable.");
                else if(!store)findings.add("Insufficient free space for the proposed transfer.");
                else findings.add("Save folder writable; actual storage allocation is checked during transfer.");
            }catch(SecurityException e){findings.add("Storage access is unavailable.");}
        }
        return new Report(findings,local,store,usable);
    }
    private static String formatBytes(long value){return String.format(Locale.ROOT,"%.1f MiB",value/(1024.0*1024.0));}
    /** One explicit connection to the already scanned/entered pairing endpoint.
     * TLS-only handshake and close. No pairing token or file data is sent.
     */
    public static String probe(Pairing pairing){
        if(pairing==null)return "Scan or enter a valid code first.";
        try{
            SSLContext pinned=TlsIdentity.pinnedClient(pairing.fingerprint);
            try(SSLSocket socket=(SSLSocket)pinned.getSocketFactory().createSocket()){
                socket.connect(new InetSocketAddress(pairing.host,pairing.port),2500);
                socket.setSoTimeout(2500);TlsIdentity.tlsOnly(socket);socket.startHandshake();
                return "Receiver reached; its TLS fingerprint matches. Start a transfer to request consent.";
            }
        }catch(SSLHandshakeException e){return "Receiver certificate could not be verified. Refresh the pairing code; never bypass verification.";}
        catch(SocketTimeoutException|ConnectException e){return "Receiver did not respond. Verify Receive is active, both devices use the same local network, and the firewall or hotspot allows peer traffic.";}
        catch(Exception e){return "Unable to verify this receiver. Generate a fresh pairing code or retry on the same local network.";}
    }
}
