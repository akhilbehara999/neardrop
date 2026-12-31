package com.ak.neardrop.core;

import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.wasm.Parser;
import java.io.InputStream;

/** Shared Blood-compiled Wasm planning and bounds checks. Platform TLS and disk I/O
 * remain in Java. No fallback to a different language's planner. */
public final class ChunkPlan {
    private static Instance engine;
    private static boolean nativeMode;
    public static synchronized void useNative(){
        System.loadLibrary("neardropcore");
        System.loadLibrary("neardropjni");
        nativeMode=true;
    }
    private static native long nativeCall(int function,long a,int b,long c);
    public static synchronized void install(byte[] module) {
        if (engine == null) engine=Instance.builder(Parser.parse(module)).build();
    }
    private static Instance engine(){
        if(engine==null){
            try(InputStream in=ChunkPlan.class.getResourceAsStream("/neardrop-core.wasm")){
                if(in==null) throw new IllegalStateException("Blood chunk engine missing");
                engine=Instance.builder(Parser.parse(in)).build();
            }catch(Exception e){throw new IllegalStateException("Blood chunk engine could not start",e);}
        }
        return engine;
    }
    private static synchronized long call(String name,long...args){
        if(nativeMode){
            int cmd=name.equals("nd_chunk_size")?0:name.equals("nd_chunk_count")?1:name.equals("nd_valid_offset")?2:3;
            if(args.length<1||args.length>3)throw new IllegalArgumentException("bad planner arguments");
            return nativeCall(cmd,args[0],args.length>1?(int)args[1]:0,args.length>2?args[2]:0);
        }
        long[] r=engine().export(name).apply(args);
        if(r==null||r.length!=1)throw new IllegalStateException("Invalid Blood result");
        return r[0];
    }
    public static int size(long total){if(total<0)throw new IllegalArgumentException("negative size");return (int)call("nd_chunk_size",total);}
    public static long count(long total,int chunk){if(total<0||chunk<=0)throw new IllegalArgumentException("invalid size");return call("nd_chunk_count",total,chunk);}
    public static boolean validOffset(long total,int chunk,long offset){return total>=0&&offset>=0&&chunk>0&&call("nd_valid_offset",total,chunk,offset)==1;}
    public static int length(long total,int chunk,long offset){if(!validOffset(total,chunk,offset))throw new IllegalArgumentException("invalid chunk offset");return (int)call("nd_chunk_len",total,chunk,offset);}
    private ChunkPlan(){}
}
