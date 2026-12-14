/*
 * Tests of the engine core, with no Android: the limits really stop a script, a stopped engine stays stopped, and the
 * plugin's world has nothing in it but the language itself. Run with scripts/test-js-engine.sh.
 */
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#include "../core/engine.h"

/* A prelude of the tests' own: eval what it is sent, and hand back what the script put in the outbox. */
static const char *PRELUDE =
    "(function () {\n"
    "  var out = [];\n"
    "  globalThis.emit = function (x) { out.push(x); };\n"
    "  return function (input, mode) {\n"
    "    if (mode === 'message') { (0, eval)(input); return ''; }\n"
    "    if (mode === 'rejection') { out.push('rejected:' + input.split('\\n')[0]); return ''; }\n"
    "    var s = JSON.stringify(out); out = []; return s;\n"
    "  };\n"
    "})()";

static int failures = 0;
static int checks = 0;

#define CHECK(cond, ...)                                              \
    do {                                                              \
        checks++;                                                     \
        if (!(cond)) {                                                \
            failures++;                                               \
            printf("  FAIL line %d: ", __LINE__);                     \
            printf(__VA_ARGS__);                                      \
            printf("\n");                                             \
        }                                                             \
    } while (0)

static int64_t now_ms(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (int64_t)t.tv_sec * 1000 + t.tv_nsec / 1000000;
}

static WcEngine *make(size_t memory_mb) {
    WcEngine *e = wc_create(memory_mb * 1024 * 1024, 512 * 1024);
    if (!e) {
        printf("  cannot create an engine\n");
        exit(2);
    }
    WcResult r = wc_prepare(e, PRELUDE, strlen(PRELUDE), 2000);
    if (r.status != WC_OK) {
        printf("  the test prelude failed: %s\n", r.text ? r.text : "(no text)");
        exit(2);
    }
    wc_result_free(&r);
    return e;
}

static WcResult run(WcEngine *e, const char *code, int64_t timeout) {
    return wc_run(e, code, strlen(code), "test.js", 0, timeout);
}

static WcResult drain(WcEngine *e) { return wc_turn(e, "", 0, 2000); }

static const char *text(WcResult *r) { return r->text ? r->text : ""; }

static void test_basics(void) {
    printf("basics\n");
    WcEngine *e = make(16);
    WcResult r = run(e, "emit(1 + 1); emit('é');", 1000);
    CHECK(r.status == WC_OK, "status %d: %s", r.status, text(&r));
    wc_result_free(&r);
    r = drain(e);
    CHECK(r.status == WC_OK && strcmp(text(&r), "[2,\"é\"]") == 0, "outbox %s", text(&r));
    wc_result_free(&r);
    CHECK(wc_memory_used(e) > 0, "memory is counted");

    const char *message = "emit('from a message')";
    r = wc_turn(e, message, strlen(message), 1000);
    CHECK(r.status == WC_OK && strcmp(text(&r), "[\"from a message\"]") == 0, "turn gave %s", text(&r));
    wc_result_free(&r);
    wc_destroy(e);
}

static void test_errors(void) {
    printf("errors\n");
    WcEngine *e = make(16);
    WcResult r = run(e, "throw new Error('boom')", 1000);
    CHECK(r.status == WC_ERROR && strstr(text(&r), "boom"), "status %d: %s", r.status, text(&r));
    wc_result_free(&r);

    r = run(e, "syntax error here", 1000);
    CHECK(r.status == WC_ERROR, "a syntax error is an error, status %d", r.status);
    wc_result_free(&r);

    /* An error is not a limit: the engine goes on. */
    r = run(e, "emit('still here')", 1000);
    CHECK(r.status == WC_OK, "the engine goes on after an error");
    wc_result_free(&r);

    r = run(e, "function f() { return f() + 1; } f();", 2000);
    CHECK(r.status == WC_ERROR && strstr(text(&r), "stack"), "runaway recursion is an error, not a crash: %d %s", r.status, text(&r));
    wc_result_free(&r);

    r = run(e, "Promise.reject(new Error('nope'));", 1000);
    wc_result_free(&r);
    r = drain(e);
    CHECK(strstr(text(&r), "rejected:Error: nope"), "an unhandled rejection is reported: %s", text(&r));
    wc_result_free(&r);

    r = run(e, "var p = Promise.reject(new Error('seen')); p.catch(function () {});", 1000);
    wc_result_free(&r);
    r = drain(e);
    CHECK(strstr(text(&r), "seen") == NULL, "a handled rejection is not reported: %s", text(&r));
    wc_result_free(&r);

    r = wc_run(e, "export const y = 2; emit('module ' + y);", 40, "m.mjs", 1, 1000);
    CHECK(r.status == WC_OK, "a module runs: %d %s", r.status, text(&r));
    wc_result_free(&r);
    wc_destroy(e);
}

static void test_time(void) {
    printf("time\n");
    WcEngine *e = make(16);
    int64_t start = now_ms();
    WcResult r = run(e, "while (true) {}", 200);
    int64_t took = now_ms() - start;
    CHECK(r.status == WC_TIME, "status %d", r.status);
    CHECK(took >= 150 && took < 2000, "stopped after %lld ms", (long long)took);
    wc_result_free(&r);

    r = run(e, "emit(1)", 1000);
    CHECK(r.status == WC_TIME, "a stopped engine stays stopped, status %d", r.status);
    wc_result_free(&r);
    r = wc_turn(e, "emit(1)", 7, 1000);
    CHECK(r.status == WC_TIME, "and so for a turn, status %d", r.status);
    wc_result_free(&r);
    wc_destroy(e);

    e = make(16);
    start = now_ms();
    r = run(e, "try { while (true) {} } catch (e) { emit('caught'); } emit('carried on');", 200);
    CHECK(r.status == WC_TIME, "catching does not help, status %d", r.status);
    wc_result_free(&r);
    wc_destroy(e);

    e = make(16);
    start = now_ms();
    r = run(e, "/(a+)+$/.test('a'.repeat(60) + 'b')", 300);
    took = now_ms() - start;
    CHECK(r.status == WC_TIME && took < 3000, "a runaway pattern is stopped, status %d after %lld ms", r.status, (long long)took);
    wc_result_free(&r);
    wc_destroy(e);
}

static void test_memory(void) {
    printf("memory\n");
    WcEngine *e = make(8);
    WcResult r = run(e, "var a = []; while (true) a.push(new Array(1000).fill(1));", 10000);
    CHECK(r.status == WC_MEMORY, "status %d", r.status);
    CHECK(wc_memory_used(e) <= 8 * 1024 * 1024, "used %zu bytes", wc_memory_used(e));
    wc_result_free(&r);
    r = run(e, "emit(1)", 1000);
    CHECK(r.status == WC_MEMORY, "a stopped engine stays stopped, status %d", r.status);
    wc_result_free(&r);
    wc_destroy(e);

    e = make(8);
    r = run(e, "try { var a = []; while (true) a.push(new Array(1000).fill(1)); } catch (e) { emit('caught'); }", 10000);
    CHECK(r.status == WC_MEMORY, "catching does not help, status %d", r.status);
    wc_result_free(&r);
    wc_destroy(e);

    e = make(8);
    r = run(e, "'x'.repeat(1 << 29)", 10000);
    CHECK(r.status == WC_MEMORY, "one huge string, status %d", r.status);
    wc_result_free(&r);
    wc_destroy(e);

    /* A script that stays inside the limit is not touched. */
    e = make(8);
    r = run(e, "var s = []; for (var i = 0; i < 20000; i++) s.push('item ' + i); emit(s.length);", 5000);
    CHECK(r.status == WC_OK, "status %d: %s", r.status, text(&r));
    wc_result_free(&r);
    wc_destroy(e);
}

static void test_output(void) {
    printf("output\n");
    WcEngine *e = make(64);
    WcResult r = run(e, "emit('x'.repeat(5 * 1024 * 1024));", 5000);
    wc_result_free(&r);
    r = drain(e);
    CHECK(r.status == WC_OUTPUT, "more than the cap is not handed over, status %d", r.status);
    wc_result_free(&r);
    wc_destroy(e);
}

static void *interrupter(void *arg) {
    usleep(150 * 1000);
    wc_interrupt(arg);
    return NULL;
}

static void test_interrupt(void) {
    printf("interrupt\n");
    WcEngine *e = make(16);
    pthread_t t;
    pthread_create(&t, NULL, interrupter, e);
    int64_t start = now_ms();
    WcResult r = run(e, "while (true) {}", 60000);
    int64_t took = now_ms() - start;
    pthread_join(t, NULL);
    CHECK(r.status == WC_INTERRUPTED, "status %d", r.status);
    CHECK(took < 3000, "stopped after %lld ms", (long long)took);
    wc_result_free(&r);
    wc_destroy(e);
}

/* The plugin's world: the language, and what the prelude chose to put there. Nothing of the device. */
static void test_isolation(void) {
    printf("isolation\n");
    WcEngine *e = make(16);
    const char *names[] = {"require", "process", "std", "os", "print", "console", "setTimeout", "setInterval", "fetch",
                           "XMLHttpRequest", "WebSocket", "window", "document", "self", "navigator", "Buffer", "module",
                           "exports", "__dirname", "__filename", "scriptArgs", "loadScript", "Android", "java", "Java",
                           "localStorage", "indexedDB", "importScripts", "WebAssembly"};
    char code[2048] = "[";
    for (size_t i = 0; i < sizeof names / sizeof *names; i++) {
        strcat(code, i ? ",'" : "'");
        strcat(code, names[i]);
        strcat(code, "'");
    }
    strcat(code, "].forEach(function (n) { if (typeof globalThis[n] !== 'undefined') emit(n); });");
    WcResult r = run(e, code, 1000);
    CHECK(r.status == WC_OK, "status %d: %s", r.status, text(&r));
    wc_result_free(&r);
    r = drain(e);
    /* Only what the language itself defines may show up, which are not host objects. */
    CHECK(strcmp(text(&r), "[]") == 0, "these exist in a plugin's world: %s", text(&r));
    wc_result_free(&r);

    r = run(e, "import('x');", 1000);
    wc_result_free(&r);
    r = run(e, "emit(typeof globalThis.constructor); emit(Object.getOwnPropertyNames(globalThis).filter(function (n) { return n === 'emit'; }).length);", 1000);
    wc_result_free(&r);
    wc_destroy(e);
}

static void test_many_engines(void) {
    printf("many engines\n");
    WcEngine *engines[8];
    for (int i = 0; i < 8; i++) engines[i] = make(8);
    WcResult r = run(engines[0], "var secret = 42; Object.prototype.leak = 'yes'; emit(secret);", 1000);
    wc_result_free(&r);
    for (int i = 1; i < 8; i++) {
        r = run(engines[i], "emit(typeof secret); emit(typeof ({}).leak);", 1000);
        wc_result_free(&r);
        r = drain(engines[i]);
        CHECK(strcmp(text(&r), "[\"undefined\",\"undefined\"]") == 0, "engine %d saw the first one's world: %s", i, text(&r));
        wc_result_free(&r);
    }
    r = drain(engines[0]);
    CHECK(strcmp(text(&r), "[42]") == 0, "the first engine kept its own: %s", text(&r));
    wc_result_free(&r);
    for (int i = 0; i < 8; i++) wc_destroy(engines[i]);
}

int main(void) {
    test_basics();
    test_errors();
    test_time();
    test_memory();
    test_output();
    test_interrupt();
    test_isolation();
    test_many_engines();
    printf("%d checks, %d failed\n", checks, failures);
    return failures ? 1 : 0;
}
