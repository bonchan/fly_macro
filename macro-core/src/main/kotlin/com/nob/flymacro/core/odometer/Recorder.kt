package com.nob.flymacro.core.odometer

/**
 * Starts and stops the recording of one camera. What it says is always what the camera reports, never what was asked.
 *
 * It does not talk to the camera: whoever uses it passes on what the camera reports, and carries out [nextOrder].
 */
class Recorder {
    enum class State { NOT_CONNECTED, STOPPED, STARTING, RECORDING, STOPPING, FAILED }

    /** What the camera has to do. It only records in video mode. */
    enum class Order { VIDEO_MODE, START, STOP }

    private enum class Goal { RECORD, STOP }

    /** What the pilot asked for, until the camera reports it or it takes too long. */
    private var goal: Goal? = null
    private var askedMs = 0L
    private var sent: Order? = null
    private var hasFailed = false

    var isConnected = false
        set(connected) {
            field = connected
            if (connected) return
            goal = null
            hasFailed = false
        }

    /** The camera only reports changes, so this and [isRecording] stay as they were while it is away. */
    var isInVideoMode = false

    var isRecording = false
        set(recording) {
            field = recording
            if (recording) hasFailed = false
            if (recording == (goal == Goal.RECORD)) goal = null
        }

    val state: State
        get() = when {
            !isConnected -> State.NOT_CONNECTED
            goal == Goal.RECORD -> State.STARTING
            goal == Goal.STOP -> State.STOPPING
            isRecording -> State.RECORDING
            hasFailed -> State.FAILED
            else -> State.STOPPED
        }

    fun start(timeMs: Long) {
        if (!isConnected || isRecording || goal != null) return
        ask(Goal.RECORD, timeMs)
    }

    fun stop(timeMs: Long) {
        // It may start at any moment now, so wait for it and then stop it.
        val isAboutToRecord = goal == Goal.RECORD && sent == Order.START
        if (isRecording || isAboutToRecord) ask(Goal.STOP, timeMs) else goal = null
        hasFailed = false
    }

    private fun ask(goal: Goal, timeMs: Long) {
        this.goal = goal
        askedMs = timeMs
        sent = null
        hasFailed = false
    }

    /**
     * What to ask the camera now, or null. Call it often: each order comes only once, and it gives up after a while.
     *
     * @param other the camera that records at the same time. This one waits a moment for it to be ready.
     */
    fun nextOrder(timeMs: Long, other: Recorder? = null): Order? {
        val goal = goal ?: return null
        if (timeMs - askedMs >= GIVE_UP_MS) {
            onGivingUp()
            return null
        }
        val order = when (goal) {
            Goal.RECORD -> when {
                !isInVideoMode -> Order.VIDEO_MODE
                other != null && other.isGettingReady && timeMs - askedMs < WAIT_FOR_OTHER_MS -> null
                else -> Order.START
            }
            Goal.STOP -> if (isRecording) Order.STOP else null
        }
        if (order == null || order == sent) return null
        sent = order
        return order
    }

    private val isGettingReady get() = goal == Goal.RECORD && !isInVideoMode

    /** The camera did not accept [order]. */
    fun onRefused(order: Order) {
        if (goal != null && order == sent) onGivingUp()
    }

    private fun onGivingUp() {
        hasFailed = goal == Goal.RECORD
        goal = null
    }

    private companion object {
        /** Changing to video mode and starting takes a real camera a few seconds at most. */
        const val GIVE_UP_MS = 6000L
        const val WAIT_FOR_OTHER_MS = 2500L
    }
}

/** Records with two cameras at once. If one fails the other goes on, because half of the video is better than none. */
class TwoRecorders(val left: Recorder, val right: Recorder) {
    private val both = listOf(left, right)

    /** Whether at least one records or is about to, so the button stops them. */
    val isOn: Boolean get() = both.any { it.isOn }

    /** Starts both, or stops whatever records. */
    fun press(timeMs: Long) {
        val stop = isOn
        for (recorder in both) if (stop) recorder.stop(timeMs) else recorder.start(timeMs)
    }

    /** Whether the pilot must know that [recorder] does not record: it could not start, or only the other one records. */
    fun isMissing(recorder: Recorder): Boolean =
        recorder.state == Recorder.State.FAILED || (isOn && !recorder.isOn && recorder.state != Recorder.State.STOPPING)

    fun nextOrder(recorder: Recorder, timeMs: Long): Recorder.Order? =
        recorder.nextOrder(timeMs, other = both.first { it !== recorder })

    private val Recorder.isOn get() = state == Recorder.State.RECORDING || state == Recorder.State.STARTING
}
