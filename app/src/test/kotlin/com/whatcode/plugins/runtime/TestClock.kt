package com.whatcode.plugins.runtime

import java.util.concurrent.ConcurrentLinkedQueue

/** A screen's thread that a test drives: nothing runs until [pump], and a deadline passes only on [expire]. */
class TestClock : HookClock {
    private val posted = ConcurrentLinkedQueue<() -> Unit>()
    private val timers = LinkedHashMap<Int, () -> Unit>()
    private var next = 0

    override fun post(block: () -> Unit) {
        posted.add(block)
    }

    override fun later(ms: Long, block: () -> Unit): () -> Unit {
        val id = next++
        timers[id] = block
        return { timers.remove(id) }
    }

    fun pump() {
        while (true) (posted.poll() ?: return)()
    }

    fun expire() {
        for ((id, block) in timers.entries.toList()) {
            timers.remove(id)
            block()
        }
    }
}
