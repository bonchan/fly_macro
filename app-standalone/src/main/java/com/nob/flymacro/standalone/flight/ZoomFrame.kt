package com.nob.flymacro.standalone.flight

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.nob.flymacro.standalone.R
import kotlin.math.max
import kotlin.math.min

/**
 * Over the video of the wide lens: what the zoom lens sees, like in DJI Pilot. Yellow until the lens gets there, then green.
 * It is an estimate: a zoom of 1 is taken as the wide picture, and both lenses as looking at the same point.
 * It has the shape of what the camera takes now, so for photos it is taller than for videos.
 */
class ZoomFrame(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val movingColour = context.getColor(R.color.zoom_moving)
    private val readyColour = context.getColor(R.color.zoom_ready)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = resources.getDimension(R.dimen.zoom_text)
        isFakeBoldText = true
        setShadowLayer(2 * density, 0f, 0f, Color.BLACK)
    }

    private var ratio = 1.0
    private var isMoving = false
    private var pictureShape: Double? = null
    private var shotShape = PHOTO_SHAPE

    /**
     * @param pictureShape width of the video on screen divided by its height, or null if it fills this view
     * @param shotShape the same for what the camera takes
     */
    fun show(ratio: Double, isMoving: Boolean, pictureShape: Double?, shotShape: Double) {
        if (ratio == this.ratio && isMoving == this.isMoving && pictureShape == this.pictureShape && shotShape == this.shotShape) return
        this.ratio = ratio
        this.isMoving = isMoving
        this.pictureShape = pictureShape
        this.shotShape = shotShape
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        // DJI fits the whole video in the middle of the view.
        val shape = pictureShape ?: (width.toDouble() / height)
        val pictureWidth = min(width.toDouble(), height * shape)
        val scale = max(1.0, ratio)
        val halfWidth = max(pictureWidth / scale / 2, SMALLEST_DP * density.toDouble()).toFloat()
        val halfHeight = (halfWidth / shotShape).toFloat()
        val x = width / 2f
        val y = height / 2f
        val colour = if (isMoving) movingColour else readyColour

        for ((lineColour, thickness) in listOf(OUTLINE to 4f, colour to 2f)) {
            border.color = lineColour
            border.strokeWidth = thickness * density
            canvas.drawRect(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight, border)
        }
        label.color = colour
        val above = y - halfHeight - 6 * density
        canvas.drawText(resources.getString(R.string.zoom_ratio, ratio), x, max(above, label.textSize + 6 * density), label)
    }

    private companion object {
        const val OUTLINE = 0x80000000.toInt()

        /** Half the width of the smallest frame: with a long zoom it would be too small to see. */
        const val SMALLEST_DP = 6
    }
}
