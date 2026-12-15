/*
 * libccnckokoro.so: Java's way into onnxruntime (dev.ccnc.voice.Kokoro) to run the Kokoro voice, in place of
 * onnxruntime's own Java classes (which need Android 5.0). The model is read straight out of the APK, where it is
 * stored uncompressed, so it isn't copied into the app's files.
 */
#include <android/log.h>
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#include "onnxruntime_c_api.h"

#define TAG "ccncVoice"
#define J(name) Java_dev_ccnc_voice_Kokoro_##name

static const OrtApi *ort;
static OrtEnv *ort_env;

/* true when it worked; otherwise logs why */
static int ok(OrtStatus *st, const char *what) {
    if (st == NULL) return 1;
    __android_log_print(ANDROID_LOG_ERROR, TAG, "voice: %s: %s", what, ort->GetErrorMessage(st));
    ort->ReleaseStatus(st);
    return 0;
}

/* The voice at [offset, offset + length) of the open file fd (the APK): a session handle, or 0. */
JNIEXPORT jlong JNICALL J(open)(JNIEnv *env, jclass c, jint fd, jlong offset, jlong length, jint threads) {
    if (ort == NULL) {
        const OrtApiBase *base = OrtGetApiBase();
        ort = base ? base->GetApi(ORT_API_VERSION) : NULL;
        if (ort == NULL) { __android_log_print(ANDROID_LOG_ERROR, TAG, "voice: onnxruntime API %d missing", ORT_API_VERSION); return 0; }
    }
    if (ort_env == NULL && !ok(ort->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "ccnc", &ort_env), "start")) return 0;
    if (offset < 0 || length <= 0) return 0;

    long page = sysconf(_SC_PAGESIZE);
    off_t start = (off_t) (offset - offset % page);
    size_t skip = (size_t) (offset - start), size = (size_t) length + skip;
    void *map = mmap(NULL, size, PROT_READ, MAP_PRIVATE, fd, start);
    if (map == MAP_FAILED) { __android_log_print(ANDROID_LOG_ERROR, TAG, "voice: can't map the model"); return 0; }

    OrtSessionOptions *o = NULL;
    OrtSession *s = NULL;
    if (ok(ort->CreateSessionOptions(&o), "options")) {
        ok(ort->SetIntraOpNumThreads(o, threads > 0 ? threads : 1), "threads");
        ok(ort->SetInterOpNumThreads(o, 1), "threads");
        ok(ort->SetSessionGraphOptimizationLevel(o, ORT_ENABLE_ALL), "optimise");
        /* the model's bytes are copied into the session, so the mapping can go once it's made */
        ok(ort->CreateSessionFromArray(ort_env, (const char *) map + skip, (size_t) length, o, &s), "load");
        ort->ReleaseSessionOptions(o);
    }
    munmap(map, size);
    return (jlong) (intptr_t) s;
}

JNIEXPORT void JNICALL J(close)(JNIEnv *env, jclass c, jlong h) {
    if (h != 0 && ort != NULL) ort->ReleaseSession((OrtSession *) (intptr_t) h);
}

/* Kokoro's output is roughly -1..1: as 16-bit samples, with the silence before and after cut to TRIM_KEEP samples the
 * same way tts/prerender.py does it, so sounds made here and on the computer match. */
#define TRIM_LEVEL 0.003f
#define TRIM_KEEP 1200   /* 50 ms at 24 kHz */

/* The tokens said (with the 0 at each end) in this style (256 floats): 16-bit samples at 24 kHz; null on failure. */
JNIEXPORT jshortArray JNICALL J(speak)(JNIEnv *env, jclass c, jlong h, jlongArray tokens, jfloatArray style, jfloat speed) {
    if (h == 0 || tokens == NULL || style == NULL || (*env)->GetArrayLength(env, style) != 256) return NULL;
    OrtSession *s = (OrtSession *) (intptr_t) h;
    jsize n = (*env)->GetArrayLength(env, tokens);
    if (n <= 2) return NULL;
    int64_t *ids = malloc(sizeof(int64_t) * (size_t) n);
    if (ids == NULL) return NULL;
    (*env)->GetLongArrayRegion(env, tokens, 0, n, (jlong *) ids);
    float st[256];
    (*env)->GetFloatArrayRegion(env, style, 0, 256, st);
    float sp = speed;
    int64_t shape_ids[2] = { 1, n }, shape_style[2] = { 1, 256 }, shape_one[1] = { 1 };

    jshortArray out = NULL;
    OrtMemoryInfo *mem = NULL;
    OrtValue *in[3] = { NULL, NULL, NULL }, *audio = NULL;
    if (!ok(ort->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mem), "memory")) goto done;
    if (!ok(ort->CreateTensorWithDataAsOrtValue(mem, ids, sizeof(int64_t) * (size_t) n, shape_ids, 2,
            ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &in[0]), "input")) goto done;
    if (!ok(ort->CreateTensorWithDataAsOrtValue(mem, st, sizeof st, shape_style, 2,
            ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in[1]), "input")) goto done;
    if (!ok(ort->CreateTensorWithDataAsOrtValue(mem, &sp, sizeof sp, shape_one, 1,
            ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in[2]), "input")) goto done;
    {
        const char *names_in[3] = { "tokens", "style", "speed" }, *names_out[1] = { "audio" };
        if (!ok(ort->Run(s, NULL, names_in, (const OrtValue *const *) in, 3, names_out, 1, &audio), "speak")) goto done;
    }
    {
        float *f = NULL;
        OrtTensorTypeAndShapeInfo *info = NULL;
        size_t samples = 0;
        if (!ok(ort->GetTensorMutableData(audio, (void **) &f), "output")) goto done;
        if (!ok(ort->GetTensorTypeAndShape(audio, &info), "output")) goto done;
        ok(ort->GetTensorShapeElementCount(info, &samples), "output");
        ort->ReleaseTensorTypeAndShapeInfo(info);
        if (samples == 0 || samples > 0x7fffffff) goto done;
        size_t first = 0, last = samples;
        while (first < samples && (f[first] < TRIM_LEVEL && f[first] > -TRIM_LEVEL)) first++;
        while (last > first && (f[last - 1] < TRIM_LEVEL && f[last - 1] > -TRIM_LEVEL)) last--;
        if (first >= last) goto done;
        first = first > TRIM_KEEP ? first - TRIM_KEEP : 0;
        last = last + TRIM_KEEP < samples ? last + TRIM_KEEP : samples;
        size_t len = last - first;
        short *pcm = malloc(sizeof(short) * len);
        if (pcm == NULL) goto done;
        for (size_t i = 0; i < len; i++) {
            float v = f[first + i] * 32767.0f;
            pcm[i] = (short) (v > 32767.0f ? 32767 : v < -32768.0f ? -32768 : v);
        }
        out = (*env)->NewShortArray(env, (jsize) len);
        if (out != NULL) (*env)->SetShortArrayRegion(env, out, 0, (jsize) len, pcm);
        free(pcm);
    }
done:
    for (int i = 0; i < 3; i++) if (in[i] != NULL) ort->ReleaseValue(in[i]);
    if (audio != NULL) ort->ReleaseValue(audio);
    if (mem != NULL) ort->ReleaseMemoryInfo(mem);
    free(ids);
    return out;
}
