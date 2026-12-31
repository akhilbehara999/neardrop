package com.ak.neardrop.core;

import java.math.BigInteger;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.*;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/** Ephemeral TLS identity; QR contains SHA-256 of its precise certificate.
 * Standard JSSE performs encryption; no custom cryptography. */
final class TlsIdentity {
    final SSLContext context;
    final String fingerprint;
    private TlsIdentity(SSLContext c,String fp){context=c;fingerprint=fp;}
    static TlsIdentity fresh() throws Exception {
        SecureRandom random=new SecureRandom();
        KeyPairGenerator kpg=KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"),random);
        KeyPair kp=kpg.generateKeyPair();
        X500Name name=new X500Name("CN=NearDrop temporary receiver");
        long now=System.currentTimeMillis();
        X509CertificateHolder h=new JcaX509v3CertificateBuilder(name,
            new BigInteger(159,random).add(BigInteger.ONE),
            new Date(now-TimeUnit.MINUTES.toMillis(5)),new Date(now+TimeUnit.HOURS.toMillis(12)),
            name,kp.getPublic()).build(new JcaContentSignerBuilder("SHA256withECDSA").build(kp.getPrivate()));
        X509Certificate cert=new JcaX509CertificateConverter().getCertificate(h);
        cert.verify(kp.getPublic());
        KeyStore store=KeyStore.getInstance("PKCS12");store.load(null,null);
        char[] password=new char[0];
        store.setKeyEntry("neardrop",kp.getPrivate(),password,new java.security.cert.Certificate[]{cert});
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(store,password);
        SSLContext context=SSLContext.getInstance("TLS");
        context.init(km.getKeyManagers(),null,random);
        return new TlsIdentity(context,TransferEngine.hex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded())));
    }
    static SSLContext pinnedClient(String fp)throws Exception {
        final byte[] pin=TransferEngine.unhex(fp);
        X509TrustManager trust=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException("Client certificate trust not used");}
            public void checkServerTrusted(X509Certificate[] chain,String a)throws CertificateException{
                if(chain==null||chain.length!=1)throw new CertificateException("Unexpected peer certificate chain");
                chain[0].checkValidity();
                try{
                    byte[] digest=MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                    if(!MessageDigest.isEqual(pin,digest))throw new CertificateException("QR certificate fingerprint mismatch");
                    chain[0].verify(chain[0].getPublicKey());
                }catch(GeneralSecurityException e){throw new CertificateException("TLS peer verification failed",e);}
            }
        };
        SSLContext c=SSLContext.getInstance("TLS");c.init(null,new TrustManager[]{trust},new SecureRandom());return c;
    }
    static void tlsOnly(SSLSocket s){s.setEnabledProtocols(protocols(s.getSupportedProtocols()));}
    static void tlsOnly(SSLServerSocket s){s.setEnabledProtocols(protocols(s.getSupportedProtocols()));}
    private static String[] protocols(String[] supported){
        java.util.ArrayList<String> a=new java.util.ArrayList<>();
        for(String p:supported)if("TLSv1.3".equals(p)||"TLSv1.2".equals(p))a.add(p);
        if(a.isEmpty())throw new IllegalStateException("No supported secure TLS version");return a.toArray(new String[0]);
    }
}
