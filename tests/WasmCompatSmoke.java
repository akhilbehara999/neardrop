import com.ak.neardrop.core.ChunkPlan;
import java.util.*;
public class WasmCompatSmoke {
  public static void main(String[] args) {
    final Random rng = new Random(30);
    long[] sizes = {0,1,2,262143,262144,262145,4194303,4194304,4194305,67108863,
      67108864,67108865,(1L<<32)-1,1L<<32,(1L<<32)+1,(1L<<40)-1,1L<<40,Long.MAX_VALUE-1,Long.MAX_VALUE};
    ArrayList<Long> vals = new ArrayList<>();
    for(long n:sizes) vals.add(n);
    for(int i=0;i<1000;i++) vals.add(rng.nextLong(1L<<40));
    ArrayList<long[]> cases = new ArrayList<>();
    for(long n:vals) {
      int chunk=ChunkPlan.size(n);
      long count=ChunkPlan.count(n,chunk);
      long floor=n/chunk*chunk;
      for(long off:new long[]{0,Math.min(n,1),Math.min(n,chunk),floor,n,Math.max(0,n-1)}) {
        boolean valid=ChunkPlan.validOffset(n,chunk,off);
        long len=valid?ChunkPlan.length(n,chunk,off):-1;
        cases.add(new long[]{n,chunk,count,off,valid?1:0,len});
      }
    }
    ChunkPlan.useNative();
    for(long[] c:cases) {
      long n=c[0],off=c[3]; int chunk=(int)c[1]; boolean valid=c[4]==1;
      if(ChunkPlan.size(n)!=chunk || ChunkPlan.count(n,chunk)!=c[2] ||
          ChunkPlan.validOffset(n,chunk,off)!=valid ||
          (valid && ChunkPlan.length(n,chunk,off)!=c[5]))
        throw new AssertionError(Arrays.toString(c));
    }
    System.out.println("PASS: "+cases.size()+" boundary/random cases: source Blood Wasm vs wasm2c host JNI.");
  }
}
