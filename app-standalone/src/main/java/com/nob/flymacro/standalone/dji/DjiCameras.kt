package com.nob.flymacro.standalone.dji

import com.nob.flymacro.standalone.flight.Camera
import com.nob.flymacro.standalone.flight.Lens
import dji.sdk.keyvalue.value.camera.CameraVideoStreamSourceType
import dji.sdk.keyvalue.value.common.ComponentIndexType

// Translates between DJI's names for cameras and lenses and ours.

val Camera.djiType: ComponentIndexType
    get() = when (this) {
        Camera.MAIN -> ComponentIndexType.LEFT_OR_MAIN
        Camera.RIGHT -> ComponentIndexType.RIGHT
        Camera.TOP -> ComponentIndexType.UP
        Camera.PORT_1 -> ComponentIndexType.PORT_1
        Camera.PORT_2 -> ComponentIndexType.PORT_2
        Camera.PORT_3 -> ComponentIndexType.PORT_3
        Camera.PORT_4 -> ComponentIndexType.PORT_4
        Camera.FPV -> ComponentIndexType.FPV
        Camera.VISION_ASSIST -> ComponentIndexType.VISION_ASSIST
    }

/** Null for anything the app does not know as a camera. */
fun ComponentIndexType.toCamera(): Camera? = Camera.entries.find { it.djiType == this }

val Lens.djiType: CameraVideoStreamSourceType
    get() = when (this) {
        Lens.WIDE -> CameraVideoStreamSourceType.WIDE_CAMERA
        Lens.ZOOM -> CameraVideoStreamSourceType.ZOOM_CAMERA
        Lens.THERMAL -> CameraVideoStreamSourceType.INFRARED_CAMERA
        Lens.NDVI -> CameraVideoStreamSourceType.NDVI_CAMERA
        Lens.VISIBLE -> CameraVideoStreamSourceType.RGB_CAMERA
        Lens.POINT_CLOUD -> CameraVideoStreamSourceType.POINT_CLOUD_CAMERA
    }

/** Null for "no particular lens", and for the raw colour bands that DJI's own lens buttons also leave out. */
fun CameraVideoStreamSourceType.toLens(): Lens? = Lens.entries.find { it.djiType == this }
