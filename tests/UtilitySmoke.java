package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class UtilitySmoke{
    private static int checks;
    private interface Attempt{void run()throws Exception;}
    private static void check(boolean condition,String label){checks++;if(!condition)throw new AssertionError(label);}
    private static void rejects(Attempt attempt,String label)throws Exception{
        boolean rejected=false;
        try{attempt.run();}catch(IOException|IllegalArgumentException|SecurityException e){rejected=true;}
        check(rejected,label);
    }
    private static final class Listener implements TransferEngine.Listener{
        final AtomicBoolean approve=new AtomicBoolean();
        final AtomicInteger prompts=new AtomicInteger();
        public boolean accept(String name,long size){prompts.incrementAndGet();return approve.get();}
        public void progress(String name,long done,long total){}
        public void completed(String name,File file){}
        public void status(String message){}
    }
    private static Discovery.Nearby scan(String name)throws Exception{
        for(Discovery.Nearby n:Discovery.scan(1250))if(name.equals(n.name)&&"127.0.0.1".equals(n.host))return n;
        throw new AssertionError("Actual local discovery failed");
    }
    private static void trusted(File root)throws Exception{
        InetAddress loop=InetAddress.getByName("127.0.0.1");
        File identity=new File(root,"receiver-id"),sender=new File(root,"sender-state"),received=new File(root,"received");
        TrustedDevices store=new TrustedDevices(sender);
        AtomicInteger pairPrompts=new AtomicInteger();
        AtomicBoolean pairApprove=new AtomicBoolean(true);
        Discovery.Approval consent=(n,h,c)->{pairPrompts.incrementAndGet();return pairApprove.get()&&"12345678".equals(c);};
        String fingerprint,transferFingerprint;
        Listener listener=new Listener();
        try(TransferEngine.Receiver receiver=TransferEngine.listen(loop,received,listener);
            Discovery.Advertiser advert=Discovery.advertise(receiver.pairing(),"Trusted Receiver",consent,identity)){
            Discovery.Nearby ad=scan("Trusted Receiver");
            fingerprint=ad.fingerprint;transferFingerprint=receiver.pairing().fingerprint;
            check(!fingerprint.equals(transferFingerprint),"discovery/transfer certificates separated");
            check(store.list().isEmpty()&&!store.matches(ad),"unknown receiver not trusted");
            rejects(()->Discovery.connectTrusted(ad,store,"Sender","12345678",null),"unverified ad rejected");
            check(pairPrompts.get()==0,"no receiver prompt for unsaved device");
            Discovery.VerifiedConnection verified=Discovery.connectVerified(ad,advert.verificationCode(),"Sender","12345678",new AtomicBoolean());
            check(verified.pairing.encode().equals(receiver.pairing().encode())&&fingerprint.equals(verified.fingerprint),"live TLS authenticated and approved");
            check(store.list().isEmpty(),"verification alone doesn't save identity");
            store.rememberVerified(verified);
            check(store.matches(ad)&&store.list().size()==1,"explicit trust persisted");
            check(new TrustedDevices(sender).matches(ad),"fresh store reopens trusted identity");
            Discovery.Nearby fake=new Discovery.Nearby(ad.name,ad.host,ad.port,ad.fingerprint.substring(0,63)+(ad.fingerprint.endsWith("a")?"b":"a"));
            rejects(()->Discovery.connectTrusted(fake,store,"Sender","12345678",null),"same name/IP but different full pin cannot reconnect");
            Discovery.Nearby wrongEndpoint=new Discovery.Nearby(ad.name,ad.host,receiver.pairing().port,ad.fingerprint);
            rejects(()->Discovery.connectTrusted(wrongEndpoint,store,"Sender","12345678",null),"spoofed advertisement with exact copied pin but wrong certificate rejected");
            check(pairPrompts.get()==1,"spoofed endpoint no approval callback");
        }
        // Reuse same identity across receive restart; transfer cap remains fresh.
        Thread.sleep(150);
        try(TransferEngine.Receiver receiver=TransferEngine.listen(loop,new File(root,"received2"),listener);
            Discovery.Advertiser advert=Discovery.advertise(receiver.pairing(),"Renamed Receiver",consent,identity)){
            Discovery.Nearby ad=scan("Renamed Receiver");
            check(ad.fingerprint.equals(fingerprint)&&!receiver.pairing().fingerprint.equals(transferFingerprint),"discovery cert stable, transfer cert ephemeral across restart");
            check(store.matches(ad),"trust survives rename and new port");
            pairApprove.set(false);
            rejects(()->Discovery.connectTrusted(ad,store,"Sender","12345678",null),"trusted receiver denial still respected");
            check(pairPrompts.get()==2,"trusted receiver must explicitly approve");
            pairApprove.set(true);
            Pairing paired=Discovery.connectTrusted(ad,store,"Sender","12345678",null);
            check(pairPrompts.get()==3&&paired.encode().equals(receiver.pairing().encode()),"trusted connection fresh token after approval");
            check(NetworkDiagnostics.probe(paired).startsWith("Receiver reached"),"TLS-only diagnostic reaches real receiver");
            check(listener.prompts.get()==0,"diagnostic never requested file approval");
            File fixture=ClipboardShare.stage(new File(root,"clipboard"),"Hello NearDrop — తెలుగు\nTest");
            rejects(()->TransferEngine.send(paired,fixture,fixture.getName(),new Listener(),new AtomicBoolean()),"trusted pairing never skips file consent");
            check(listener.prompts.get()==1,"denied actual file prompted once");
            listener.approve.set(true);
            TransferEngine.send(paired,fixture,fixture.getName(),new Listener(),new AtomicBoolean());
            File downloaded=new File(root,"received2/"+fixture.getName());
            check(listener.prompts.get()==2&&ClipboardShare.read(downloaded).equals("Hello NearDrop — తెలుగు\nTest"),"actual accepted clipboard transfer, Unicode exact");
            new TrustedDevices(sender).forget(fingerprint);
            check(!store.matches(ad)&&new TrustedDevices(sender).list().isEmpty(),"revocation visible to existing and fresh stores");
            rejects(()->Discovery.connectTrusted(ad,store,"Sender","12345678",null),"revoked device may not use shortcut");
            check(NetworkDiagnostics.probe(new Pairing(paired.host,paired.port,paired.token,ad.fingerprint)).contains("certificate"),"diagnostic rejects wrong full pin");
        }
        Path key=identity.toPath().resolve("device-identity-v1.p12");
        check(Files.size(key)>0,"private persistent key stored");
        byte[] keyBytes=Files.readAllBytes(key);
        Files.write(key,new byte[]{1,2,3},StandardOpenOption.TRUNCATE_EXISTING);
        boolean failed=false;try{TlsIdentity.stable(identity);}catch(Exception e){failed=true;}
        check(failed&&Files.size(key)==3,"corrupt identity fails closed; no silent replacement");
        Files.write(key,keyBytes,StandardOpenOption.TRUNCATE_EXISTING);
        check(TlsIdentity.stable(identity).fingerprint.equals(fingerprint),"restored original identity remains exact");
    }
    private static String release(String tag, String suffix, String hash, int size, String url, boolean preview){
        return "{\"tag_name\":\""+tag+"\",\"draft\":false,\"prerelease\":"+preview+",\"assets\":[{\"name\":\"NearDrop-"+tag.substring(1)+"-"+suffix+"\",\"state\":\"uploaded\",\"size\":"+size+",\"digest\":\"sha256:"+hash+"\",\"browser_download_url\":\""+url+"\"}]}";
    }
    private static void utilities(File root)throws Exception{
        String payload="Telugu తెలుగు; <html> not rendered as code";
        File text=ClipboardShare.stage(new File(root,"out"),payload);
        check(ClipboardShare.isClipboardFile(text.getName())&&ClipboardShare.read(text).equals(payload),"clipboard stage + explicit read");
        rejects(()->ClipboardShare.stage(new File(root,"out"),null),"null clipboard");
        rejects(()->ClipboardShare.stage(new File(root,"out"),""),"empty clipboard");
        rejects(()->ClipboardShare.stage(new File(root,"out"),String.join("",Collections.nCopies(22000,"😀"))),"UTF8 bytes bound independently of char length");
        rejects(()->ClipboardShare.stage(new File(root,"out"),"bad\ud800"),"unpaired surrogate invalid text");
        Files.write(text.toPath(),new byte[]{(byte)0xC3,0x28},StandardOpenOption.TRUNCATE_EXISTING);
        rejects(()->ClipboardShare.read(text),"malformed UTF8 rejected");
        Files.write(text.toPath(),new byte[ClipboardShare.MAX_BYTES+1],StandardOpenOption.TRUNCATE_EXISTING);
        rejects(()->ClipboardShare.read(text),"oversized received clipboard rejected");
        Path link=text.toPath().resolveSibling("NearDrop-clipboard-01234567890123456789012345678901.txt");
        try{Files.createSymbolicLink(link,text.toPath());rejects(()->ClipboardShare.read(link.toFile()),"linked clipboard rejected");}catch(UnsupportedOperationException|IOException ignored){}
        check(!NetworkDiagnostics.inspect(root,InetAddress.getByName("8.8.8.8"),0).localAddressReady,"public adapter not considered LAN");
        check(!NetworkDiagnostics.inspect(root,null,Long.MAX_VALUE).storageReady,"insufficient storage detected");
        check(NetworkDiagnostics.inspect(root,null,0).storageReady,"actual writable storage reported");
        byte[] fileData="authentic update fixture".getBytes(StandardCharsets.UTF_8);
        String hash=TransferEngine.hex(TransferEngine.digest().digest(fileData));
        String url="https://github.com/akhilbehara999/neardrop/releases/download/v0.4.1/NearDrop-0.4.1-universal.apk";
        String valid=release("v0.4.1","universal.apk",hash,fileData.length,url,true);
        rejects(()->UpdateManager.parseReleases("["+valid+"]","0.4.0","universal.apk",true),"stable checks skip preview releases");
        String stable=release("v0.4.1","universal.apk",hash,fileData.length,url,false);
        check(UpdateManager.parseReleases("["+stable+"]","0.4.0","universal.apk",true).isNewer,"stable release detected");
        UpdateManager.Release value=UpdateManager.parseReleases("["+valid+"]","0.4.0","universal.apk");
        check(value.isNewer&&value.prerelease&&value.version.equals("0.4.1")&&value.sha256.equals(hash),"metadata exact expected version/digest, preview flag");
        check(!UpdateManager.parseReleases("["+valid+"]","0.4.1","NearDrop-0.4.0-universal.apk").isNewer,"same version not newer");
        check(!UpdateManager.parseReleases("["+valid+"]","1.0.0","universal.apk").isNewer,"downgrade not newer");
        check(UpdateManager.verifyDownloaded(new ByteArrayInputStream(fileData),value),"real byte digest verification");
        byte[] changed=fileData.clone();changed[0]^=1;
        check(!UpdateManager.verifyDownloaded(new ByteArrayInputStream(changed),value),"same length altered payload rejected");
        check(!UpdateManager.verifyDownloaded(new ByteArrayInputStream(Arrays.copyOf(fileData,fileData.length+1)),value),"extra bytes rejected");
        rejects(()->UpdateManager.parseReleases("["+valid.replace(url,"https://evil.example/app.apk")+"]","0.4.0","universal.apk"),"unofficial download endpoint refused");
        rejects(()->UpdateManager.parseReleases("["+valid.replace(hash,"0")+"]","0.4.0","universal.apk"),"missing/invalid digest refused");
        rejects(()->UpdateManager.parseReleases("["+valid.replace("\"draft\":false","\"draft\":true")+"]","0.4.0","universal.apk"),"draft release refused");
        rejects(()->UpdateManager.parseReleases("["+valid.replace("\"draft\":false","\"draft\":false,\"draft\":false")+"]","0.4.0","universal.apk"),"duplicate JSON key refused");
        rejects(()->UpdateManager.parseReleases("["+valid+"]{}","0.4.0","universal.apk"),"trailing malformed metadata rejected");
        System.out.println("Utility update fixture: SHA-256, wrong digest/size, untrusted URL, draft, malformed JSON, downgrade rejected.");
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("nd-utility-test-").toFile();
        try{trusted(root);utilities(root);}
        finally{try(java.util.stream.Stream<Path> files=Files.walk(root.toPath())){
            for(Path p:(Iterable<Path>)files.sorted(Comparator.reverseOrder())::iterator)Files.deleteIfExists(p);
        }}
        System.out.println("UTILITY SMOKE PASSED: "+checks+" checks; actual UDP/pinned TLS, stable device key across restart, explicit pairing/file consent, clipboard exact, diagnostics and update integrity.");
    }
}
