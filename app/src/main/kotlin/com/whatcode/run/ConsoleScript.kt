package com.whatcode.run

import com.whatcode.lsp.Json

/**
 * The JavaScript that the web view console sends into the page to run a line you typed, and the reading of what comes
 * back. The page does the work: it runs the line, describes the result (objects, arrays, maps, errors, promises) in a
 * small JSON form that [ConsoleValue.fromDescriptor] reads, and keeps it until the app asks for it. A promise is
 * waited for by asking again ([poll]) until it settles or [TIMEOUT_SECONDS] pass, so the page gets no door for the
 * app to be called from. Getters are never run, and objects are cut at a depth and a width, so a huge object or a
 * cycle cannot hang the console. Plain logic, no Android.
 */
object ConsoleScript {

    /** How long a promise is waited for, and how often the page is asked, in milliseconds. */
    const val TIMEOUT_SECONDS = 30
    const val POLL_MS = 250L

    /** Where the app stands with one line. */
    sealed class Step {
        /** A promise that has not settled yet. */
        object Pending : Step()

        /** The page was reloaded or replaced, so the answer will never come. */
        object Gone : Step()

        class Done(val outcome: ConsoleOutcome) : Step()
    }

    /** The script that runs [code] as line [id] and gives back the result at once if there is one. */
    fun start(id: Int, code: String): String =
        HELPER + ";window.__wc.run(" + id + "," + literal(prepare(code)) + "," + isDeclaration(code) + ");"

    /** The script that asks for the result of line [id]. */
    fun poll(id: Int): String = "(window.__wc?window.__wc.poll($id):null)"

    /** The script that forgets line [id], when waiting for it stops. */
    fun drop(id: Int): String = "(window.__wc?window.__wc.drop($id):null)"

    /** Reads what `evaluateJavascript` handed back for [start] or [poll]. */
    fun decode(raw: String?): Step {
        if (raw == null || raw == "null") return Step.Gone
        val text = try {
            Json.parse(raw) as? String
        } catch (_: Json.ParseException) {
            null
        } ?: return Step.Done(ConsoleOutcome.error("Error", "The page gave an answer the console could not read."))
        if (text.isEmpty()) return Step.Pending
        val outcome = ConsoleOutcome.parse(text)
            ?: ConsoleOutcome.error("Error", "The page gave an answer the console could not read.")
        return Step.Done(outcome)
    }

    /** [s] as a JavaScript string in quotes. */
    fun literal(s: String): String = Json.write(s).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

    private val DECLARATION = Regex("^\\s*(async\\s+)?function\\b\\s*\\*?\\s*[A-Za-z_\\$][A-Za-z0-9_\\$]*")

    /** True for a line that declares a named function, which must be run as statements so the name stays defined. */
    fun isDeclaration(code: String): Boolean = DECLARATION.containsMatchIn(code)

    /**
     * Makes `let` and `const` at the top of [code] into `var`, so a name declared on one line is still there on the
     * next, as in a browser's console. Only declarations outside any brackets are changed; text in quotes, templates
     * and comments is left alone.
     */
    fun prepare(code: String): String {
        val sb = StringBuilder()
        val n = code.length
        var i = 0
        var depth = 0
        var atStart = true
        while (i < n) {
            val c = code[i]
            if (c == '"' || c == '\'' || c == '`') {
                val end = endOfQuoted(code, i)
                sb.append(code, i, end)
                i = end
                atStart = false
                continue
            }
            if (c == '/' && i + 1 < n && code[i + 1] == '/') {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                sb.append(code, i, end)
                i = end
                continue
            }
            if (c == '/' && i + 1 < n && code[i + 1] == '*') {
                val end = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                sb.append(code, i, end)
                i = end
                continue
            }
            if (c.isWhitespace()) {
                sb.append(c)
                if (c == '\n' && depth == 0) atStart = true
                i++
                continue
            }
            if (atStart && depth == 0) {
                val word = if (declares(code, i, "let")) "let" else if (declares(code, i, "const")) "const" else null
                if (word != null) {
                    sb.append("var")
                    i += word.length
                    atStart = false
                    continue
                }
            }
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
            }
            atStart = c == ';' && depth == 0
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** True if [word] stands at [at] as a declaration: followed by a space and then a name or a pattern. */
    private fun declares(code: String, at: Int, word: String): Boolean {
        if (!code.startsWith(word, at)) return false
        var j = at + word.length
        if (j >= code.length || !code[j].isWhitespace()) return false
        while (j < code.length && code[j].isWhitespace()) j++
        if (j >= code.length) return false
        val c = code[j]
        return c.isLetter() || c == '_' || c == '$' || c == '[' || c == '{'
    }

    /** The index after the string or template that starts at [from]. */
    private fun endOfQuoted(code: String, from: Int): Int {
        val q = code[from]
        var i = from + 1
        while (i < code.length) {
            val c = code[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == q) return i + 1
            if (c == '\n' && q != '`') return i
            i++
        }
        return code.length
    }

    // The part that runs in the page. It must not use a dollar sign (this is a Kotlin string). It keeps its own copies
    // of what it needs, so a page that changes JSON or Object later cannot break it.
    private val HELPER = """
(function () {
  var W = window;
  if (W.__wc && W.__wc.v === 2) return;
  var MAXD = 6, WIDTH = 100, NODES = 2000, STR = 5000;
  var J = JSON.stringify.bind(JSON), S = String, isArr = Array.isArray;
  var keysOf = Object.keys, protoOf = Object.getPrototypeOf, gopd = Object.getOwnPropertyDescriptor;
  var symsOf = Object.getOwnPropertySymbols, own = Object.prototype.hasOwnProperty;
  var tag = Object.prototype.toString, fnSrc = Function.prototype.toString;
  var ind = eval, Fn = Function, ACC = {}, store = {};

  function className(o) {
    try {
      var p = protoOf(o);
      if (p === null) return 'Object';
      var c = own.call(p, 'constructor') ? p.constructor : null;
      if (typeof c === 'function' && c.name) return c.name;
      return tag.call(o).slice(8, -1) || 'Object';
    } catch (e) { return 'Object'; }
  }
  function signature(f) {
    var src = '';
    try { src = fnSrc.call(f); } catch (e) {}
    var name = f.name || '(anonymous)';
    if (/^class[\s{]/.test(src)) return { t: 'function', v: name, cls: true };
    var m = /^[^(=]*?\(([^)]*)\)/.exec(src.slice(0, 300)) || /^(?:async\s+)?([A-Za-z0-9_]+)\s*=>/.exec(src);
    var params = m ? m[1].replace(/\s+/g, ' ').trim().slice(0, 40) : '';
    return { t: 'function', v: name + '(' + params + ')' };
  }
  function keyText(k) {
    if (typeof k === 'string') return J(k);
    if (k !== null && typeof k === 'object') return className(k) + ' {\u2026}';
    return S(k);
  }
  function nodeText(v) {
    if (v.nodeType === 1) {
      var s = '<' + v.nodeName.toLowerCase();
      if (v.id) s += ' id="' + v.id + '"';
      if (typeof v.className === 'string' && v.className) s += ' class="' + v.className + '"';
      return s + '>';
    }
    return S(v.nodeName);
  }

  function describe(v, depth, seen, st) {
    var t = typeof v;
    if (t === 'undefined') return { t: 'undefined' };
    if (t === 'boolean') return { t: 'boolean', v: v };
    if (t === 'number') return { t: 'number', v: (v === 0 && 1 / v < 0) ? '-0' : S(v) };
    if (t === 'bigint') return { t: 'bigint', v: S(v) + 'n' };
    if (t === 'symbol') return { t: 'symbol', v: S(v) };
    if (t === 'string') return v.length > STR ? { t: 'string', v: v.slice(0, STR), more: v.length - STR } : { t: 'string', v: v };
    if (t === 'function') return signature(v);
    if (v === null) return { t: 'null' };
    if (seen.indexOf(v) >= 0) return { t: 'circular' };
    st.n--;
    var o = { t: 'object', c: className(v), k: 'o' };
    try { fill(v, o, depth, seen, st); } catch (e) { o = { t: 'object', c: o.c, k: 'd', s: '<cannot be read>' }; }
    return o;
  }

  function fill(v, o, depth, seen, st) {
    var deep = depth >= MAXD || st.n <= 0, list = [], total = 0, n = 0, i, r, it;
    var kind = tag.call(v);
    var typed = typeof ArrayBuffer !== 'undefined' && ArrayBuffer.isView(v) && kind !== '[object DataView]';
    if (isArr(v) || typed) {
      o.k = 'a'; if (!typed) o.c = 'Array';
      total = v.length; o.n = total;
      if (!deep) { n = Math.min(total, WIDTH); for (i = 0; i < n; i++) list.push([S(i), v[i]]); }
    } else if (typeof Map !== 'undefined' && v instanceof Map) {
      o.k = 'm'; total = v.size; o.n = total;
      if (!deep) { it = v.entries(); while (n < WIDTH && !(r = it.next()).done) { list.push([keyText(r.value[0]), r.value[1]]); n++; } }
    } else if (typeof Set !== 'undefined' && v instanceof Set) {
      o.k = 's'; total = v.size; o.n = total;
      if (!deep) { it = v.values(); while (n < WIDTH && !(r = it.next()).done) { list.push([S(n), r.value]); n++; } }
    } else if (v instanceof Error || kind === '[object Error]') {
      o.k = 'e'; o.c = S(v.name || o.c); o.s = S(v.message); deep = false;
      if (v.stack) { var cs = cleanStack(v.stack); if (cs.indexOf('\n') >= 0) list.push(['stack', cs]); }
      total = list.length;
    } else if (kind === '[object Date]' || kind === '[object RegExp]') {
      o.k = 'd'; o.s = S(v);
    } else if (typeof Node !== 'undefined' && v instanceof Node) {
      o.k = 'd'; o.s = nodeText(v);
    } else if (kind === '[object Promise]' || kind === '[object WeakMap]' || kind === '[object WeakSet]') {
      o.k = 'd'; o.s = '';
    } else {
      var all = keysOf(v), sy = symsOf(v), j;
      for (j = 0; j < sy.length; j++) { var sd = gopd(v, sy[j]); if (sd && sd.enumerable) all.push(sy[j]); }
      total = all.length; o.n = total;
      if (!deep) {
        n = Math.min(total, WIDTH);
        for (j = 0; j < n; j++) {
          var key = all[j], pd = gopd(v, key);
          list.push([typeof key === 'symbol' ? S(key) : key, pd && 'value' in pd ? pd.value : ACC]);
        }
      }
    }
    if (o.k === 'd') return;
    if (deep) { o.deep = true; return; }
    o.p = [];
    seen.push(v);
    for (i = 0; i < list.length; i++) {
      o.p.push([list[i][0], list[i][1] === ACC ? { t: 'accessor' } : describe(list[i][1], depth + 1, seen, st)]);
    }
    seen.pop();
    if (total > list.length) o.m = total - list.length;
  }

  // The stack without the lines of this script itself, which would only be noise.
  function cleanStack(st) {
    var lines = S(st).split('\n'), out = [];
    for (var i = 0; i < lines.length; i++) {
      if (/^\s*at (Object\.)?(compile|run) /.test(lines[i]) || /^\s*at eval \(eval at compile/.test(lines[i])) continue;
      out.push(lines[i]);
    }
    return out.join('\n');
  }
  function failure(e) {
    if (e !== null && typeof e === 'object' && typeof e.message === 'string') {
      return { ok: false, name: S(e.name || 'Error'), message: e.message, stack: e.stack ? cleanStack(e.stack) : '' };
    }
    return { ok: false, r: describe(e, 0, [], { n: NODES }) };
  }
  function settle(id, ok, val, prom) {
    var o, s;
    try { o = ok ? { ok: true, v: describe(val, 0, [], { n: NODES }) } : failure(val); }
    catch (e) { o = { ok: false, name: 'Error', message: 'The result could not be shown: ' + S(e && e.message) }; }
    if (prom) o.promise = true;
    try { s = J(o); } catch (e2) { s = J({ ok: false, name: 'Error', message: 'The result could not be shown.' }); }
    store[id] = s;
  }
  function take(id) { var s = store[id]; if (s === undefined) return ''; delete store[id]; return s; }

  // An expression is tried first, so its value is the result. If it is not one, the line runs as statements.
  function compile(code, stmt) {
    var wait = /\bawait\b/.test(code), f = null;
    if (!stmt) {
      try { f = new Fn(wait ? 'return (async function(){ return (' + code + '\n); })()' : 'return (' + code + '\n)'); }
      catch (e) { if (!(e instanceof SyntaxError)) throw e; }
      if (f) return f.call(W);
    }
    if (wait) return new Fn('return (async function(){' + code + '\n})()').call(W);
    return ind(code);
  }

  var api = {
    v: 2,
    run: function (id, code, stmt) {
      var res;
      try { res = compile(code, stmt); } catch (e) { settle(id, false, e); return take(id); }
      if (res !== null && (typeof res === 'object' || typeof res === 'function') && typeof res.then === 'function') {
        try { res.then(function (x) { settle(id, true, x, true); }, function (e) { settle(id, false, e, true); }); }
        catch (e3) { settle(id, false, e3); }
      } else settle(id, true, res);
      return take(id);
    },
    poll: take,
    drop: function (id) { delete store[id]; return ''; }
  };
  Object.defineProperty(W, '__wc', { value: api, configurable: true });
})()
"""
}
