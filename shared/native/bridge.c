#include <jni.h>
#include <stdint.h>
#include "neardropcore.h"
JNIEXPORT jlong JNICALL Java_com_ak_neardrop_core_ChunkPlan_nativeCall(JNIEnv *env,jclass cls,jint cmd,jlong a,jint b,jlong c) {
    (void)cls;
    if(a<0||b<0||c<0)return 0;
    if(blood_thread_enter()!=0)return 0;
    uint64_t r=0;
    if(cmd==0)r=nd_chunk_size((uint64_t)a);
    else if(cmd==1)r=nd_chunk_count((uint64_t)a,(uint32_t)b);
    else if(cmd==2)r=(uint64_t)nd_valid_offset((uint64_t)a,(uint32_t)b,(uint64_t)c);
    else if(cmd==3)r=nd_chunk_len((uint64_t)a,(uint32_t)b,(uint64_t)c);
    int trap=blood_last_trap_code();blood_thread_leave();
    if(trap){jclass e=(*env)->FindClass(env,"java/lang/IllegalStateException");if(e)(*env)->ThrowNew(env,e,"Blood chunk planner trapped");return 0;}
    return (jlong)r;
}
