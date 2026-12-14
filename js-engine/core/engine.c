#include "engine.h"

#include <malloc.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "quickjs.h"

#define MAX_REJECTIONS 8

struct WcEngine {
    JSRuntime *rt;
    JSContext *ctx;
    JSValue dispatch;
    size_t used;
    size_t limit;
    int64_t deadline;
    int timed_out;
    int out_of_memory;
    atomic_int interrupted;
    JSValue rejected[MAX_REJECTIONS];
    JSValue reasons[MAX_REJECTIONS];
    int rejections;
};

static int64_t now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (int64_t)t.tv_sec * 1000 + t.tv_nsec / 1000000;
}

/* ---- memory: the limit is kept here, so that reaching it is known even when the plugin catches the error ---- */

static int over(WcEngine *e, size_t more) {
    if (more > e->limit || e->used > e->limit - more) {
        e->out_of_memory = 1;
        return 1;
    }
    return 0;
}

static void *wc_malloc(void *opaque, size_t size) {
    WcEngine *e = opaque;
    if (over(e, size)) return NULL;
    void *p = malloc(size);
    if (p) e->used += malloc_usable_size(p);
    return p;
}

static void *wc_calloc(void *opaque, size_t count, size_t size) {
    WcEngine *e = opaque;
    if (size != 0 && count > SIZE_MAX / size) return NULL;
    if (over(e, count * size)) return NULL;
    void *p = calloc(count, size);
    if (p) e->used += malloc_usable_size(p);
    return p;
}

static void wc_free(void *opaque, void *p) {
    WcEngine *e = opaque;
    if (!p) return;
    e->used -= malloc_usable_size(p);
    free(p);
}

static void *wc_realloc(void *opaque, void *p, size_t size) {
    WcEngine *e = opaque;
    if (!p) return wc_malloc(opaque, size);
    size_t old = malloc_usable_size(p);
    if (size == 0) {
        wc_free(opaque, p);
        return NULL;
    }
    if (size > old && over(e, size - old)) return NULL;
    void *q = realloc(p, size);
    if (q) e->used = e->used - old + malloc_usable_size(q);
    return q;
}

static size_t wc_usable(const void *p) { return malloc_usable_size((void *)p); }

static const JSMallocFunctions MALLOC = {wc_calloc, wc_malloc, wc_free, wc_realloc, wc_usable};

/* ---- time ---- */

/* Once a limit is reached it stays reached, so a plugin cannot carry on by catching the error. */
static int stopped(WcEngine *e) {
    if (!e->timed_out && now_ms() > e->deadline) e->timed_out = 1;
    return e->timed_out || e->out_of_memory || atomic_load(&e->interrupted);
}

static int on_interrupt(JSContext *ctx, void *opaque) {
    (void)ctx;
    return stopped(opaque);
}

/* ---- promises that are rejected and that nothing handles ---- */

static void on_rejection(JSContext *ctx, JSValueConst promise, JSValueConst reason, bool handled, void *opaque) {
    WcEngine *e = opaque;
    if (!handled) {
        if (e->rejections < MAX_REJECTIONS) {
            e->rejected[e->rejections] = JS_DupValue(ctx, promise);
            e->reasons[e->rejections] = JS_DupValue(ctx, reason);
            e->rejections++;
        }
        return;
    }
    for (int i = 0; i < e->rejections; i++) {
        if (JS_VALUE_GET_PTR(e->rejected[i]) != JS_VALUE_GET_PTR(promise)) continue;
        JS_FreeValue(ctx, e->rejected[i]);
        JS_FreeValue(ctx, e->reasons[i]);
        e->rejections--;
        e->rejected[i] = e->rejected[e->rejections];
        e->reasons[i] = e->reasons[e->rejections];
        return;
    }
}

/* ---- results ---- */

static WcResult result(WcStatus status, char *text) {
    WcResult r = {status, text, text ? strlen(text) : 0};
    return r;
}

void wc_result_free(WcResult *r) {
    free(r->text);
    r->text = NULL;
    r->length = 0;
}

/* A thrown value as "message" followed by where it was thrown. The caller frees it. */
static char *describe(WcEngine *e, JSValueConst value) {
    const char *message = JS_ToCString(e->ctx, value);
    const char *stack = NULL;
    JSValue trace = JS_UNDEFINED;
    if (JS_IsObject(value)) {
        trace = JS_GetPropertyStr(e->ctx, value, "stack");
        if (JS_IsString(trace)) stack = JS_ToCString(e->ctx, trace);
    }
    const char *m = message ? message : "An error that could not be described";
    size_t a = strlen(m), b = stack ? strlen(stack) : 0;
    char *out = malloc(a + b + 2);
    if (out) {
        memcpy(out, m, a);
        out[a] = b ? '\n' : 0;
        if (b) memcpy(out + a + 1, stack, b + 1);
    }
    if (message) JS_FreeCString(e->ctx, message);
    if (stack) JS_FreeCString(e->ctx, stack);
    JS_FreeValue(e->ctx, trace);
    /* Reading the message can itself throw. */
    JS_FreeValue(e->ctx, JS_GetException(e->ctx));
    return out;
}

static char *take_exception(WcEngine *e) {
    JSValue thrown = JS_GetException(e->ctx);
    char *text = describe(e, thrown);
    JS_FreeValue(e->ctx, thrown);
    return text;
}

/* Calls the prelude's function. Returns its result, which the caller frees. */
static JSValue dispatch(WcEngine *e, const char *input, size_t length, const char *mode) {
    JSValue args[2];
    args[0] = JS_NewStringLen(e->ctx, input, length);
    args[1] = JS_NewString(e->ctx, mode);
    JSValue out = JS_Call(e->ctx, e->dispatch, JS_UNDEFINED, 2, (JSValueConst *)args);
    JS_FreeValue(e->ctx, args[0]);
    JS_FreeValue(e->ctx, args[1]);
    return out;
}

/* Runs what is waiting (promise callbacks) until nothing is left or a limit is reached. The first error is kept. */
static void run_jobs(WcEngine *e, char **error) {
    JSContext *job;
    while (!stopped(e)) {
        int done = JS_ExecutePendingJob(e->rt, &job);
        if (done == 0) break;
        if (done < 0) {
            char *text = take_exception(e);
            if (!*error) *error = text; else free(text);
        }
    }
}

/* Tells the prelude about each promise that was rejected with nobody to handle it, so that it reaches the log. */
static void report_rejections(WcEngine *e) {
    for (int i = 0; i < e->rejections; i++) {
        if (!stopped(e)) {
            char *text = describe(e, e->reasons[i]);
            if (text) JS_FreeValue(e->ctx, dispatch(e, text, strlen(text), "rejection"));
            free(text);
        }
        JS_FreeValue(e->ctx, e->rejected[i]);
        JS_FreeValue(e->ctx, e->reasons[i]);
    }
    e->rejections = 0;
}

static void enter(WcEngine *e, int64_t timeout) {
    JS_UpdateStackTop(e->rt);
    e->deadline = now_ms() + timeout;
}

/* The status of an entry that ran into a limit, or -1 when it did not. */
static int limit_status(WcEngine *e) {
    if (e->out_of_memory) return WC_MEMORY;
    if (e->timed_out) return WC_TIME;
    if (atomic_load(&e->interrupted)) return WC_INTERRUPTED;
    return -1;
}

/* A limit wins over an error (the error is usually only the limit seen from inside); then the error; then ok. */
static WcResult finish(WcEngine *e, char *error) {
    int limit = limit_status(e);
    if (limit >= 0) {
        free(error);
        return result((WcStatus)limit, NULL);
    }
    if (error) return result(WC_ERROR, error);
    return result(WC_OK, NULL);
}

/* ---- the entries ---- */

WcEngine *wc_create(size_t memory, size_t stack) {
    WcEngine *e = calloc(1, sizeof(WcEngine));
    if (!e) return NULL;
    e->limit = memory;
    e->dispatch = JS_UNDEFINED;
    atomic_init(&e->interrupted, 0);
    e->rt = JS_NewRuntime2(&MALLOC, e);
    if (!e->rt) {
        free(e);
        return NULL;
    }
    JS_SetMaxStackSize(e->rt, stack);
    e->ctx = JS_NewContext(e->rt);
    if (!e->ctx) {
        JS_FreeRuntime(e->rt);
        free(e);
        return NULL;
    }
    JS_SetInterruptHandler(e->rt, on_interrupt, e);
    JS_SetHostPromiseRejectionTracker(e->rt, on_rejection, e);
    return e;
}

WcResult wc_prepare(WcEngine *e, const char *code, size_t length, int64_t timeout_ms) {
    enter(e, timeout_ms);
    char *error = NULL;
    JSValue value = JS_Eval(e->ctx, code, length, "whatcode", JS_EVAL_TYPE_GLOBAL);
    if (JS_IsException(value)) {
        error = take_exception(e);
    } else if (!JS_IsFunction(e->ctx, value)) {
        error = strdup("The prelude gave no function.");
        JS_FreeValue(e->ctx, value);
    } else {
        JS_FreeValue(e->ctx, e->dispatch);
        e->dispatch = value;
    }
    return finish(e, error);
}

WcResult wc_run(WcEngine *e, const char *code, size_t length, const char *name, int module, int64_t timeout_ms) {
    enter(e, timeout_ms);
    char *error = NULL;
    JSValue value = JS_Eval(e->ctx, code, length, name, module ? JS_EVAL_TYPE_MODULE : JS_EVAL_TYPE_GLOBAL);
    if (JS_IsException(value)) error = take_exception(e);
    else run_jobs(e, &error);
    /* A module that throws does not throw here: it gives a promise that is rejected. */
    if (module && !error && !stopped(e) && JS_PromiseState(e->ctx, value) == JS_PROMISE_REJECTED) {
        JSValue reason = JS_PromiseResult(e->ctx, value);
        error = describe(e, reason);
        JS_FreeValue(e->ctx, reason);
    }
    JS_FreeValue(e->ctx, value);
    report_rejections(e);
    return finish(e, error);
}

WcResult wc_turn(WcEngine *e, const char *input, size_t length, int64_t timeout_ms) {
    enter(e, timeout_ms);
    char *error = NULL;
    if (length && !stopped(e)) {
        JSValue value = dispatch(e, input, length, "message");
        if (JS_IsException(value)) error = take_exception(e);
        JS_FreeValue(e->ctx, value);
        run_jobs(e, &error);
        report_rejections(e);
    }
    if (limit_status(e) >= 0 || error) return finish(e, error);

    JSValue outbox = dispatch(e, "", 0, "drain");
    if (JS_IsException(outbox)) return finish(e, take_exception(e));
    size_t n = 0;
    const char *text = JS_ToCStringLen(e->ctx, &n, outbox);
    WcResult out;
    if (limit_status(e) >= 0 || !text) out = finish(e, text ? NULL : strdup("The plugin's messages could not be read."));
    else if (n > WC_MAX_OUTPUT) out = result(WC_OUTPUT, NULL);
    else out = result(WC_OK, strndup(text, n));
    if (text) JS_FreeCString(e->ctx, text);
    JS_FreeValue(e->ctx, outbox);
    return out;
}

void wc_interrupt(WcEngine *e) { atomic_store(&e->interrupted, 1); }

size_t wc_memory_used(const WcEngine *e) { return e->used; }

void wc_destroy(WcEngine *e) {
    if (!e) return;
    JS_UpdateStackTop(e->rt);
    for (int i = 0; i < e->rejections; i++) {
        JS_FreeValue(e->ctx, e->rejected[i]);
        JS_FreeValue(e->ctx, e->reasons[i]);
    }
    JS_FreeValue(e->ctx, e->dispatch);
    JS_SetInterruptHandler(e->rt, NULL, NULL);
    JS_SetHostPromiseRejectionTracker(e->rt, NULL, NULL);
    JS_FreeContext(e->ctx);
    JS_FreeRuntime(e->rt);
    free(e);
}
