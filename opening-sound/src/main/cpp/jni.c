// SPDX-License-Identifier: AGPL-3.0-or-later
#include <jni.h>
#include <stdlib.h>

#include "olaf_find.h"

#define NAME(name) Java_com_nuvio_tv_openings_OlafNative_##name
#define PRINT ((Olaf_Print *)(intptr_t)print)
#define FINDER ((Olaf_Finder *)(intptr_t)finder)

enum { MOST_HITS = 64 };

static jbyteArray taken(JNIEnv *env, uint8_t *print, size_t bytes) {
    if (!print) return NULL;
    jbyteArray all = (*env)->NewByteArray(env, (jsize)bytes);
    if (all) (*env)->SetByteArrayRegion(env, all, 0, (jsize)bytes, (const jbyte *)print);
    free(print);
    return all;
}

JNIEXPORT jlong JNICALL NAME(newPrint)(JNIEnv *env, jobject self) {
    (void)env, (void)self;
    return (jlong)(intptr_t)olaf_print_new(1);
}

JNIEXPORT void JNICALL NAME(freePrint)(JNIEnv *env, jobject self, jlong print) {
    (void)env, (void)self;
    olaf_print_free(PRINT);
}

JNIEXPORT jboolean JNICALL NAME(hear)(JNIEnv *env, jobject self, jlong print, jfloatArray samples, jint offset, jint count) {
    (void)self;
    jfloat *sound = (*env)->GetFloatArrayElements(env, samples, NULL);
    if (!sound) return JNI_FALSE;
    bool goes_on = olaf_print_hear(PRINT, sound + offset, (size_t)count);
    (*env)->ReleaseFloatArrayElements(env, samples, sound, JNI_ABORT);
    return goes_on;
}

JNIEXPORT jbyteArray JNICALL NAME(cut)(JNIEnv *env, jobject self, jlong print, jdouble from, jdouble seconds, jint thinning) {
    (void)self;
    size_t bytes = 0;
    return taken(env, olaf_print_cut(PRINT, from, seconds, thinning, &bytes), bytes);
}

JNIEXPORT jbyteArray JNICALL NAME(join)(JNIEnv *env, jobject self, jobjectArray prints, jdoubleArray starts, jdouble seconds) {
    (void)self;
    jsize count = (*env)->GetArrayLength(env, prints);
    Olaf_Print_Part *parts = calloc((size_t)count + 1, sizeof *parts);
    jdouble *begins = (*env)->GetDoubleArrayElements(env, starts, NULL);
    uint8_t *whole = NULL;
    size_t bytes = 0;
    bool has_all = parts && begins;
    for (jsize i = 0; has_all && i < count; i++) {
        jbyteArray part = (*env)->GetObjectArrayElement(env, prints, i);
        jsize size = (*env)->GetArrayLength(env, part);
        uint8_t *copy = malloc((size_t)size + 1);
        if (copy) (*env)->GetByteArrayRegion(env, part, 0, size, (jbyte *)copy);
        (*env)->DeleteLocalRef(env, part);
        parts[i] = (Olaf_Print_Part){ .print = copy, .bytes = (size_t)size, .start = begins[i] };
        has_all = copy != NULL;
    }
    if (has_all) whole = olaf_print_join(parts, (size_t)count, seconds, &bytes);
    for (jsize i = 0; parts && i < count; i++) free((void *)parts[i].print);
    if (begins) (*env)->ReleaseDoubleArrayElements(env, starts, begins, JNI_ABORT);
    free(parts);
    return taken(env, whole, bytes);
}

JNIEXPORT jlong JNICALL NAME(newFinder)(JNIEnv *env, jobject self) {
    (void)env, (void)self;
    return (jlong)(intptr_t)olaf_finder_new();
}

JNIEXPORT void JNICALL NAME(freeFinder)(JNIEnv *env, jobject self, jlong finder) {
    (void)env, (void)self;
    olaf_finder_free(FINDER);
}

JNIEXPORT jboolean JNICALL NAME(add)(JNIEnv *env, jobject self, jlong finder, jint sound, jdouble start, jbyteArray known) {
    (void)self;
    jbyte *bytes = (*env)->GetByteArrayElements(env, known, NULL);
    if (!bytes) return JNI_FALSE;
    bool is_added = olaf_finder_add(FINDER, sound, start, (const uint8_t *)bytes, (size_t)(*env)->GetArrayLength(env, known));
    (*env)->ReleaseByteArrayElements(env, known, bytes, JNI_ABORT);
    return is_added;
}

JNIEXPORT void JNICALL NAME(jump)(JNIEnv *env, jobject self, jlong finder) {
    (void)env, (void)self;
    olaf_finder_jump(FINDER);
}

/// Writes two numbers for each hit into `found`, the sound and the time in it. Returns how many hits there are.
JNIEXPORT jint JNICALL NAME(look)(JNIEnv *env, jobject self, jlong finder, jlong print, jdouble from, jdouble seconds, jdoubleArray found) {
    (void)self;
    Olaf_Hit hits[MOST_HITS];
    size_t room = (size_t)(*env)->GetArrayLength(env, found) / 2;
    size_t count = olaf_finder_look(FINDER, PRINT, from, seconds, hits, room < MOST_HITS ? room : MOST_HITS);
    for (size_t i = 0; i < count; i++) (*env)->SetDoubleArrayRegion(env, found, (jsize)(2 * i), 2, (jdouble[]){ hits[i].sound, hits[i].time });
    return (jint)count;
}
