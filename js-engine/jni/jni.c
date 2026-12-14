/*
 * The bridge between the app and the engine in ../core: the entry points of JsNative.kt, and nothing else. Text
 * crosses as UTF-8 bytes. An answer is one byte, the status, followed by the text of the result (if any).
 */
#include <jni.h>
#include <stdlib.h>

#include "../core/engine.h"

static jbyteArray answer(JNIEnv *env, WcResult *r) {
    jbyteArray out = (*env)->NewByteArray(env, (jsize)r->length + 1);
    if (out) {
        jbyte first = (jbyte)r->status;
        (*env)->SetByteArrayRegion(env, out, 0, 1, &first);
        if (r->length) (*env)->SetByteArrayRegion(env, out, 1, (jsize)r->length, (const jbyte *)r->text);
    }
    wc_result_free(r);
    return out;
}

static jbyteArray no_memory(JNIEnv *env) {
    WcResult r = {WC_MEMORY, NULL, 0};
    return answer(env, &r);
}

static char *copy_bytes(JNIEnv *env, jbyteArray bytes, size_t *length) {
    jsize n = (*env)->GetArrayLength(env, bytes);
    char *s = malloc((size_t)n + 1);
    if (!s) return NULL;
    (*env)->GetByteArrayRegion(env, bytes, 0, n, (jbyte *)s);
    s[n] = 0;
    *length = (size_t)n;
    return s;
}

#define ENTRY(type, name) JNIEXPORT type JNICALL Java_com_whatcode_plugins_runtime_JsNative_##name

ENTRY(jlong, create)(JNIEnv *env, jclass type, jlong memory, jlong stack) {
    (void)env;
    (void)type;
    return (jlong)(intptr_t)wc_create((size_t)memory, (size_t)stack);
}

ENTRY(jbyteArray, prepare)(JNIEnv *env, jclass type, jlong handle, jbyteArray code, jlong timeout) {
    (void)type;
    size_t length;
    char *source = copy_bytes(env, code, &length);
    if (!source) return no_memory(env);
    WcResult r = wc_prepare((WcEngine *)(intptr_t)handle, source, length, timeout);
    free(source);
    return answer(env, &r);
}

ENTRY(jbyteArray, run)(JNIEnv *env, jclass type, jlong handle, jbyteArray code, jbyteArray name, jboolean module, jlong timeout) {
    (void)type;
    size_t length, name_length;
    char *source = copy_bytes(env, code, &length);
    char *file = copy_bytes(env, name, &name_length);
    if (!source || !file) {
        free(source);
        free(file);
        return no_memory(env);
    }
    WcResult r = wc_run((WcEngine *)(intptr_t)handle, source, length, file, module ? 1 : 0, timeout);
    free(source);
    free(file);
    return answer(env, &r);
}

ENTRY(jbyteArray, turn)(JNIEnv *env, jclass type, jlong handle, jbyteArray input, jlong timeout) {
    (void)type;
    size_t length;
    char *message = copy_bytes(env, input, &length);
    if (!message) return no_memory(env);
    WcResult r = wc_turn((WcEngine *)(intptr_t)handle, message, length, timeout);
    free(message);
    return answer(env, &r);
}

ENTRY(void, interrupt)(JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    wc_interrupt((WcEngine *)(intptr_t)handle);
}

ENTRY(jlong, memoryUsed)(JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    return (jlong)wc_memory_used((WcEngine *)(intptr_t)handle);
}

ENTRY(void, destroy)(JNIEnv *env, jclass type, jlong handle) {
    (void)env;
    (void)type;
    wc_destroy((WcEngine *)(intptr_t)handle);
}
