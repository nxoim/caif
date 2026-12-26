package com.nxoim.caif.shared

import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.nxoim.caif.utils.AnimationVector4DZero

internal class BoundsVelocityTracker {
    private val topLeft = VelocityTracker()
    private val bottomRight = VelocityTracker()
    private var latest: Rect? = null
    private var latestNanos = 0L
    private var movedNanos = 0L

    val isStill get() = latest != null && latestNanos - movedNanos >= StillAfterNanos

    fun add(frameNanos: Long, bounds: Rect) {
        if (latest != null && frameNanos <= latestNanos) return
        latestNanos = frameNanos
        // things often pause for a frame between being let go
        // of and taking off, which would look like braking
        if (bounds == latest) return
        latest = bounds
        movedNanos = frameNanos

        val millis = frameNanos / 1000000L
        topLeft.addPosition(millis, bounds.topLeft)
        bottomRight.addPosition(millis, bounds.bottomRight)
    }

    fun reset() {
        topLeft.resetTracking()
        bottomRight.resetTracking()
        latest = null
    }

    // speed of every edge in pixels per second
    fun velocity(): AnimationVector4D {
        if (isStill) return AnimationVector4DZero

        val start = topLeft.calculateVelocity()
        val end = bottomRight.calculateVelocity()
        return AnimationVector4D(start.x, start.y, end.x, end.y)
    }
}

// when VelocityTracker considers pointers stopped
private const val StillAfterNanos = 40000000L
