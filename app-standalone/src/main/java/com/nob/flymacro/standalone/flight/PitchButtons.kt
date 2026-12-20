package com.nob.flymacro.standalone.flight

import android.util.Log
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Button
import androidx.core.view.isVisible
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.dji.djiType
import dji.sdk.keyvalue.key.GimbalKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.gimbal.GimbalAngleRotation
import dji.sdk.keyvalue.value.gimbal.GimbalAngleRotationMode
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable

/** The buttons that tilt the camera to an exact angle. It does not turn to the sides. Use it from the main thread. */
class PitchButtons(private val row: ViewGroup, private val onFailure: () -> Unit) {
    private val drone = DJISDKModel.getInstance()
    private val turning = CompositeDisposable()

    /** The camera to tilt. Without one there are no buttons. */
    var camera: Camera? = null
        set(value) {
            field = value
            row.isVisible = value != null
        }

    init {
        row.isVisible = false
        for (pitchDeg in PITCHES_DEG) {
            val button = LayoutInflater.from(row.context).inflate(R.layout.button_pitch, row, false) as Button
            button.text = row.context.getString(R.string.pitch, pitchDeg)
            button.setOnClickListener { tilt(pitchDeg) }
            row.addView(button)
        }
    }

    private fun tilt(pitchDeg: Int) {
        val camera = camera ?: return
        val rotation = GimbalAngleRotation().apply {
            mode = GimbalAngleRotationMode.ABSOLUTE_ANGLE
            pitch = pitchDeg.toDouble()
            pitchIgnored = false
            rollIgnored = true
            yawIgnored = true
            duration = SECONDS
        }
        turning.add(
            drone.performActionWithOutResult(KeyTools.createKey(GimbalKey.KeyRotateByAngle, camera.djiType), rotation)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({}, {
                    Log.w(TAG, "Could not tilt the camera to $pitchDeg: $it")
                    onFailure()
                }),
        )
    }

    fun stop() = turning.dispose()

    private companion object {
        const val TAG = "PitchButtons"

        /** From the horizon, down is negative. Later the pilot will choose them. */
        val PITCHES_DEG = listOf(-40, -61, 20)
        const val SECONDS = 1.0
    }
}
