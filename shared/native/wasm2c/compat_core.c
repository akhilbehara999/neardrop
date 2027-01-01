/* ABI adapter to genuine Blood-compiled WASM, mechanically translated by WABT.
 * Does not reimplement any chunk arithmetic or offset validation logic. */
#include "neardropcore.h"
#include "ndplan.h"
#include "wasm-rt-impl.h"
#include "wasm-rt-exceptions.h"
#include <pthread.h>
#include <stdint.h>

static pthread_mutex_t g_mutex = PTHREAD_MUTEX_INITIALIZER;
static w2c_ndplan g_instance;
static int g_initialized;
static _Thread_local int32_t g_trap;
int32_t blood_thread_enter(void) {
    if (pthread_mutex_lock(&g_mutex) != 0) return -1;
    g_trap = 0;
    if (!g_initialized) {
        wasm_rt_init();
        int32_t trap = wasm_rt_impl_try();
        if (trap != WASM_RT_TRAP_NONE) {
            g_trap = trap;
            pthread_mutex_unlock(&g_mutex);
            return -1;
        }
        wasm2c_ndplan_instantiate(&g_instance);
        w2c_ndplan_0x5F_wasm_call_ctors(&g_instance);
        g_initialized = 1;
    }
    return 0;
}
void blood_thread_leave(void) { pthread_mutex_unlock(&g_mutex); }
int32_t blood_last_trap_code(void) { return g_trap; }
const char* blood_last_trap_msg(void) { return wasm_rt_strerror((wasm_rt_trap_t)g_trap); }
int32_t blood_cdylib_last_trap(void) { return g_trap; }

#define SAFE_CALL(expression) do {                                      \
    int trap = wasm_rt_impl_try();                                      \
    if (trap != WASM_RT_TRAP_NONE) { g_trap = trap; return 0; }          \
    g_trap = 0;                                                         \
    return (expression);                                               \
} while (0)
uint64_t nd_chunk_count(uint64_t total,uint32_t chunk) { SAFE_CALL(w2c_ndplan_nd_chunk_count(&g_instance,total,chunk)); }
uint32_t nd_chunk_len(uint64_t total,uint32_t chunk,uint64_t offset) { SAFE_CALL(w2c_ndplan_nd_chunk_len(&g_instance,total,chunk,offset)); }
uint32_t nd_chunk_size(uint64_t total) { SAFE_CALL(w2c_ndplan_nd_chunk_size(&g_instance,total)); }
int32_t nd_valid_offset(uint64_t total,uint32_t chunk,uint64_t offset) { SAFE_CALL((int32_t)w2c_ndplan_nd_valid_offset(&g_instance,total,chunk,offset)); }
