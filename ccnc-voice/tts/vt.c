/*
 * libvt.so: the C library functions onnxruntime's prebuilt libonnxruntime.so (built for Android 5.0) needs that
 * Android 4.4 (API 19) doesn't have. It is jni/vc.c, Vosk's shim, compiled in unchanged, plus the few onnxruntime
 * needs on top. build.sh points libonnxruntime.so at libvt.so in place of liblog.so (jni/needed.py), because the 4.4
 * linker only looks in a library's own DT_NEEDED list. A library of its own rather than libvc.so so the Vosk shim is
 * left alone.
 *
 * After changing this file, check what it imports (llvm-nm -D --undefined-only) against bionic's API 19 list.
 */
#include "../jni/vc.c"

#include <ctype.h>
#include <unistd.h>

/* ---- logging: onnxruntime asks for liblog by our name. Written through __android_log_buf_write (in 4.4's liblog),
 *      not liblog's own names, which in here would find these same functions again. vc.c's __android_log_print and
 *      android_set_abort_message end up here too. ---- */
EXPORT int __android_log_write(int prio, const char *tag, const char *msg) {
    return __android_log_buf_write(LOG_ID_MAIN, prio, tag, msg ? msg : "");
}

EXPORT int __android_log_vprint(int prio, const char *tag, const char *fmt, va_list ap) {
    char buf[1024];
    if (fmt == NULL) buf[0] = 0;
    else vsnprintf(buf, sizeof buf, fmt, ap);
    return __android_log_buf_write(LOG_ID_MAIN, prio, tag, buf);
}

/* ---- FORTIFY's read: the check the compiler couldn't make ---- */
EXPORT ssize_t __read_chk(int fd, void *buf, size_t count, size_t buf_size) {
    if (count > buf_size) {
        __android_log_buf_write(LOG_ID_MAIN, ANDROID_LOG_FATAL, "libc", "read: prevented write past end of buffer");
        abort();
    }
    return read(fd, buf, count);
}

/* ---- character classes "in a locale": only "C" exists. The NDK's headers have these as inline functions, so ours
 *      have other C names and are exported under the real ones. ---- */
#define CTYPE_L(name, plain) \
    EXPORT int vt_##name(int c, loc_t l) __asm__(#name); \
    EXPORT int vt_##name(int c, loc_t l) { (void) l; return plain(c); }
CTYPE_L(isdigit_l, isdigit)
CTYPE_L(islower_l, islower)
CTYPE_L(isupper_l, isupper)
CTYPE_L(isxdigit_l, isxdigit)
CTYPE_L(tolower_l, tolower)
CTYPE_L(toupper_l, toupper)

/* ---- signals: a header inline before Android 5.0 ---- */
EXPORT int sigfillset(sigset_t *set) {
    if (set == NULL) { errno = EINVAL; return -1; }
    memset(set, 0xff, sizeof *set);
    return 0;
}
