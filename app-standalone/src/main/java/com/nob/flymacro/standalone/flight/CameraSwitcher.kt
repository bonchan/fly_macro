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

/** Decides which camera and lens each video shows. Use it from the main thread. */
class CameraSwitcher(
    private val mainVideo: FPVWidget,
    private val smallVideo: FPVWidget,
    private val onChange: () -> Unit,
) {
    private val drone = DJISDKModel.getInstance()
    private var listening = CompositeDisposable()
    private val settingLens = CompositeDisposable()

    private var available = emptyList<Camera>()

    /** The lenses of the camera in the main video. */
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
        show(chooseSources(available, sources))
    }

    fun show(view: CameraView) {
        if (view.camera == sources.small) {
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

    /** Exchanges the main and the small video. */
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
        if (new.main != null && new.main != old.main) {
            mainVideo.updateVideoSource(new.main.djiType)
            listenToLenses(new.main)
        }
        if (new.small != null && new.small != old.small) smallVideo.updateVideoSource(new.small.djiType)
        updateChoices()
    }

    private fun updateChoices() {
        val shown = sources.main?.let { CameraView(it, lens) }
        choices = if (shown == null) emptyList() else otherViews(shown, lenses, available).keepPlaces(choices)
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
