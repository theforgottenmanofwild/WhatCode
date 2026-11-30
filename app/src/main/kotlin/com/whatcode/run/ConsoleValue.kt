package com.whatcode.run

import com.whatcode.lsp.Json

/**
 * A JavaScript value as the web view console shows it. The page describes the result of a line you typed in a small
 * JSON form (see [ConsoleScript]); [fromDescriptor] reads that. Plain logic, no Android.
 */
sealed class ConsoleValue {
    object Undefined : ConsoleValue()
    object Null : ConsoleValue()

    /** An object that is already shown further up, so it is not walked again. */
    object Circular : ConsoleValue()

    /** A property with a getter. The getter is never run, so reading a result cannot change the page. */
    object Accessor : ConsoleValue()

    class Bool(val value: Boolean) : ConsoleValue()
    class Num(val text: String) : ConsoleValue()
    class Big(val text: String) : ConsoleValue()

    /** A string; [more] is how many characters were cut off because it was very long. */
    class Text(val text: String, val more: Int = 0) : ConsoleValue()
    class Sym(val text: String) : ConsoleValue()

    /** A function: [signature] is `name(a, b)`, or just the name of a class. */
    class Fn(val signature: String, val isClass: Boolean) : ConsoleValue()

    /**
     * An object. [kind] is `a` array (or typed array), `m` map, `s` set, `e` error (its [summary] is the message),
     * `d` something shown by its [summary] alone (a date, a regular expression, an element, a promise) and `o` any
     * other object. [count] is how many entries it has, [props] the first ones, [more] how many are left out, and
     * [deep] says it was not opened because it lies too deep.
     */
    class Obj(
        val cls: String,
        val kind: Char,
        val summary: String,
        val count: Int,
        val props: List<Pair<String, ConsoleValue>>,
        val more: Int,
        val deep: Boolean,
    ) : ConsoleValue()

    companion object {
        /** Reads the page's description of a value (the parsed JSON). Anything unreadable becomes undefined. */
        fun fromDescriptor(x: Any?): ConsoleValue {
            val m = x as? Map<*, *> ?: return Undefined
            fun str(k: String) = m[k]?.toString() ?: ""
            fun int(k: String) = (m[k] as? Number)?.toInt() ?: 0
            return when (m["t"]) {
                "undefined" -> Undefined
                "null" -> Null
                "boolean" -> Bool(m["v"] == true)
                "number" -> Num(str("v"))
                "bigint" -> Big(str("v"))
                "string" -> Text(str("v"), int("more"))
                "symbol" -> Sym(str("v"))
                "function" -> Fn(str("v"), m["cls"] == true)
                "circular" -> Circular
                "accessor" -> Accessor
                "object" -> {
                    val props = ArrayList<Pair<String, ConsoleValue>>()
                    for (p in (m["p"] as? List<*>).orEmpty()) {
                        val pair = p as? List<*> ?: continue
                        if (pair.size == 2) props.add((pair[0]?.toString() ?: "") to fromDescriptor(pair[1]))
                    }
                    Obj(
                        cls = str("c").ifEmpty { "Object" }, kind = str("k").firstOrNull() ?: 'o', summary = str("s"),
                        count = int("n"), props = props, more = int("m"), deep = m["deep"] == true,
                    )
                }
                else -> Undefined
            }
        }
    }
}

/**
 * What came of one line typed in the console: a value, or a failure ([ok] false, where [value] is the error or the
 * thrown value). [promise] says the value is what a promise settled with.
 */
class ConsoleOutcome(val ok: Boolean, val value: ConsoleValue, val promise: Boolean = false) {

    companion object {
        /** Reads the JSON the page stored for a line, or null if it is not a result. */
        fun parse(json: String): ConsoleOutcome? {
            val m = try {
                Json.parse(json) as? Map<*, *>
            } catch (_: Json.ParseException) {
                null
            } ?: return null
            val promise = m["promise"] == true
            if (m["ok"] == true) return ConsoleOutcome(true, ConsoleValue.fromDescriptor(m["v"]), promise)
            if (m["ok"] != false) return null
            if (m.containsKey("r")) return ConsoleOutcome(false, ConsoleValue.fromDescriptor(m["r"]), promise)
            val stack = m["stack"]?.toString().orEmpty()
            // A stack of only the message line adds nothing, so it is left out.
            val props = if (!stack.contains('\n')) emptyList() else listOf("stack" to ConsoleValue.Text(stack))
            val err = ConsoleValue.Obj(m["name"]?.toString() ?: "Error", 'e', m["message"]?.toString().orEmpty(), 0, props, 0, false)
            return ConsoleOutcome(false, err, promise)
        }

        /** A failure that did not come from the page, such as a result that could not be read. */
        fun error(name: String, message: String) =
            ConsoleOutcome(false, ConsoleValue.Obj(name, 'e', message, 0, emptyList(), 0, false))

        /** A promise that had not settled when waiting stopped. */
        fun stillPending(seconds: Int) =
            ConsoleOutcome(true, ConsoleValue.Obj("Promise", 'd', "{<pending after $seconds s>}", 0, emptyList(), 0, false))
    }
}
