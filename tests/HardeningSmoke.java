package com.ak.neardrop.core;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;

public final class HardeningSmoke {
    public static void main(String[] args)throws Exception{
        long mib=1L<<20;
        assert TransferEngine.fits(10*mib,18*mib);
        assert !TransferEngine.fits(10*mib,18*mib-1);
        assert !TransferEngine.fits(Long.MAX_VALUE,Long.MAX_VALUE);
        assert !TransferEngine.fits(-1,Long.MAX_VALUE);
        long size=50L<<30;
        int chunk=ChunkPlan.size(size);
        long offset=0;
        while(offset<size){
            int n=ChunkPlan.length(size,chunk,offset);
            if(n<=0||n>chunk)throw new AssertionError();
            offset+=n;
        }
        assert offset==size;
        ClipHistory h=new ClipHistory();
        ClipLink.Item first=ClipLink.Item.text("first words","<b>hidden text</b>");
        assert first.html.isEmpty();
        assert ClipLink.Item.text("https://example.org/?token=abc",null)==null;
        assert ClipLink.Item.text("NDS1|example",null)==null;
        h.record(first);assert h.list().isEmpty();
        h.enable(true);h.record(first);h.record(first);assert h.list().size()==1;
        ClipHistory.Entry pin=h.list().get(0);h.pin(pin);
        for(int i=0;i<16;i++)h.record(ClipLink.Item.text("item "+i,null));
        assert h.list().size()==12&&pin.pinned()&&h.read(pin).equals("first words");
        h.enable(false);assert h.list().isEmpty()&&h.read(pin).isEmpty();
        File dir=Files.createTempDirectory("personal-folder").toFile();
        String report=NetworkDiagnostics.inspect(dir,InetAddress.getLoopbackAddress(),0).export(false);
        assert !report.contains("127.0.0.1")&&!report.contains("personal-folder");
        Locale original=Locale.getDefault();
        try{
            Locale.setDefault(Locale.forLanguageTag("te"));assert Navigation.label("Home").equals("హోమ్");
            Locale.setDefault(Locale.forLanguageTag("hi"));assert Navigation.label("Send").equals("भेजें");
        }finally{Locale.setDefault(original);}
        System.out.println("PASS storage boundaries, 50 GiB chunk planning, clipboard retention and redaction, navigation");
    }
}
