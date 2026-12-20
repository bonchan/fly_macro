package com.nob.flymacro.standalone.demo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.nob.flymacro.standalone.flight.VIDEO_SHAPE
import dji.sdk.keyvalue.value.camera.CameraVideoStreamSourceType
import dji.sdk.keyvalue.value.common.ComponentIndexType
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/** Draws what the demo drone "sees" of its [DemoScene]. */
class DemoVideoView(
    context: Context,
    private val drone: DemoDrone,
    private val shownCamera: () -> ComponentIndexType,
) : View(context) {

    private class Colours(val sky: Int, val ground: Int, val grid: Int, val line: Int, val home: Int)

    private val daylight = Colours(
        sky = Color.rgb(150, 190, 225), ground = Color.rgb(92, 112, 74), grid = Color.rgb(78, 97, 62),
        line = Color.rgb(45, 45, 50), home = Color.rgb(250, 160, 30),
    )
    private val thermal = Colours(
        sky = Color.rgb(20, 8, 45), ground = Color.rgb(95, 25, 95), grid = Color.rgb(120, 35, 95),
        line = Color.rgb(255, 225, 120), home = Color.WHITE,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var view = DemoCamera()
    private var focal = 1.0

    /** The picture, which can leave black bars at the sides, like DJI's video. */
    private var pictureWidth = 0.0
    private var pictureHeight = 0.0
    private var line = 1f

    override fun onDraw(canvas: Canvas) {
        val fpv = shownCamera() == ComponentIndexType.FPV
        view = drone.camera.let { if (fpv) it.copy(yawDeg = 0.0, pitchDeg = 0.0, zoom = 1.0, shape = VIDEO_SHAPE) else it }
        pictureWidth = min(width.toDouble(), height * view.shape)
        pictureHeight = pictureWidth / view.shape
        val isThermal = !fpv && view.lens == CameraVideoStreamSourceType.INFRARED_CAMERA
        val colours = if (isThermal) thermal else daylight
        focal = pictureWidth / 2 / tan(Math.toRadians(if (isThermal) 20.0 else 40.0)) * max(1.0, view.zoom)
        line = (pictureWidth / 600).toFloat()

        canvas.drawColor(Color.BLACK)
        canvas.translate(((width - pictureWidth) / 2).toFloat(), ((height - pictureHeight) / 2).toFloat())
        canvas.clipRect(0f, 0f, pictureWidth.toFloat(), pictureHeight.toFloat())
        canvas.drawColor(colours.sky)
        paint.color = colours.ground
        val horizon = pictureHeight / 2 + focal * tan(Math.toRadians(view.pitchDeg.coerceIn(-89.0, 89.0)))
        val top = horizon.coerceIn(0.0, pictureHeight).toFloat()
        canvas.drawRect(0f, top, pictureWidth.toFloat(), pictureHeight.toFloat(), paint)

        drawGround(canvas, colours)
        drawBeams(canvas, drone.scene.beams, colours.line)
        drawBeams(canvas, drone.scene.marks, colours.home)
        postInvalidateDelayed(FRAME_MS)
    }

    private fun drawGround(canvas: Canvas, colours: Colours) {
        paint.color = colours.grid
        val north = floor(view.northM / GRID_M) * GRID_M
        val east = floor(view.eastM / GRID_M) * GRID_M
        for (i in -GRID_LINES..GRID_LINES) {
            val offset = i * GRID_M
            val reach = GRID_LINES * GRID_M
            segment(canvas, north + offset, east - reach, 0.0, north + offset, east + reach, 0.0, 1f)
            segment(canvas, north - reach, east + offset, 0.0, north + reach, east + offset, 0.0, 1f)
        }
        paint.color = colours.home
        segment(canvas, -2.0, 0.0, 0.0, 2.0, 0.0, 0.0, 3f)
        segment(canvas, 0.0, -2.0, 0.0, 0.0, 2.0, 0.0, 3f)
    }

    private fun drawBeams(canvas: Canvas, beams: List<Beam>, colour: Int) {
        paint.color = colour
        for ((from, to, isWire) in beams) {
            segment(canvas, from.northM, from.eastM, from.upM, to.northM, to.eastM, to.upM, if (isWire) 1.5f else 3f)
        }
    }

    private fun segment(
        canvas: Canvas,
        north1: Double, east1: Double, up1: Double,
        north2: Double, east2: Double, up2: Double,
        thickness: Float,
    ) {
        var a = toCamera(north1, east1, up1)
        var b = toCamera(north2, east2, up2)
        if (a[0] < NEAR_M && b[0] < NEAR_M) return
        if (a[0] < NEAR_M) a = cut(a, b)
        if (b[0] < NEAR_M) b = cut(b, a)
        paint.strokeWidth = thickness * line
        canvas.drawLine(screenX(a), screenY(a), screenX(b), screenY(b), paint)
    }

    /** Distance ahead, to the right and up, as the camera sees the point. */
    private fun toCamera(north: Double, east: Double, up: Double): DoubleArray {
        val heading = Math.toRadians(view.headingDeg + view.yawDeg)
        val pitch = Math.toRadians(view.pitchDeg)
        val dNorth = north - view.northM
        val dEast = east - view.eastM
        val dUp = up - view.heightM
        val ahead = dNorth * cos(heading) + dEast * sin(heading)
        return doubleArrayOf(
            ahead * cos(pitch) + dUp * sin(pitch),
            dEast * cos(heading) - dNorth * sin(heading),
            dUp * cos(pitch) - ahead * sin(pitch),
        )
    }

    /** Moves [behind] along the segment to just in front of the camera. */
    private fun cut(behind: DoubleArray, ahead: DoubleArray): DoubleArray {
        val share = (NEAR_M - behind[0]) / (ahead[0] - behind[0])
        return DoubleArray(3) { behind[it] + (ahead[it] - behind[it]) * share }
    }

    private fun screenX(point: DoubleArray) = (pictureWidth / 2 + focal * point[1] / point[0]).toFloat()
    private fun screenY(point: DoubleArray) = (pictureHeight / 2 - focal * point[2] / point[0]).toFloat()

    private companion object {
        const val FRAME_MS = 40L
        const val NEAR_M = 0.3
        const val GRID_M = 10.0
        const val GRID_LINES = 30
    }
}
