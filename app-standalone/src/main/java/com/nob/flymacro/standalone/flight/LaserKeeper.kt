package com.nob.flymacro.standalone.flight

/** Decides when to ask a camera to turn its laser on, to keep it on without flooding the camera with commands. */
class LaserKeeper {
    private var mustAsk = false
    private var nextAskMs = 0L

    /** Whether the camera is connected and has a laser. */
    var isPresent = false
        set(present) {
            // What it says about its laser may be from before it went away, so ask anyway.
            if (present && !field) mustAsk = true
            field = present
        }

    /** What the camera says. */
    var isOn = false

    /** Call it often. When it says yes, it says no for a while afterwards, whatever the camera answers. */
    fun shouldAsk(timeMs: Long): Boolean {
        val isNeeded = isPresent && (mustAsk || !isOn)
        if (!isNeeded || timeMs < nextAskMs) return false
        mustAsk = false
        nextAskMs = timeMs + PAUSE_MS
        return true
    }

    private companion object {
        const val PAUSE_MS = 5000L
    }
}
