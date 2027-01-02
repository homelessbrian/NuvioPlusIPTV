// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>
#include <stdlib.h>

#include "themeprint_find.h"

#define NAME(name) Java_com_nuvio_tv_themeprint_SoundNative_##name
#define PRINT ((Themeprint *)(intptr_t)print)
#define FINDER ((Themeprint_Finder *)(intptr_t)finder)

enum { MOST_HITS = 64, EACH = 4 };

static jbyteArray taken(JNIEnv *env, uint8_t *print, size_t bytes) {
    if (!print) return NULL;
    jbyteArray all = (*env)->NewByteArray(env, (jsize)bytes);
    if (all) (*env)->SetByteArrayRegion(env, all, 0, (jsize)bytes, (const jbyte *)print);
    free(print);
    return all;
}

JNIEXPORT jlong JNICALL NAME(newPrint)(JNIEnv *env, jobject self) {
    (void)env, (void)self;
    return (jlong)(intptr_t)themeprint_new();
}

JNIEXPORT void JNICALL NAME(freePrint)(JNIEnv *env, jobject self, jlong print) {
    (void)env, (void)self;
    themeprint_free(PRINT);
}

JNIEXPORT jboolean JNICALL NAME(hear)(JNIEnv *env, jobject self, jlong print, jfloatArray samples, jint offset, jint count) {
    (void)self;
    jfloat *sound = (*env)->GetFloatArrayElements(env, samples, NULL);
    if (!sound) return JNI_FALSE;
    bool goes_on = themeprint_hear(PRINT, sound + offset, (size_t)count);
    (*env)->ReleaseFloatArrayElements(env, samples, sound, JNI_ABORT);
    return goes_on;
}

JNIEXPORT jbyteArray JNICALL NAME(cut)(JNIEnv *env, jobject self, jlong print, jdouble from, jdouble seconds) {
    (void)self;
    size_t bytes = 0;
    return taken(env, themeprint_cut(PRINT, from, seconds, &bytes), bytes);
}

JNIEXPORT jlong JNICALL NAME(newFinder)(JNIEnv *env, jobject self) {
    (void)env, (void)self;
    return (jlong)(intptr_t)themeprint_finder_new();
}

JNIEXPORT void JNICALL NAME(freeFinder)(JNIEnv *env, jobject self, jlong finder) {
    (void)env, (void)self;
    themeprint_finder_free(FINDER);
}

JNIEXPORT jboolean JNICALL NAME(add)(JNIEnv *env, jobject self, jlong finder, jint sound, jdouble start, jbyteArray known) {
    (void)self;
    jbyte *bytes = (*env)->GetByteArrayElements(env, known, NULL);
    if (!bytes) return JNI_FALSE;
    bool is_added = themeprint_finder_add(FINDER, sound, start, (const uint8_t *)bytes, (size_t)(*env)->GetArrayLength(env, known));
    (*env)->ReleaseByteArrayElements(env, known, bytes, JNI_ABORT);
    return is_added;
}

JNIEXPORT void JNICALL NAME(jump)(JNIEnv *env, jobject self, jlong finder) {
    (void)env, (void)self;
    themeprint_finder_jump(FINDER);
}

/// Writes four numbers for each hit into `found`: the sound, the time in it, the share that agrees and the speed. Returns how many hits there are.
JNIEXPORT jint JNICALL NAME(look)(JNIEnv *env, jobject self, jlong finder, jlong print, jdouble from, jdouble seconds, jdoubleArray found) {
    (void)self;
    Themeprint_Hit hits[MOST_HITS];
    size_t room = (size_t)(*env)->GetArrayLength(env, found) / EACH;
    size_t count = themeprint_finder_look(FINDER, PRINT, from, seconds, hits, room < MOST_HITS ? room : MOST_HITS);
    for (size_t i = 0; i < count; i++) {
        (*env)->SetDoubleArrayRegion(env, found, (jsize)(EACH * i), EACH, (jdouble[]){ hits[i].sound, hits[i].time, hits[i].share, hits[i].speed });
    }
    return (jint)count;
}
