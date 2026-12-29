// The way between Blood and `com.zlo.mobile.blood.Bridge`: orders out of the drawing thread, jobs on
// worker threads, and the requests those make.
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <string.h>

static JavaVM *vm;
static jclass bridge;
static jmethodID call, ask;

// Exported by main.blood: takes a boxed job, answers a boxed result.
extern uint64_t zlo_phone_work(uint64_t job);

static jlong work(JNIEnv *env, jclass cls, jlong job) {
    (void)env; (void)cls;
    return (jlong)zlo_phone_work((uint64_t)job);
}

// Where the garden's compiled shader is kept between two starts; told before the first frame.
extern void blood_android_scene_cache(const char *path);
static void keep(JNIEnv *env, jclass cls, jstring path) {
    (void)cls;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p) return;
    blood_android_scene_cache(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
}

int32_t zlo_phone_register(uint64_t java_vm) {
    vm = (JavaVM *)(uintptr_t)java_vm;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass found = (*env)->FindClass(env, "com/zlo/mobile/blood/Bridge");
    if (!found) return JNI_ERR;
    bridge = (*env)->NewGlobalRef(env, found);
    call = (*env)->GetStaticMethodID(env, bridge, "call", "(IJ[B[B)V");
    ask = (*env)->GetStaticMethodID(env, bridge, "ask", "([B[B[B[B[B[BJ[B)[B");
    const JNINativeMethod methods[] = {{"work", "(J)J", work}, {"keep", "(Ljava/lang/String;)V", keep}};
    if (!call || !ask || (*env)->RegisterNatives(env, bridge, methods, 2) != JNI_OK) return JNI_ERR;
    return JNI_VERSION_1_6;
}

static JNIEnv *here(void) {
    JNIEnv *env = NULL;
    return vm && (*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK ? env : NULL;
}

static jbyteArray bytes(JNIEnv *env, const uint8_t *p, size_t n) {
    jbyteArray out = (*env)->NewByteArray(env, (jsize)n);
    if (out && n) (*env)->SetByteArrayRegion(env, out, 0, (jsize)n, (const jbyte *)p);
    return out;
}

static int threw(JNIEnv *env) {
    if (!(*env)->ExceptionCheck(env)) return 0;
    (*env)->ExceptionDescribe(env);
    (*env)->ExceptionClear(env);
    return 1;
}

// Always on the view's render thread, which Java made and so is attached.
void zlo_phone_call(uint32_t op, uint64_t id, const uint8_t *a, size_t an, const uint8_t *b, size_t bn) {
    JNIEnv *env = here();
    if (!env) return;
    jbyteArray ja = bytes(env, a, an), jb = bytes(env, b, bn);
    if (ja && jb) (*env)->CallStaticVoidMethod(env, bridge, call, (jint)op, (jlong)id, ja, jb);
    threw(env);
    if (ja) (*env)->DeleteLocalRef(env, ja);
    if (jb) (*env)->DeleteLocalRef(env, jb);
}

// The last answer on this worker thread, until it is taken or the next one comes.
static _Thread_local jbyteArray held;

int64_t zlo_phone_ask(const uint8_t *e, size_t en, const uint8_t *m, size_t mn, const uint8_t *p, size_t pn,
                      const uint8_t *k, size_t kn, const uint8_t *b, size_t bn, const uint8_t *h, size_t hn,
                      uint64_t timeout_ms, uint8_t *meta, size_t metan) {
    JNIEnv *env = here();
    if (!env) return -1;
    if (held) { (*env)->DeleteLocalRef(env, held); held = NULL; }
    if ((*env)->PushLocalFrame(env, 12) != 0) { threw(env); return -1; }
    jbyteArray jm = bytes(env, meta, metan);
    jbyteArray out = jm ? (*env)->CallStaticObjectMethod(env, bridge, ask, bytes(env, e, en), bytes(env, m, mn), bytes(env, p, pn),
                                                         bytes(env, k, kn), bytes(env, b, bn), bytes(env, h, hn), (jlong)timeout_ms, jm) : NULL;
    if (threw(env)) out = NULL;
    if (jm) (*env)->GetByteArrayRegion(env, jm, 0, (jsize)metan, (jbyte *)meta);
    held = (*env)->PopLocalFrame(env, out);
    if (!held) return -1;
    int64_t n = (*env)->GetArrayLength(env, held);
    uint32_t status;
    memcpy(&status, meta, 4);
    // No status: the body is what went wrong, in words.
    return status ? n : -n - 1;
}

int64_t zlo_phone_take(uint8_t *out, size_t cap) {
    JNIEnv *env = here();
    if (!env || !held) return 0;
    jsize n = (*env)->GetArrayLength(env, held);
    if ((size_t)n > cap) n = (jsize)cap;
    (*env)->GetByteArrayRegion(env, held, 0, n, (jbyte *)out);
    (*env)->DeleteLocalRef(env, held);
    held = NULL;
    return n;
}
