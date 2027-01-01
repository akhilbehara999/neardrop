package com.ak.neardrop.core;

/**
 * Bounded adaptive I/O and batch-wave concurrency. Durable Blood chunk boundaries
 * and resume IDs are never changed; only the transport write windows and number
 * of independent files streaming simultaneously are adjusted. No synthetic speed.
 */
public final class AdaptiveTransfer {
    public static final int MIN_WINDOW=16*1024, MAX_WINDOW=512*1024;
    private static final long MIB=1024L*1024;
    private final long availableMemory;
    private final int cap;
    private int window=64*1024;
    private int streams=1;
    private double ema;
    private double previousRate;
    private long sampleBytes,sampleNanos;
    public AdaptiveTransfer(int maxStreams,long availableMemory) {
        if(maxStreams<1||maxStreams>3||availableMemory<0)throw new IllegalArgumentException("Invalid adaptive budget");
        this.availableMemory=availableMemory;
        cap=Math.min(maxStreams,availableMemory<24*MIB?1:availableMemory<48*MIB?2:3);
    }
    public static AdaptiveTransfer runtime(int maxStreams) {
        Runtime r=Runtime.getRuntime();
        return new AdaptiveTransfer(maxStreams,Math.max(0,r.maxMemory()-(r.totalMemory()-r.freeMemory())));
    }
    public synchronized int window() {return Math.min(window,availableMemory<16*MIB?64*1024:MAX_WINDOW);}
    synchronized void startParallel(){streams=Math.min(2,cap);}
    public synchronized int streams() {return streams;}
    public synchronized void observeWrite(int bytes,long nanos) {
        if(bytes<=0||nanos<=0)return;
        sampleBytes+=bytes;sampleNanos+=nanos;
        if(sampleBytes<256*1024&&sampleNanos<200_000_000L)return;
        double rate=sampleBytes/(sampleNanos/1e9);
        ema=ema==0?rate:.7*ema+.3*rate;
        if(ema<2*MIB)window=MIN_WINDOW;
        else if(ema<8*MIB)window=64*1024;
        else if(ema<32*MIB)window=128*1024;
        else if(ema<96*MIB)window=256*1024;
        else window=MAX_WINDOW;
        sampleBytes=sampleNanos=0;
    }
    /** Receiver-verified aggregate wave throughput; grow only if fast enough
     * and progress improves, shrink when contention reduces aggregate speed. */
    public synchronized void observeWave(long bytes,long nanos,int usedStreams) {
        if(bytes<4*MIB||nanos<=0||usedStreams<1)return;
        double rate=bytes/(nanos/1e9);
        if(rate<4*MIB||previousRate>0&&rate<previousRate*.85)streams=Math.max(1,usedStreams-1);
        else if(rate>=8*MIB&&(previousRate==0||rate>=previousRate*1.12))streams=Math.min(cap,usedStreams+1);
        else streams=Math.min(cap,usedStreams);
        previousRate=rate;
    }
}
