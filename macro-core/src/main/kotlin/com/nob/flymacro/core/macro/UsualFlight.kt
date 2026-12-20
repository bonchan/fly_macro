package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import kotlin.math.abs

/**
 * Learns how far the pilot goes each time they follow a line, so the next flight can end there by itself.
 *
 * A flight goes from where it starts to where the drone is when the next macro starts: after a macro ends, the drone still
 * brakes and the pilot may move it a bit. Use it from one thread.
 *
 * @param lengthsM the last flights, the newest at the end
 * @param onChange called with the new [lengthsM], to save them
 */
class UsualFlight(lengthsM: List<Double> = emptyList(), private val onChange: (List<Double>) -> Unit = {}) {
    private var lengthsM = lengthsM.takeLast(LAST)

    /** The last flight, until the next macro starts. */
    private var flight: Flight? = null

    /** Null until there are enough flights to tell. One very different flight does not change it much. */
    fun lengthM(now: DroneState): Double? {
        val sorted = (lengthsM + flight?.lengthsM(now).orEmpty()).takeLast(LAST).sorted()
        if (sorted.size < ENOUGH) return null
        return (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
    }

    /** Call it when any macro starts. */
    fun onStart(macro: Macro, now: DroneState) {
        val before = flight
        val lengths = before?.lengthsM(now).orEmpty()
        val goesOn = macro is FollowLine && before != null && before.endedTooSoon(now) && lengths.isNotEmpty()
        save(if (goesOn) lengths.dropLast(1) else lengths)
        flight = (macro as? FollowLine)?.let { Flight(it, beforeM = if (goesOn) lengths.last() else null) }
    }

    /** Call it several times a second. */
    fun onStatus(status: MacroStatus, now: DroneState) {
        if (status is MacroStatus.Ended) flight?.onEnded(status, now)
    }

    /** No more macros for now. */
    fun finish(now: DroneState) {
        save(flight?.lengthsM(now).orEmpty())
        flight = null
    }

    private fun save(new: List<Double>) {
        if (new.isEmpty()) return
        lengthsM = (lengthsM + new).takeLast(LAST)
        onChange(lengthsM)
    }

    /** @property beforeM the length of the flight that this one continues, if it does */
    private class Flight(private val macro: FollowLine, private val beforeM: Double?) {
        private var ended: MacroStatus.Ended? = null
        private var restM: Double? = null
        private var restMs = 0L

        private val reachedItsLimit get() = ended?.problem == null && macro.endsAtLimit

        fun onEnded(status: MacroStatus.Ended, now: DroneState) {
            ended = status
            if (restM == null && now.speedMps < STOPPED_MPS) {
                restM = macro.flownM(now.position)
                restMs = now.timeMs
            }
        }

        /** The pilot goes on at once, so the macro stopped before the place they wanted. */
        fun endedTooSoon(now: DroneState): Boolean {
            val restM = restM ?: return false
            return reachedItsLimit && now.timeMs - restMs < GO_ON_MS && abs(macro.flownM(now.position) - restM) < GO_ON_M
        }

        /** With the flight that this one continues, which is the same one if the pilot ended this one. */
        fun lengthsM(now: DroneState): List<Double> {
            val ownM = ownM(now)
            return when {
                ownM == null -> listOfNotNull(beforeM)
                beforeM == null -> listOf(ownM).filter { it >= SHORTEST_M }
                reachedItsLimit -> listOf(beforeM, ownM)
                else -> listOf(beforeM + ownM)
            }
        }

        private fun ownM(now: DroneState): Double? {
            val ended = ended ?: return null
            // The end of the line tells nothing about how far the pilot wants to go.
            if (ended.problem == null && !macro.endsAtLimit) return null
            val nowM = macro.flownM(now.position)
            val restM = restM ?: nowM
            return (if (abs(nowM - restM) < MOVED_A_BIT_M) nowM else restM).coerceAtLeast(0.0)
        }
    }

    private companion object {
        const val LAST = 10
        const val ENOUGH = 3
        const val SHORTEST_M = 10.0
        const val STOPPED_MPS = 0.5
        const val GO_ON_MS = 15_000L
        const val GO_ON_M = 10.0

        /** Farther than this, the pilot flew somewhere else. */
        const val MOVED_A_BIT_M = 50.0
    }
}
