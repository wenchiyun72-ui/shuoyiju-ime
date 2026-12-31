#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

static char g_err[512] = "";

JNIEXPORT jlong JNICALL
Java_com_vengi_tinyasrime_Native_loadModel(JNIEnv *env, jclass cls, jstring asrPath, jstring vadPath) {
    const char *asr = (*env)->GetStringUTFChars(env, asrPath, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vadPath, NULL);
    g_err[0] = '\0';
    tinyasr_models *m = tinyasr_load_file(asr, vad, g_err, sizeof(g_err));
    if (m) tinyasr_set_threads(m, 3);
    (*env)->ReleaseStringUTFChars(env, asrPath, asr);
    (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    return (jlong)(intptr_t)m;
}

JNIEXPORT jstring JNICALL
Java_com_vengi_tinyasrime_Native_lastError(JNIEnv *env, jclass cls) {
    return (*env)->NewStringUTF(env, g_err);
}

JNIEXPORT jlong JNICALL
Java_com_vengi_tinyasrime_Native_newSession(JNIEnv *env, jclass cls, jlong model, jstring lang) {
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    g_err[0] = '\0';
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *)(intptr_t)model, l, NULL, 0, 0, g_err, sizeof(g_err));
    (*env)->ReleaseStringUTFChars(env, lang, l);
    return (jlong)(intptr_t)s;
}

JNIEXPORT jstring JNICALL
Java_com_vengi_tinyasrime_Native_push(JNIEnv *env, jclass cls, jlong session, jfloatArray pcm, jint n) {
    jfloat *buf = (*env)->GetFloatArrayElements(env, pcm, NULL);
    const char *json = tinyasr_session_push((tinyasr_session *)(intptr_t)session, buf, (size_t)n);
    jstring out = (*env)->NewStringUTF(env, json ? json : "[]");
    (*env)->ReleaseFloatArrayElements(env, pcm, buf, JNI_ABORT);
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_vengi_tinyasrime_Native_finish(JNIEnv *env, jclass cls, jlong session) {
    const char *json = tinyasr_session_finish((tinyasr_session *)(intptr_t)session);
    return (*env)->NewStringUTF(env, json ? json : "[]");
}

JNIEXPORT void JNICALL
Java_com_vengi_tinyasrime_Native_freeSession(JNIEnv *env, jclass cls, jlong session) {
    tinyasr_session_free((tinyasr_session *)(intptr_t)session);
}

JNIEXPORT void JNICALL
Java_com_vengi_tinyasrime_Native_freeModel(JNIEnv *env, jclass cls, jlong model) {
    tinyasr_free((tinyasr_models *)(intptr_t)model);
}
