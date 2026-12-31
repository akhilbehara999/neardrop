import com.ak.neardrop.core.*;
public class PlannerSmoke {public static void main(String[]args){
 for(long n:new long[]{0,1,262144,262145,4194304,67108864,100000000}){
 int c=ChunkPlan.size(n);
 if(c<=0||ChunkPlan.count(n,c)!=(n+c-1)/c||!ChunkPlan.validOffset(n,c,n)) throw new AssertionError(n);
 System.out.println(n+" size "+c+" count "+ChunkPlan.count(n,c));
 if(n>0 && ChunkPlan.length(n,c,0)!=Math.min(n,c))throw new AssertionError("length");
 }
}}
