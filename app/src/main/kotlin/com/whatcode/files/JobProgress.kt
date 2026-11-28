package com.whatcode.files

import java.util.concurrent.atomic.AtomicLong

/**
 * How far a file job (copy, move, delete, Trash, compress, extract) has got, written by the job's thread and read by
 * the progress box on the main thread. The job counts in one [unit]: bytes for copying, compressing and extracting,
 * items for deleting and Trash. [current] is the name of what it is working on now. No Android here (unit tested).
 */
class JobProgress(unit: Unit = Unit.BYTES, total: Long = 0L) {

    enum class Unit { BYTES, ITEMS }

    @Volatile
    var unit: Unit = unit
        private set

    private val doneCount = AtomicLong(0)
    private val totalCount = AtomicLong(total)

    @Volatile
    var current: String = ""

    val done: Long get() = doneCount.get()
    val total: Long get() = totalCount.get()

    /** Starts counting again in [unit] towards [total] (0 when it is not known yet), for a job that finds out late. */
    fun begin(unit: Unit, total: Long = 0L) {
        doneCount.set(0)
        totalCount.set(total.coerceAtLeast(0))
        this.unit = unit
    }

    fun setTotal(value: Long) {
        totalCount.set(value.coerceAtLeast(0))
    }

    fun add(amount: Long) {
        doneCount.addAndGet(amount)
    }

    /** 0 to 100, or -1 when the total is not known yet (the bar then just moves). */
    fun percent(): Int = IoPlan.percent(done, total)

    /** "12.3 MB of 40.1 MB" or "3 of 12 items". */
    fun describe(): String = when (unit) {
        Unit.BYTES -> IoPlan.describe(done, total)
        Unit.ITEMS -> IoPlan.describeItems(done, total)
    }
}
