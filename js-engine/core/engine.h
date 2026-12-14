/*
 * The script engine that runs plugins, with no Android in it, so that it can be built and tested on a computer
 * (scripts/test-js-engine.sh). jni/jni.c is the only file that knows about the app.
 *
 * Plugin code gets no native function at all. A script of the app (the prelude) is run first and gives back one
 * function, which the engine keeps to itself: the app calls it with a message, and calls it again to collect what the
 * plugin wants done. Text crosses as UTF-8. Every entry has a deadline and every allocation is counted, so that a plugin
 * that runs too long or asks for too much is stopped. An engine is used by one thread at a time; only wc_interrupt may
 * be called from another.
 */
#ifndef WC_ENGINE_H
#define WC_ENGINE_H

#include <stddef.h>
#include <stdint.h>

typedef struct WcEngine WcEngine;

/* The first byte of an answer in the app; JsEngine.kt reads the same numbers. */
typedef enum {
    WC_OK = 0,
    WC_ERROR = 1,
    WC_TIME = 2,
    WC_MEMORY = 3,
    WC_INTERRUPTED = 4,
    WC_OUTPUT = 5
} WcStatus;

/* What an entry gives back. [text] is the error for WC_ERROR and what the plugin wants done for WC_OK after a turn;
 * it is NULL when there is none. It belongs to the caller, who frees it with wc_result_free. */
typedef struct {
    WcStatus status;
    char *text;
    size_t length;
} WcResult;

/* The most a turn can hand back (4 MB); more is WC_OUTPUT. */
#define WC_MAX_OUTPUT (4 * 1024 * 1024)

/* NULL when the engine could not be made. [memory] is the most the engine may hold, [stack] the deepest the script's
 * own stack may go, both in bytes. */
WcEngine *wc_create(size_t memory, size_t stack);

/* Runs the prelude, whose value is the function the app talks to. */
WcResult wc_prepare(WcEngine *e, const char *code, size_t length, int64_t timeout_ms);

/* Runs one file of the plugin, as a script or as a module, and what follows from it (promises). */
WcResult wc_run(WcEngine *e, const char *code, size_t length, const char *name, int module, int64_t timeout_ms);

/* Gives the plugin a message (an empty one gives none), lets what follows from it run, and returns what the plugin
 * wants done. */
WcResult wc_turn(WcEngine *e, const char *input, size_t length, int64_t timeout_ms);

/* May be called from any thread while the engine exists. The entry that is running, and every later one, stops. */
void wc_interrupt(WcEngine *e);

/* Bytes the engine holds now, for tests and for the log. */
size_t wc_memory_used(const WcEngine *e);

void wc_destroy(WcEngine *e);
void wc_result_free(WcResult *r);

#endif
