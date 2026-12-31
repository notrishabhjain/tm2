/* The bridge between TaskMind and TinyASR (offline transcription of calls).
 * Built by scripts/build-tinyasr.sh. Kotlin side: data/asr/TinyAsrNative.kt. */
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"
#include "tinylid.h"

typedef struct {
    tinyasr_models *hi, *en;
    TinylidModel *lid;
} engine;

typedef struct {
    char *data;
    size_t len, cap;
} buffer;

static int append(buffer *b, const char *s) {
    size_t n = strlen(s);
    if (b->len + n + 2 > b->cap) {
        size_t cap = (b->len + n + 2) * 2;
        char *grown = realloc(b->data, cap);
        if (!grown) return 0;
        b->data = grown;
        b->cap = cap;
    }
    memcpy(b->data + b->len, s, n);
    b->len += n;
    b->data[b->len++] = '\n';
    return 1;
}

static uint8_t *slurp(const char *path, size_t *len) {
    FILE *f = fopen(path, "rb");
    if (!f) return NULL;
    uint8_t *data = NULL;
    if (fseek(f, 0, SEEK_END) == 0) {
        long size = ftell(f);
        rewind(f);
        if (size > 0 && (data = malloc((size_t)size)) != NULL) {
            if (fread(data, 1, (size_t)size, f) == (size_t)size) *len = (size_t)size;
            else { free(data); data = NULL; }
        }
    }
    fclose(f);
    return data;
}

static void release(engine *e) {
    if (!e) return;
    tinyasr_free(e->hi);
    tinyasr_free(e->en);
    tinylid_free(e->lid);
    free(e);
}

JNIEXPORT jlong JNICALL Java_com_taskmind_data_asr_TinyAsrNative_open(
    JNIEnv *env, jobject self, jstring jhi, jstring jen, jstring jvad, jstring jlid) {
    (void)self;
    char err[512];
    const char *hi = (*env)->GetStringUTFChars(env, jhi, NULL);
    const char *en = (*env)->GetStringUTFChars(env, jen, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, jvad, NULL);
    const char *lid = (*env)->GetStringUTFChars(env, jlid, NULL);
    engine *e = calloc(1, sizeof *e);
    if (e && hi && en && vad && lid) {
        size_t lid_len = 0, vad_len = 0;
        uint8_t *lid_data = slurp(lid, &lid_len);
        uint8_t *vad_data = slurp(vad, &vad_len);
        e->hi = tinyasr_load_file(hi, vad, err, sizeof err);
        e->en = tinyasr_load_file(en, vad, err, sizeof err);
        if (lid_data) e->lid = tinylid_load(lid_data, lid_len);
        if (e->lid && vad_data) tinylid_set_vad(e->lid, vad_data, vad_len);
        free(lid_data);
        free(vad_data);
    }
    if (hi) (*env)->ReleaseStringUTFChars(env, jhi, hi);
    if (en) (*env)->ReleaseStringUTFChars(env, jen, en);
    if (vad) (*env)->ReleaseStringUTFChars(env, jvad, vad);
    if (lid) (*env)->ReleaseStringUTFChars(env, jlid, lid);
    if (e && (!e->hi || !e->en || !e->lid)) {
        release(e);
        e = NULL;
    }
    return (jlong)(intptr_t)e;
}

/* One stretch of speech (16 kHz mono, -1..1): picks Hindi or English for it, then reads it.
 * Returns UTF-8 bytes, one JSON array of {"text",...} per line, or null on failure. */
JNIEXPORT jbyteArray JNICALL Java_com_taskmind_data_asr_TinyAsrNative_read(
    JNIEnv *env, jobject self, jlong handle, jfloatArray jpcm) {
    (void)self;
    engine *e = (engine *)(intptr_t)handle;
    if (!e) return NULL;
    jsize n = (*env)->GetArrayLength(env, jpcm);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, jpcm, NULL);
    if (!pcm) return NULL;

    char lang[32], err[512];
    float p;
    if (tinylid_detect(e->lid, pcm, (size_t)n, "hi,en", lang, sizeof lang, &p) != 1) strcpy(lang, "hi");
    tinyasr_file *f = tinyasr_file_new(strcmp(lang, "en") ? e->hi : e->en, lang, 4, err, sizeof err);

    jbyteArray result = NULL;
    if (f) {
        buffer out = {0};
        const char *json;
        int ok = 1;
        tinyasr_file_push(f, pcm, (size_t)n);
        while (ok && (json = tinyasr_file_next(f))) ok = append(&out, json);
        tinyasr_file_finish(f);
        while (ok && (json = tinyasr_file_next(f))) ok = append(&out, json);
        tinyasr_file_free(f);
        if (ok && (result = (*env)->NewByteArray(env, (jsize)out.len)) != NULL && out.len > 0) {
            (*env)->SetByteArrayRegion(env, result, 0, (jsize)out.len, (const jbyte *)out.data);
        }
        free(out.data);
    }
    (*env)->ReleaseFloatArrayElements(env, jpcm, pcm, JNI_ABORT);
    return result;
}

JNIEXPORT void JNICALL Java_com_taskmind_data_asr_TinyAsrNative_close(JNIEnv *env, jobject self, jlong handle) {
    (void)env;
    (void)self;
    release((engine *)(intptr_t)handle);
}
