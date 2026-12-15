/*
 * libvc.so: the C library functions Vosk's prebuilt libvosk.so (built for Android 5.0) needs that Android 4.4 (API 19)
 * doesn't have. build.sh points libvosk.so at this library in place of liblog.so (the names are the same length), so
 * the 4.4 linker, which only looks in a library's own DT_NEEDED list, finds these here. Log calls are passed on to the
 * real liblog.
 *
 * Android 4.4 only has the "C" locale and one-byte characters, so the locale functions ignore the locale they're given
 * and MB_CUR_MAX is 1. Every function here only uses what 4.4's libc already has: build.sh can't check that, so after
 * changing this file check the imports (llvm-nm -D --undefined-only) against bionic's API 19 list.
 */
#include <android/log.h>
#include <errno.h>
#include <float.h>
#include <math.h>
#include <limits.h>
#include <locale.h>
#include <signal.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <wchar.h>
#include <wctype.h>
#include <xlocale.h>

#define EXPORT __attribute__((visibility("default")))
typedef locale_t loc_t;   /* ours is a dummy: only "C" exists */

/* ---- logging: libvosk asks for liblog by our name ---- */
EXPORT int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    int r = __android_log_vprint(prio, tag, fmt, ap);
    va_end(ap);
    return r;
}

/* ---- stdio streams: variables since API 23, on 4.4 they were macros for __sF[0..2] ---- */
#undef stdin
#undef stdout
#undef stderr   /* below API 23 the headers make these macros for __sF */
EXPORT FILE *stdin = &__sF[0];
EXPORT FILE *stdout = &__sF[1];
EXPORT FILE *stderr = &__sF[2];

/* the reason for an abort (an uncaught C++ exception, say): into the log, since 4.4's libc can't keep it */
EXPORT void android_set_abort_message(const char *msg) { if (msg) __android_log_write(ANDROID_LOG_FATAL, "libc", msg); }

/* ---- locales: only "C" ---- */
static int the_locale;
#define DUMMY ((loc_t) &the_locale)
#define GLOBAL ((loc_t) -1L)   /* LC_GLOBAL_LOCALE */

EXPORT loc_t newlocale(int mask, const char *name, loc_t base) {
    (void) mask; (void) base;
    if (name == NULL) { errno = EINVAL; return NULL; }
    if (name[0] && strcmp(name, "C") != 0 && strcmp(name, "POSIX") != 0 && strcmp(name, "C.UTF-8") != 0
            && strcmp(name, "en_US.UTF-8") != 0) { errno = ENOENT; return NULL; }
    return DUMMY;
}
EXPORT void freelocale(loc_t l) { (void) l; }
EXPORT loc_t uselocale(loc_t l) { (void) l; return GLOBAL; }

EXPORT struct lconv *localeconv(void) {
    static struct lconv c = {
        .decimal_point = ".", .thousands_sep = "", .grouping = "", .int_curr_symbol = "", .currency_symbol = "",
        .mon_decimal_point = "", .mon_thousands_sep = "", .mon_grouping = "", .positive_sign = "", .negative_sign = "",
        .int_frac_digits = CHAR_MAX, .frac_digits = CHAR_MAX, .p_cs_precedes = CHAR_MAX, .p_sep_by_space = CHAR_MAX,
        .n_cs_precedes = CHAR_MAX, .n_sep_by_space = CHAR_MAX, .p_sign_posn = CHAR_MAX, .n_sign_posn = CHAR_MAX,
        .int_p_cs_precedes = CHAR_MAX, .int_p_sep_by_space = CHAR_MAX, .int_n_cs_precedes = CHAR_MAX,
        .int_n_sep_by_space = CHAR_MAX, .int_p_sign_posn = CHAR_MAX, .int_n_sign_posn = CHAR_MAX,
    };
    return &c;
}

EXPORT size_t __ctype_get_mb_cur_max(void) { return 1; }

#define WL(name) EXPORT int name##_l(wint_t c, loc_t l) { (void) l; return name(c); }
WL(iswalpha) WL(iswcntrl) WL(iswdigit) WL(iswlower) WL(iswprint) WL(iswpunct) WL(iswspace) WL(iswupper)
WL(iswxdigit)
EXPORT int iswblank_l(wint_t c, loc_t l) { (void) l; return c == ' ' || c == '\t'; }   /* no iswblank on 4.4 */
EXPORT wint_t towlower_l(wint_t c, loc_t l) { (void) l; return towlower(c); }
EXPORT wint_t towupper_l(wint_t c, loc_t l) { (void) l; return towupper(c); }

EXPORT int strcoll_l(const char *a, const char *b, loc_t l) { (void) l; return strcoll(a, b); }
EXPORT size_t strxfrm_l(char *d, const char *s, size_t n, loc_t l) { (void) l; return strxfrm(d, s, n); }
EXPORT int wcscoll_l(const wchar_t *a, const wchar_t *b, loc_t l) { (void) l; return wcscoll(a, b); }
EXPORT size_t wcsxfrm_l(wchar_t *d, const wchar_t *s, size_t n, loc_t l) { (void) l; return wcsxfrm(d, s, n); }
EXPORT size_t strftime_l(char *s, size_t n, const char *f, const struct tm *t, loc_t l) { (void) l; return strftime(s, n, f, t); }

/* ---- numbers (long double is double on 32-bit ARM, so double conversions are exact) ---- */
/* double to float, with ERANGE as a real strtof gives (a cast of an out-of-range double isn't defined in C) */
static float to_float(double d) {
    if (fabs(d) > FLT_MAX && !isinf(d)) { errno = ERANGE; return d > 0 ? HUGE_VALF : -HUGE_VALF; }
    if (d != 0 && fabs(d) < FLT_MIN) errno = ERANGE;
    return (float) d;
}
EXPORT float strtof(const char *s, char **end) { return to_float(strtod(s, end)); }
EXPORT long double strtold(const char *s, char **end) { return strtod(s, end); }
EXPORT long double strtold_l(const char *s, char **end, loc_t l) { (void) l; return strtod(s, end); }
EXPORT long long strtoll_l(const char *s, char **end, int base, loc_t l) { (void) l; return strtoll(s, end, base); }
EXPORT unsigned long long strtoull_l(const char *s, char **end, int base, loc_t l) { (void) l; return strtoull(s, end, base); }


/* wide to narrow, ASCII only (a number never has anything else); returns how many characters were copied */
static size_t narrow(const wchar_t *s, char *buf, size_t cap) {
    size_t i = 0;
    while (i + 1 < cap && s[i] > 0 && s[i] < 128) { buf[i] = (char) s[i]; i++; }
    buf[i] = 0;
    return i;
}
/* 4.4's wide number functions read the wide string as bytes: narrow it first. libvosk takes wcstod, wcstol and wcstoul
   from libc too, so on 32-bit (the car) libvc replaces those as well. */
static double wtod(const wchar_t *s, wchar_t **end) {
    char buf[128], *e;
    narrow(s, buf, sizeof buf);
    double v = strtod(buf, &e);
    if (end) *end = (wchar_t *) s + (e - buf);
    return v;
}
EXPORT float wcstof(const wchar_t *s, wchar_t **end) { return to_float(wtod(s, end)); }
EXPORT long double wcstold(const wchar_t *s, wchar_t **end) { return wtod(s, end); }
#ifndef __LP64__
EXPORT double wcstod(const wchar_t *s, wchar_t **end) { return wtod(s, end); }
EXPORT long wcstol(const wchar_t *s, wchar_t **end, int base) {
    char buf[128], *e;
    narrow(s, buf, sizeof buf);
    long v = strtol(buf, &e, base);
    if (end) *end = (wchar_t *) s + (e - buf);
    return v;
}
EXPORT unsigned long wcstoul(const wchar_t *s, wchar_t **end, int base) {
    char buf[128], *e;
    narrow(s, buf, sizeof buf);
    unsigned long v = strtoul(buf, &e, base);
    if (end) *end = (wchar_t *) s + (e - buf);
    return v;
}
#endif
EXPORT long long wcstoll(const wchar_t *s, wchar_t **end, int base) {
    char buf[128], *e;
    narrow(s, buf, sizeof buf);
    long long v = strtoll(buf, &e, base);
    if (end) *end = (wchar_t *) s + (e - buf);
    return v;
}
EXPORT unsigned long long wcstoull(const wchar_t *s, wchar_t **end, int base) {
    char buf[128], *e;
    narrow(s, buf, sizeof buf);
    unsigned long long v = strtoull(buf, &e, base);
    if (end) *end = (wchar_t *) s + (e - buf);
    return v;
}

/* ---- multibyte ----
   On 32-bit (the car, Android 4.4) one byte is one character, done here: 4.4's own mbrtowc / wcrtomb were stubs.
   libvosk takes those from libc too, so libvc replaces them as well. On 64-bit (the emulator) libc's UTF-8 is used. */
#ifndef __LP64__
static size_t to_wide(wchar_t *pwc, const char *s, size_t n) {
    if (s == NULL) return 0;
    if (n == 0) return (size_t) -2;
    wchar_t c = (unsigned char) *s;
    if (pwc) *pwc = c;
    return c ? 1 : 0;
}
static size_t to_byte(char *s, wchar_t wc) {
    if (s == NULL) return 1;
    if ((unsigned) wc > 0xff) { errno = EILSEQ; return (size_t) -1; }
    *s = (char) wc;
    return 1;
}
EXPORT size_t mbrtowc(wchar_t *pwc, const char *s, size_t n, mbstate_t *ps) { (void) ps; return to_wide(pwc, s, n); }
EXPORT size_t mbrlen(const char *s, size_t n, mbstate_t *ps) { (void) ps; return to_wide(NULL, s, n); }
EXPORT size_t wcrtomb(char *s, wchar_t wc, mbstate_t *ps) { (void) ps; return to_byte(s, wc); }
EXPORT wint_t btowc(int c) { return c == EOF ? WEOF : (wint_t) (unsigned char) c; }
EXPORT int wctob(wint_t c) { return c <= 0xff ? (int) c : EOF; }
#else
static size_t to_wide(wchar_t *pwc, const char *s, size_t n) { static mbstate_t st; return mbrtowc(pwc, s, n, &st); }
static size_t to_byte(char *s, wchar_t wc) { static mbstate_t st; return wcrtomb(s, wc, &st); }
#endif

EXPORT int mbtowc(wchar_t *pwc, const char *s, size_t n) {
    if (s == NULL) return 0;   /* no shift states */
    if (n == 0) return -1;
    size_t r = to_wide(pwc, s, n);
    if (r == (size_t) -1 || r == (size_t) -2) { errno = EILSEQ; return -1; }
    return (int) r;   /* 0 for the terminating NUL */
}

EXPORT size_t mbsnrtowcs(wchar_t *dst, const char **src, size_t nms, size_t len, mbstate_t *ps) {
    (void) ps;
    const char *s = *src;
    size_t out = 0;
    while (nms > 0 && (dst == NULL || out < len)) {
        wchar_t wc;
        size_t r = to_wide(&wc, s, nms);
        if (r == (size_t) -1) { if (dst) *src = s; errno = EILSEQ; return (size_t) -1; }
        if (r == (size_t) -2) { s += nms; nms = 0; break; }   /* incomplete character at the end: all consumed */
        if (r == 0) {   /* the NUL: stop, and say the source is finished */
            if (dst) { dst[out] = 0; *src = NULL; }
            return out;
        }
        if (dst) dst[out] = wc;
        out++; s += r; nms -= r;
    }
    if (dst) *src = s;
    return out;
}

EXPORT size_t mbsrtowcs(wchar_t *dst, const char **src, size_t len, mbstate_t *ps) {
    return mbsnrtowcs(dst, src, (size_t) -1, len, ps);
}

EXPORT size_t wcsnrtombs(char *dst, const wchar_t **src, size_t nwc, size_t len, mbstate_t *ps) {
    (void) ps;
    const wchar_t *s = *src;
    size_t out = 0;
    char buf[MB_LEN_MAX];
    while (nwc > 0) {
        if (*s == 0) {
            if (dst) { if (out >= len) break; dst[out] = 0; *src = NULL; }
            return out;
        }
        size_t r = to_byte(buf, *s);
        if (r == (size_t) -1) { if (dst) *src = s; errno = EILSEQ; return (size_t) -1; }
        if (dst) {
            if (out + r > len) break;
            memcpy(dst + out, buf, r);
        }
        out += r; s++; nwc--;
    }
    if (dst) *src = s;
    return out;
}

/* ---- odds and ends that were header-only inline functions on 4.4 ---- */
EXPORT int rand(void) { return (int) (lrand48() & 0x7fffffff); }
EXPORT void srand(unsigned seed) { srand48(seed); }
EXPORT int rand_r(unsigned *seed) {
    *seed = *seed * 1103515245u + 12345u;
    return (int) ((*seed >> 1) & 0x7fffffff);
}

EXPORT void (*signal(int sig, void (*handler)(int)))(int) {
    struct sigaction sa, old;
    memset(&sa, 0, sizeof sa);
    sa.sa_handler = handler;
    sa.sa_flags = SA_RESTART;
    /* sa_mask stays empty (sigemptyset was a header-only function on 4.4) */
    if (sigaction(sig, &sa, &old) != 0) return SIG_ERR;
    return old.sa_handler;
}
