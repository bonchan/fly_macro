package com.nob.flymacro.standalone.flight

import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import com.nob.flymacro.standalone.R
import com.nob.flymacro.standalone.dji.pointCamera
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable

/**
 * The buttons that tilt the camera to an exact angle, one below the other. If they would reach [above], they go two by
 * two, for short screens such as the Smart Controller's. They do not turn to the sides. Use it from the main thread.
 */
class PitchButtons(private val stack: LinearLayout, private val above: View, private val onFailure: () -> Unit) {
    private val drone = DJISDKModel.getInstance()
    private val turning = CompositeDisposable()
    private val buttons = PITCHES_DEG.map { pitchDeg ->
        val button = LayoutInflater.from(stack.context).inflate(R.layout.button_pitch, stack, false) as Button
        button.text = stack.context.getString(R.string.pitch, pitchDeg)
        button.setOnClickListener { tilt(pitchDeg) }
        button
    }
    private var perRow = 1

    /** The camera to tilt. Without one there are no buttons. */
    var camera: Camera? = null
        set(value) {
            field = value
            stack.isVisible = value != null
        }

    init {
        stack.isVisible = false
        arrange()
        stack.addOnLayoutChangeListener { _, _, _, _, bottom, _, _, _, _ ->
            if (perRow == 1 && above.top > 0 && bottom > above.top) {
                perRow = 2
                stack.post(::arrange)
            }
        }
    }

    private fun arrange() {
        buttons.forEach { (it.parent as? LinearLayout)?.removeView(it) }
        stack.removeAllViews()
        for (row in buttons.chunked(perRow)) {
            val line = LinearLayout(stack.context)
            row.forEachIndexed { i, button ->
                line.addView(button)
                val gap = if (i < row.lastIndex) stack.resources.getDimensionPixelSize(R.dimen.side_button_gap) else 0
                button.updateLayoutParams<LinearLayout.LayoutParams> { marginEnd = gap }
            }
            stack.addView(line)
        }
    }

    private fun tilt(pitchDeg: Int) {
        val camera = camera ?: return
        turning.add(
            drone.pointCamera(camera, pitchDeg.toDouble())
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
        val PITCHES_DEG = listOf(20, -40, -61, -90)
    }
}
