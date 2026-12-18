package com.nob.flymacro.standalone.flight

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout

/** Holds the map and says when the pilot drags it, so it can stop following the drone. */
class MapHolder @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    var onDrag: () -> Unit = {}

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE) onDrag()
        return super.dispatchTouchEvent(event)
    }
}
