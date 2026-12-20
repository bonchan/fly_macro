package com.nob.flymacro.standalone.flight

import android.util.Log
import com.nob.flymacro.standalone.dji.djiType
import com.nob.flymacro.standalone.dji.toLens
import dji.sdk.keyvalue.key.CameraKey
import dji.sdk.keyvalue.key.KeyTools
import dji.v5.ux.core.base.DJISDKModel
import dji.v5.ux.core.widget.fpv.FPVWidget
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.disposables.CompositeDisposable

/**
 * Decides which camera and lens each video shows. Use it from the main thread.
 *
 * @param sideBySide the two cameras that are always on screen, or null to show one large and one small, as the pilot chooses
 */
class CameraSwitcher(
    private val mainVideo: FPVWidget,
    private val smallVideo: FPVWidget,
    private val sideBySide: VideoSources?,
    private val onChange: () -> Unit,
) {
    private val drone = DJISDKModel.getInstance()
    private var listening = CompositeDisposable()
    private val settingLens = CompositeDisposable()

    private var available = emptyList<Camera>()

    /** Of two cameras side by side, the one that the pilot chose. */
    private var chosen = sideBySide?.main

    /**
     * The camera that the buttons and DJI's widgets control: the one in the main video, or the chosen one of two side by
     * side. Null if the drone does not have it.
     */
    val controlled: Camera? get() = if (sideBySide == null) sources.main else chosen?.takeIf { it in available }

    /** The one whose [lenses] are known. */
    private var lensesOf: Camera? = null

    /** The lenses of the [controlled] camera. */
    var lenses = emptyList<Lens>()
        private set

    /** The one it shows. Null if it has none to choose, or until it tells. */
    var lens: Lens? = null
        private set

    var sources = VideoSources(main = null, small = null)
        private set

    /** What the camera buttons can switch to. */
    var choices = emptyList<CameraView>()
        private set

    fun onCamerasAvailable(cameras: List<Camera>) {
        available = cameras
        show(sideBySide?.among(available) ?: chooseSources(available, sources))
    }

    fun show(view: CameraView) {
        if (sideBySide != null) {
            control(view.camera)
        } else if (view.camera == sources.small) {
            swap()
        } else if (view.camera != sources.main) {
            show(sources.copy(main = view.camera))
        }
        if (view.lens != null) {
            val key = KeyTools.createKey(CameraKey.KeyCameraVideoStreamSource, view.camera.djiType)
            settingLens.add(
                drone.setValue(key, view.lens.djiType).subscribe({}, { Log.w(TAG, "Could not switch to ${view.lens}: $it") }),
            )
        }
    }

    /** Only with two cameras side by side. */
    fun control(camera: Camera) {
        chosen = camera
        followLenses()
        updateChoices()
    }

    /** Exchanges the main and the small video. Not with two cameras side by side. */
    fun swap() {
        if (sources.main != null && sources.small != null) show(VideoSources(sources.small, sources.main))
    }

    fun stop() {
        listening.dispose()
        settingLens.dispose()
        drone.removeListener(this)
    }

    private fun show(new: VideoSources) {
        val old = sources
        sources = new
        if (new.main != null && new.main != old.main) mainVideo.updateVideoSource(new.main.djiType)
        if (new.small != null && new.small != old.small) smallVideo.updateVideoSource(new.small.djiType)
        followLenses()
        updateChoices()
    }

    private fun followLenses() {
        val camera = controlled
        if (camera != null && camera != lensesOf) listenToLenses(camera)
        lensesOf = camera
    }

    private fun updateChoices() {
        val shown = controlled?.let { CameraView(it, lens) }
        // Side by side, the other camera is already on screen.
        val others = if (sideBySide == null) available else emptyList()
        choices = if (shown == null) emptyList() else otherViews(shown, lenses, others).keepPlaces(choices)
        onChange()
    }

    private fun listenToLenses(camera: Camera) {
        listening.dispose()
        drone.removeListener(this)
        listening = CompositeDisposable()
        lenses = emptyList()
        lens = null

        listening.add(
            drone.addListener(KeyTools.createKey(CameraKey.KeyCameraVideoStreamSourceRange, camera.djiType), this)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ lenses = it.mapNotNull { type -> type.toLens() }; updateChoices() }, { Log.w(TAG, "No lens list: $it") }),
        )
        listening.add(
            drone.addListener(KeyTools.createKey(CameraKey.KeyCameraVideoStreamSource, camera.djiType), this)
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe({ lens = it.toLens(); updateChoices() }, { Log.w(TAG, "No current lens: $it") }),
        )
    }

    private companion object {
        const val TAG = "CameraSwitcher"
    }
}
