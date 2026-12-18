package com.nob.flymacro.standalone

/** Notices [needed] taps in a row, each within [maxGapMs] of the one before. */
class TapCounter(private val needed: Int, private val maxGapMs: Long) {
    private var count = 0
    private var lastMs = 0L

    /** Returns true on the last tap needed, and starts again. */
    fun tap(nowMs: Long): Boolean {
        count = if (count > 0 && nowMs - lastMs <= maxGapMs) count + 1 else 1
        lastMs = nowMs
        if (count < needed) return false
        count = 0
        return true
    }
}
