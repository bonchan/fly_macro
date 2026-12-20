package com.nob.flymacro.core.macro

import com.nob.flymacro.core.drone.DroneState
import com.nob.flymacro.core.drone.GeoPoint
import kotlin.math.abs

/**
 * Remembers how far the pilot went each time they followed a line, so the next flight can end there by itself.
 *
 * The macro may stop too soon, and then the pilot moves the drone on. So what tells where a flight really ends is the last
 * photo before the next macro. And after a photo, following the line again without taking another one is still the same
 * flight, in as many steps as it takes: otherwise the flights would look shorter and shorter.
 *
 * Without photos, a flight ends where the drone is when the next macro starts. Use it from one thread.
 *
 * @param lengthsM the last flights, the newest at the end
 * @param onChange called with the new [lengthsM], to save them
 */
class LastFlights(lengthsM: List<Double> = emptyList(), private val onChange: (List<Double>) -> Unit = {}) {
    private var saved = lengthsM.takeLast(MOST)

    /** The last flight, until the next one starts. */
    private var flight: Flight? = null

    /** Whether the pilot took a photo, standing still, since the last time they followed the line. */
    private var tookPhoto = false

    /** The newest at the end. */
    fun lengthsM(now: DroneState): List<Double> = (saved + flight?.lengthsM(now).orEmpty()).takeLast(MOST)

    /** Call it when any macro starts. */
    fun onStart(macro: Macro, now: DroneState) {
        val before = flight
        val stepM = before?.stepM(now)
        if (macro !is FollowLine) {
            // The pilot only crosses the line where they wanted to be.
            save(before?.lengthsM(now, isOver = true).orEmpty())
            flight = null
        } else if (before != null && stepM != null && before.goesOn(now)) {
            flight = Flight(macro, before.stepsM + stepM, before.afterPhoto)
        } else {
            save(before?.lengthsM(now).orEmpty())
            flight = Flight(macro, emptyList(), afterPhoto = tookPhoto && before?.hasNoMorePhotos != true)
        }
        if (macro is FollowLine) tookPhoto = false
    }

    /** Call it several times a second. */
    fun onStatus(status: MacroStatus, now: DroneState) {
        if (status is MacroStatus.Ended) flight?.onEnded(status, now)
    }

    /** The drone took a photo here. Those taken while it follows the line tell nothing. */
    fun onPhoto(place: GeoPoint) {
        if (flight?.isFlying == true) return
        tookPhoto = true
        flight?.onPhoto(place)
    }

    /** No more macros for now. */
    fun finish(now: DroneState) {
        save(flight?.lengthsM(now).orEmpty())
        flight = null
    }

    private fun save(new: List<Double>) {
        if (new.isEmpty()) return
        saved = (saved + new).takeLast(MOST)
        onChange(saved)
    }

    /**
     * @property stepsM the steps before this one, if the pilot followed the line again to go on
     * @property afterPhoto it started where the pilot took a photo, so it also ends at one
     */
    private class Flight(private val macro: FollowLine, val stepsM: List<Double>, val afterPhoto: Boolean) {
        private var ended: MacroStatus.Ended? = null
        private var endM = 0.0
        private var stoppedMs: Long? = null
        private var photoM: Double? = null

        val isFlying get() = ended == null
        private val reachedItsLimit get() = ended?.problem == null && macro.endsAtLimit

        /** The pilot stopped taking photos, so they do not tell where a flight ends any more. */
        val hasNoMorePhotos get() = afterPhoto && photoM == null && stepsM.size >= MOST_STEPS - 1

        fun onEnded(status: MacroStatus.Ended, now: DroneState) {
            ended = status
            if (stoppedMs != null) return
            endM = macro.flownM(now.position)
            if (now.speedMps < STOPPED_MPS) stoppedMs = now.timeMs
        }

        fun onPhoto(place: GeoPoint) {
            val alongM = macro.flownM(place)
            val isOnPath = abs(macro.offPathM(place)) < ON_PATH_M && abs(alongM - endM) < MOVED_ON_M
            if (isOnPath && alongM > 0) photoM = alongM
        }

        /** How far this step went, or null if it tells nothing. */
        fun stepM(now: DroneState): Double? {
            val ended = ended ?: return null
            photoM?.let { return it }
            // The end of the line is not where the pilot wanted to stop.
            if (ended.problem == null && !macro.endsAtLimit) return null
            val nowM = macro.flownM(now.position)
            return (if (abs(nowM - endM) < MOVED_A_BIT_M) nowM else endM).coerceAtLeast(0.0)
        }

        /** Whether following the line from here is the next step of the same flight. */
        fun goesOn(now: DroneState): Boolean {
            val stoppedMs = stoppedMs ?: now.timeMs
            return when {
                photoM != null -> false
                abs(macro.flownM(now.position) - endM) > MOVED_A_BIT_M || abs(macro.offPathM(now.position)) > ON_PATH_M -> false
                afterPhoto -> !hasNoMorePhotos
                else -> reachedItsLimit && now.timeMs - stoppedMs < AT_ONCE_MS
            }
        }

        /** Usually one. None while it is not clear, unless it [isOver]. */
        fun lengthsM(now: DroneState, isOver: Boolean = false): List<Double> {
            val stepM = stepM(now)
            val lengths = when {
                stepM == null -> if (afterPhoto) emptyList() else stepsM
                photoM != null || afterPhoto && isOver -> listOf(stepsM.sum() + stepM)
                afterPhoto -> if (hasNoMorePhotos) stepsM + stepM else emptyList()
                stepsM.isEmpty() || reachedItsLimit -> stepsM + stepM
                // The macro had stopped too soon, and now the pilot stopped it.
                else -> stepsM.dropLast(1) + (stepsM.last() + stepM)
            }
            return lengths.filter { it >= SHORTEST_M }
        }
    }

    companion object {
        /** How many it remembers. */
        const val MOST = 10
        private const val MOST_STEPS = 3
        private const val SHORTEST_M = 10.0
        private const val STOPPED_MPS = 0.5
        private const val AT_ONCE_MS = 15_000L

        /** Farther than these from where the macro ended, the pilot flew somewhere else. With a photo it is surer. */
        private const val MOVED_A_BIT_M = 50.0
        private const val MOVED_ON_M = 200.0

        /** To the side. Crossing the line goes farther than this. */
        private const val ON_PATH_M = 15.0
    }
}
