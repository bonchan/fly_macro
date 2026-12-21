package com.nob.flymacro.standalone.demo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import com.nob.flymacro.standalone.flight.VIDEO_SHAPE
import dji.sdk.keyvalue.value.camera.CameraVideoStreamSourceType
import dji.sdk.keyvalue.value.common.ComponentIndexType
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/** A [DemoScene], and where each camera looks at it from. */
interface SceneCameras {
    val scene: DemoScene

    /** Any camera, also one the drone does not have. */
    fun cameraAt(place: ComponentIndexType): DemoCamera
}

/** Draws what the demo drone, or the drone in DJI's simulator, "sees" of its [DemoScene]. Black while there is none. */
class DemoVideoView(
    context: Context,
    private val world: () -> SceneCameras?,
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
    private val outline = Path()
    private var view = DemoCamera()
    private var perspective = Perspective(Point(0.0, 0.0, 0.0), 0.0, 0.0, focal = 1.0, width = 1.0, height = 1.0)

    /** The picture, which can leave black bars at the sides, like DJI's video. */
    private var pictureWidth = 0.0
    private var pictureHeight = 0.0
    private var line = 1f

    override fun onDraw(canvas: Canvas) {
        postInvalidateDelayed(FRAME_MS)
        val world = world() ?: return canvas.drawColor(Color.BLACK)
        val fpv = shownCamera() == ComponentIndexType.FPV
        view = world.cameraAt(shownCamera())
            .let { if (fpv) it.copy(yawDeg = 0.0, pitchDeg = 0.0, zoom = 1.0, shape = VIDEO_SHAPE) else it }
        pictureWidth = min(width.toDouble(), height * view.shape)
        pictureHeight = pictureWidth / view.shape
        val isThermal = !fpv && view.lens == CameraVideoStreamSourceType.INFRARED_CAMERA
        val colours = if (isThermal) thermal else daylight
        val focal = pictureWidth / 2 / tan(Math.toRadians(if (isThermal) 20.0 else 40.0)) * max(1.0, view.zoom)
        perspective = perspectiveWith(focal)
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
        drawFaces(canvas, world.scene, colours.takeIf { isThermal })
        drawBeams(canvas, world.scene.beams, colours.line)
        drawBeams(canvas, world.scene.marks, colours.home)
    }

    private fun perspectiveWith(focal: Double) =
        Perspective(eye, view.headingDeg + view.yawDeg, view.pitchDeg, focal, pictureWidth, pictureHeight)

    private val eye get() = Point(view.northM, view.eastM, view.heightM)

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

    /** [only] replaces their own colours. */
    private fun drawFaces(canvas: Canvas, scene: DemoScene, only: Colours?) {
        for (face in scene.faces.farthestFirst(eye)) {
            val spots = perspective.outline(face)
            if (spots.isEmpty()) continue
            outline.rewind()
            spots.forEachIndexed { i, spot -> if (i == 0) outline.moveTo(spot.x, spot.y) else outline.lineTo(spot.x, spot.y) }
            outline.close()
            paint.color = if (only == null) face.colour else if (face.isOnGround) only.grid else only.line
            canvas.drawPath(outline, paint)
        }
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
        val (a, b) = perspective.line(Point(north1, east1, up1), Point(north2, east2, up2)) ?: return
        paint.strokeWidth = thickness * line
        canvas.drawLine(a.x, a.y, b.x, b.y, paint)
    }

    private companion object {
        const val FRAME_MS = 40L
        const val GRID_M = 10.0
        const val GRID_LINES = 30
    }
}
