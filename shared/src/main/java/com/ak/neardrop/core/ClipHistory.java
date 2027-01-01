package com.ak.neardrop.core;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Opt-in, memory-only history. A new key is created after every clear. */
public final class ClipHistory {
    public static final class Entry {
        private final byte[] nonce, encrypted;
        private boolean pinned;
        private Entry(byte[] nonce,byte[] encrypted){this.nonce=nonce;this.encrypted=encrypted;}
        public boolean pinned(){return pinned;}
    }
    private final List<Entry> entries=new ArrayList<>();
    private final SecureRandom random=new SecureRandom();
    private SecretKey key;
    private boolean enabled;
    public synchronized void enable(boolean value){enabled=value;if(!enabled)clear();}
    public synchronized void clear(){entries.clear();key=null;}
    public synchronized List<Entry> list(){return new ArrayList<>(entries);}
    public synchronized void pin(Entry e){if(entries.contains(e))e.pinned=!e.pinned;}
    public synchronized String read(Entry e){
        if(!entries.contains(e))return "";
        try{
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,e.nonce));
            return new String(c.doFinal(e.encrypted),StandardCharsets.UTF_8);
        }catch(GeneralSecurityException ex){return "";}
    }
    synchronized void record(ClipLink.Item item){
        if(!enabled||item==null||item.text==null)return;
        try{
            for(Entry e:entries)if(item.text.equals(read(e)))return;
            if(entries.size()>=12){
                int i=entries.size()-1;
                while(i>=0&&entries.get(i).pinned)i--;
                if(i<0)return;
                entries.remove(i);
            }
            if(key==null){
                KeyGenerator generator=KeyGenerator.getInstance("AES");
                generator.init(256);key=generator.generateKey();
            }
            byte[] iv=new byte[12];random.nextBytes(iv);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,iv));
            entries.add(0,new Entry(iv,c.doFinal(item.text.getBytes(StandardCharsets.UTF_8))));
        }catch(GeneralSecurityException unavailable){clear();}
    }
}
