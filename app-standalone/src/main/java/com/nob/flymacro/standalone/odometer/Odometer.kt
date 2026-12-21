package com.nob.flymacro.standalone.odometer

import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.core.view.isVisible
import com.nob.flymacro.core.drone.CameraState
import com.nob.flymacro.core.odometer.OdometerConfig
import com.nob.flymacro.core.odometer.Recorder
import com.nob.flymacro.core.odometer.TwoRecorders
import com.nob.flymacro.core.drone.GeoPoint
import com.nob.flymacro.standalone.BuildConfig
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.demo.DemoRoad
import com.nob.flymacro.standalone.demo.DemoScene
import com.nob.flymacro.standalone.dji.djiType
import com.nob.flymacro.standalone.flight.Camera
import com.nob.flymacro.standalone.flight.VideoSources
import com.nob.flymacro.standalone.types.FlightPart
import com.nob.flymacro.standalone.types.FlightScreen
import com.nob.flymacro.standalone.types.FlightSetup
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.key.RemoteControllerKey
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable
import kotlin.math.roundToInt

/** Films the cars on a road with two cameras at once: the left one from the side, and the right one from behind. */
object Odometer : FlightSetup {
    override val sideBySide = VideoSources(main = Camera.MAIN, small = Camera.RIGHT)

    override fun demoScene(): DemoScene = DemoRoad(BuildConfig.START_LATITUDE, BuildConfig.START_LONGITUDE)

    override fun simulatorScene(home: GeoPoint): DemoScene = DemoRoad(home.latitude, home.longitude)

    override fun addTo(screen: FlightScreen): FlightPart = OdometerPart(screen)
}

private class OdometerPart(private val screen: FlightScreen) : FlightPart {
    private val activity = screen.activity
    private val preferences = OdometerPreferences(activity)

    /** Never disposed, because the last one goes out while the screen closes. */
    private val changingDials = CompositeDisposable()

    /** The camera that the dials move. */
    private var withDials = Camera.MAIN
    private val left = OnScreen(Camera.MAIN, R.string.camera_left) { it.left }
    private val right = OnScreen(Camera.RIGHT, R.string.camera_right) { it.right }
    private val both = listOf(left, right)
    private val recorders = TwoRecorders(left.device.recorder, right.device.recorder)
    private val recordButton: Button

    init {
        activity.layoutInflater.inflate(R.layout.panel_odometer, screen.panel)
        recordButton = screen.panel.findViewById(R.id.record)
        recordButton.setOnClickListener {
            if (both.none { it.device.recorder.isConnected }) screen.show(activity.getString(R.string.no_camera))
            recorders.press(SystemClock.elapsedRealtime())
            refresh()
        }
        screen.panel.findViewById<View>(R.id.point_to_saved).setOnClickListener { both.forEach { it.pointToSaved() } }
        screen.panel.findViewById<View>(R.id.save_config).setOnClickListener { save() }
    }

    /** One of the cameras, and what is over its video. [savedIn] finds it in the config. */
    private inner class OnScreen(val camera: Camera, nameId: Int, private val savedIn: (OdometerConfig) -> CameraState) {
        val name = activity.getString(nameId)
        val device = OdometerCamera(camera, onConnected = { if (camera == withDials) giveDialsTo(camera) })

        private val border = screen.videoOf(camera).let { video ->
            activity.layoutInflater.inflate(R.layout.over_video_odometer, video, false).also(video::addView)
        }
        private val content = border.findViewById<View>(R.id.over_video)
        private val nameText = border.findViewById<TextView>(R.id.camera_name)
        private val recordingText = border.findViewById<TextView>(R.id.recording_text)
        private val alarm = border.findViewById<Button>(R.id.alarm)
        private val target = border.findViewById<View>(R.id.aim_target)
        private val aimText = border.findViewById<TextView>(R.id.aim_text)

        init {
            border.setOnClickListener { choose(this) }
            alarm.setOnClickListener {
                device.recorder.start(SystemClock.elapsedRealtime())
                this@OdometerPart.refresh()
            }
        }

        fun pointToSaved() = device.pointTo(savedIn(preferences.config)) {
            screen.show(activity.getString(R.string.point_failed, name))
        }

        fun refresh() {
            device.refresh()
            recorders.nextOrder(device.recorder, SystemClock.elapsedRealtime())?.let(device::carryOut)

            border.setBackgroundResource(if (camera == withDials) R.drawable.video_with_dials else 0)
            // With the large map, a tap on one of the small videos goes back to both.
            border.isClickable = !screen.isMapLarge
            content.isVisible = !screen.isMapLarge

            nameText.text = if (camera == withDials) activity.getString(R.string.with_dials, name) else name
            target.isVisible = device.isLaserOn
            aimText.text = listOf(
                row(R.string.aim_now, device.now),
                row(R.string.aim_saved, savedIn(preferences.config)),
            ).joinToString("\n", prefix = titles)
            showRecording(device.recorder)
        }

        private fun showRecording(recorder: Recorder) {
            recordingText.text = when (recorder.state) {
                Recorder.State.NOT_CONNECTED -> activity.getString(R.string.not_connected)
                Recorder.State.STARTING -> activity.getString(R.string.recording_starting)
                Recorder.State.STOPPING -> activity.getString(R.string.recording_stopping)
                Recorder.State.RECORDING -> device.recordedSeconds.let { activity.getString(R.string.recording, it / 60, it % 60) }
                Recorder.State.STOPPED, Recorder.State.FAILED -> activity.getString(R.string.recording_off)
            }
            val isRecording = recorder.state == Recorder.State.RECORDING
            recordingText.setTextColor(activity.getColor(if (isRecording) R.color.recording else R.color.white))
            alarm.isVisible = recorders.isMissing(recorder)
            alarm.setText(if (recorder.isConnected) R.string.alarm_not_recording else R.string.alarm_not_connected)
        }
    }

    private val titles = rowOf("", listOf(R.string.aim_pitch, R.string.aim_yaw, R.string.aim_laser).map(activity::getString)) + "\n"

    private fun row(nameId: Int, camera: CameraState?): String {
        fun text(id: Int, value: Double?) = when (value) {
            null -> activity.getString(R.string.aim_unknown)
            // Rounded before, so that nothing shows as "-0.0".
            else -> activity.getString(id, (value * 10).roundToInt() / 10.0)
        }
        return rowOf(
            activity.getString(nameId),
            listOf(
                text(R.string.aim_degrees, camera?.pitchDeg),
                text(R.string.aim_degrees, camera?.yawDeg),
                text(R.string.laser_distance, camera?.laserM),
            ),
        )
    }

    private fun rowOf(name: String, values: List<String>) =
        name.padEnd(NAME_WIDTH) + values.joinToString("") { it.padStart(VALUE_WIDTH) }

    private fun choose(chosen: OnScreen) {
        if (chosen.camera == withDials) return
        withDials = chosen.camera
        screen.control(chosen.camera)
        giveDialsTo(chosen.camera)
        screen.show(activity.getString(R.string.dials_moved, chosen.name))
        refresh()
    }

    /** Needed also at the start, because the controller may still have the one of the last flight. */
    private fun giveDialsTo(camera: Camera) {
        val key = KeyTools.createKey(RemoteControllerKey.KeyControllingGimbal)
        changingDials.add(
            DJISDKModel.getInstance().setValue(key, camera.djiType)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({}, {
                    Log.w(TAG, "The dials did not change to the $camera camera: $it")
                    if (!activity.isDestroyed) screen.show(activity.getString(R.string.dials_failed))
                }),
        )
    }

    /** As they are now. A camera whose laser measures nothing is saved without a distance. */
    private fun save() {
        val leftNow = left.device.now
        val rightNow = right.device.now
        if (leftNow == null || rightNow == null) {
            val missing = both.filter { it.device.now == null }.joinToString { it.name }
            return screen.show(activity.getString(R.string.config_not_saved, missing))
        }
        preferences.config = OdometerConfig(leftNow, rightNow)
        refresh()
        val withoutLaser = listOfNotNull(left.name.takeIf { leftNow.laserM == null }, right.name.takeIf { rightNow.laserM == null })
        screen.show(
            if (withoutLaser.isEmpty()) {
                activity.getString(R.string.config_saved)
            } else {
                activity.getString(R.string.config_saved_without_laser, withoutLaser.joinToString())
            },
        )
    }

    override fun refresh() {
        both.forEach { it.refresh() }
        recordButton.setText(if (recorders.isOn) R.string.record_stop else R.string.record_both)
    }

    override fun stop() {
        // The other types of flight use the left one.
        if (withDials != Camera.MAIN) giveDialsTo(Camera.MAIN)
        both.forEach { it.device.stop() }
    }

    private companion object {
        const val TAG = "Odometer"
        const val NAME_WIDTH = 5
        const val VALUE_WIDTH = 8
    }
}
