/*
 * libccncvosk.so: Java's way into Vosk (dev.ccnc.voice.Vosk), in place of Vosk's own Java classes, which need JNA and
 * Android 5.0. Only the few calls ccNC Voice uses.
 */
#include <jni.h>
#include <stdlib.h>

typedef struct VoskModel VoskModel;
typedef struct VoskRecognizer VoskRecognizer;
VoskModel *vosk_model_new(const char *path);
void vosk_model_free(VoskModel *m);
VoskRecognizer *vosk_recognizer_new(VoskModel *m, float rate);
VoskRecognizer *vosk_recognizer_new_grm(VoskModel *m, float rate, const char *grammar);
int vosk_recognizer_accept_waveform_s(VoskRecognizer *r, const short *data, int length);
const char *vosk_recognizer_partial_result(VoskRecognizer *r);
const char *vosk_recognizer_result(VoskRecognizer *r);
const char *vosk_recognizer_final_result(VoskRecognizer *r);
void vosk_recognizer_reset(VoskRecognizer *r);
void vosk_recognizer_free(VoskRecognizer *r);
void vosk_set_log_level(int level);

#define J(name) Java_dev_ccnc_voice_Vosk_##name
#define M(h) ((VoskModel *) (intptr_t) (h))
#define R(h) ((VoskRecognizer *) (intptr_t) (h))

JNIEXPORT void JNICALL J(logLevel)(JNIEnv *env, jclass c, jint level) { vosk_set_log_level(level); }

JNIEXPORT jlong JNICALL J(model)(JNIEnv *env, jclass c, jstring path) {
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p == NULL) return 0;
    VoskModel *m = vosk_model_new(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
    return (jlong) (intptr_t) m;
}

JNIEXPORT void JNICALL J(freeModel)(JNIEnv *env, jclass c, jlong m) { if (m) vosk_model_free(M(m)); }

/* grammar: a JSON list of phrases, or null for the model's whole vocabulary */
JNIEXPORT jlong JNICALL J(recognizer)(JNIEnv *env, jclass c, jlong m, jfloat rate, jstring grammar) {
    if (!m) return 0;
    if (grammar == NULL) return (jlong) (intptr_t) vosk_recognizer_new(M(m), rate);
    const char *g = (*env)->GetStringUTFChars(env, grammar, NULL);
    if (g == NULL) return 0;
    VoskRecognizer *r = vosk_recognizer_new_grm(M(m), rate, g);
    (*env)->ReleaseStringUTFChars(env, grammar, g);
    return (jlong) (intptr_t) r;
}

/* true when the speaker has stopped: result() then holds the sentence */
JNIEXPORT jboolean JNICALL J(accept)(JNIEnv *env, jclass c, jlong r, jshortArray buf, jint n) {
    if (!r || n <= 0) return JNI_FALSE;
    jshort *d = (*env)->GetShortArrayElements(env, buf, NULL);
    if (d == NULL) return JNI_FALSE;
    int done = vosk_recognizer_accept_waveform_s(R(r), d, n);
    (*env)->ReleaseShortArrayElements(env, buf, d, JNI_ABORT);
    return done > 0 ? JNI_TRUE : JNI_FALSE;
}

static jstring str(JNIEnv *env, const char *s) { return s ? (*env)->NewStringUTF(env, s) : NULL; }

JNIEXPORT jstring JNICALL J(partial)(JNIEnv *env, jclass c, jlong r) { return r ? str(env, vosk_recognizer_partial_result(R(r))) : NULL; }
JNIEXPORT jstring JNICALL J(result)(JNIEnv *env, jclass c, jlong r) { return r ? str(env, vosk_recognizer_result(R(r))) : NULL; }
JNIEXPORT jstring JNICALL J(finalResult)(JNIEnv *env, jclass c, jlong r) { return r ? str(env, vosk_recognizer_final_result(R(r))) : NULL; }
JNIEXPORT void JNICALL J(reset)(JNIEnv *env, jclass c, jlong r) { if (r) vosk_recognizer_reset(R(r)); }
JNIEXPORT void JNICALL J(free)(JNIEnv *env, jclass c, jlong r) { if (r) vosk_recognizer_free(R(r)); }
