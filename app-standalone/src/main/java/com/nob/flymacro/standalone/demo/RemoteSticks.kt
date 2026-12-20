package com.nob.flymacro.standalone.demo

import com.nob.flymacro.core.drone.StickMode
import com.nob.flymacro.core.drone.Sticks
import dji.sdk.keyvalue.key.DJIKeyInfo
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.key.RemoteControllerKey
import dji.sdk.keyvalue.value.remotecontroller.ControlMode
import dji.v5.manager.KeyManager

/** Where the demo drone gets the pilot's sticks from. */
interface StickSource {
    val sticks: Sticks
    val mode: StickMode

    /** The left dial tilts the camera, from -1 (down) to 1 (up). */
    val tiltDial: Double

    /** The right dial turns the camera, from -1 (left) to 1 (right). */
    val turnDial: Double

    /** Called when the pilot presses the pause button. */
    var onPause: () -> Unit

    /** Called when the pilot presses the photo button. */
    var onShutter: () -> Unit

    fun stop()
}

/** Reads the real sticks of the controller. It only listens: nothing is sent to the controller or a drone. */
class RemoteSticks : StickSource {
    @Volatile
    override var sticks = Sticks()
        private set

    @Volatile
    override var mode = StickMode.MODE_2
        private set

    @Volatile
    override var tiltDial = 0.0
        private set

    @Volatile
    override var turnDial = 0.0
        private set

    @Volatile
    override var onPause: () -> Unit = {}

    @Volatile
    override var onShutter: () -> Unit = {}

    init {
        listen(RemoteControllerKey.KeyStickLeftHorizontal) { update { copy(leftHorizontal = it.toShare()) } }
        listen(RemoteControllerKey.KeyStickLeftVertical) { update { copy(leftVertical = it.toShare()) } }
        listen(RemoteControllerKey.KeyStickRightHorizontal) { update { copy(rightHorizontal = it.toShare()) } }
        listen(RemoteControllerKey.KeyStickRightVertical) { update { copy(rightVertical = it.toShare()) } }
        listen(RemoteControllerKey.KeyLeftDial) { tiltDial = it.toShare() }
        listen(RemoteControllerKey.KeyRightDial) { turnDial = it.toShare() }
        listen(RemoteControllerKey.KeyPauseButtonDown) { if (it == true) onPause() }
        listen(RemoteControllerKey.KeyShutterButtonDown) { if (it == true) onShutter() }
        listen(RemoteControllerKey.KeyControlMode) {
            mode = when (it) {
                ControlMode.JP -> StickMode.MODE_1
                ControlMode.CH -> StickMode.MODE_3
                else -> StickMode.MODE_2
            }
        }
    }

    override fun stop() {
        KeyManager.getInstance().cancelListen(this)
    }

    @Synchronized
    private fun update(change: Sticks.() -> Sticks) {
        sticks = sticks.change()
    }

    /** DJI reports sticks and dials from -660 to 660. */
    private fun Int?.toShare(): Double = ((this ?: 0) / 660.0).coerceIn(-1.0, 1.0)

    private fun <T> listen(key: DJIKeyInfo<T>, onChange: (T?) -> Unit) {
        KeyManager.getInstance().listen(KeyTools.createKey(key), this, true) { _, newValue -> onChange(newValue) }
    }
}
