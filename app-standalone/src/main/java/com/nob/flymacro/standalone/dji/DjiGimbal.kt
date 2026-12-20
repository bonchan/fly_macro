package com.nob.flymacro.standalone.dji

import com.nob.flymacro.standalone.flight.Camera
import dji.sdk.keyvalue.key.GimbalKey
import dji.sdk.keyvalue.key.KeyTools
import dji.sdk.keyvalue.value.gimbal.GimbalAngleRotation
import dji.sdk.keyvalue.value.gimbal.GimbalAngleRotationMode
import dji.v5.ux.core.base.DJISDKModel
import io.reactivex.rxjava3.core.Completable

/**
 * Turns a camera to exact angles: [pitchDeg] from the horizon, where down is negative, and [yawDeg] from the drone's nose,
 * where right is positive. Without a yaw it does not turn to the sides.
 */
fun DJISDKModel.pointCamera(camera: Camera, pitchDeg: Double, yawDeg: Double? = null, seconds: Double = 1.0): Completable {
    val rotation = GimbalAngleRotation().apply {
        mode = GimbalAngleRotationMode.ABSOLUTE_ANGLE
        pitch = pitchDeg
        pitchIgnored = false
        rollIgnored = true
        if (yawDeg != null) yaw = yawDeg
        yawIgnored = yawDeg == null
        duration = seconds
    }
    return performActionWithOutResult(KeyTools.createKey(GimbalKey.KeyRotateByAngle, camera.djiType), rotation)
}
