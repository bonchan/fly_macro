package com.nob.flymacro.standalone.wall

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * A small compass with north up: an arrow blows in from where the wind comes from, and a white mark on the edge shows where
 * the nose points. The nose faces the wind when the mark is at the tail of the arrow.
 */
class WindCompass @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val arrow = Path()
    private val nose = Path()
    private var windFromDeg: Double? = null
    private var headingDeg: Double? = null

    fun show(windFromDeg: Double?, headingDeg: Double?) {
        if (windFromDeg == this.windFromDeg && headingDeg == this.headingDeg) return
        this.windFromDeg = windFromDeg
        this.headingDeg = headingDeg
        invalidate()
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val r = min(width, height) / 2f
        // Both point up, with the centre of the compass at zero.
        arrow.rewind()
        arrow.moveTo(0f, 0.3f * r)
        arrow.lineTo(0.28f * r, -0.15f * r)
        arrow.lineTo(0.09f * r, -0.15f * r)
        arrow.lineTo(0.09f * r, -0.66f * r)
        arrow.lineTo(-0.09f * r, -0.66f * r)
        arrow.lineTo(-0.09f * r, -0.15f * r)
        arrow.lineTo(-0.28f * r, -0.15f * r)
        arrow.close()
        nose.rewind()
        nose.moveTo(0f, -r)
        nose.lineTo(0.2f * r, -0.7f * r)
        nose.lineTo(-0.2f * r, -0.7f * r)
        nose.close()
    }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f
        canvas.translate(width / 2f, height / 2f)

        paint.color = Color.GRAY
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.05f * r
        canvas.drawCircle(0f, 0f, 0.82f * r, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.LTGRAY
        paint.textSize = 0.36f * r
        canvas.drawText("N", 0f, -0.5f * r, paint)

        windFromDeg?.let { canvas.drawTurned(arrow, it, WallOnMap.WIND_COLOUR) }
        headingDeg?.let { canvas.drawTurned(nose, it, Color.WHITE) }
    }

    private fun Canvas.drawTurned(shape: Path, degrees: Double, colour: Int) {
        save()
        rotate(degrees.toFloat())
        paint.color = colour
        drawPath(shape, paint)
        restore()
    }
}
