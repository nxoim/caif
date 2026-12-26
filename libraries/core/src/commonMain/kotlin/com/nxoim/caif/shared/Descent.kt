package com.nxoim.caif.shared

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.DelegatableNode.RegistrationHandle
import androidx.compose.ui.spatial.RelativeLayoutBounds
import androidx.compose.ui.util.fastAny
import com.nxoim.caif.utils.AnimationVector1DZero

/**
 * Takes a landing element from the overlay to where its
 * destination is drawn. Otherwise whatever covers it there,
 * like a floating bar, would appear all at once.
 *
 * A copy appears at the destination first, and only then
 * the one in the overlay fades, so the element is never
 * translucent. Translucent contents get denser meanwhile,
 * so this only happens if something covers them.
 */
internal class Descent {
    private val height = SpecAnimation(
        Float.VectorConverter,
        AnimationVector1DZero,
        1f
    )
    private var drawnHeight by mutableFloatStateOf(1f)

    val overlayOpacity: Float
        get() {
            val fraction = (drawnHeight / OverlayFadeStart).coerceAtMost(1f)

            return fraction * fraction * (3f - 2f * fraction) // smoothstep
        }
    val placeOpacity: Float
        get() = ((1f - drawnHeight) / (1f - OverlayFadeStart)).coerceAtMost(1f)

    val isDone get() = drawnHeight <= 0f

    // from here on the origin doesn't matter anymore
    var isLanding by mutableStateOf(false)
        private set

    private var registration: RegistrationHandle? = null
    private var bounds: RelativeLayoutBounds? = null
    private var isCovered: Boolean? = null
    private var framesOfWaiting = 0

    fun start(destination: Participant) {
        stop()
        height.snapTo(1f)
        drawnHeight = 1f
        registration = destination.observeBounds { bounds = it }
    }

    fun stop() {
        registration?.unregister()
        registration = null
        bounds = null
        isCovered = null
        isLanding = false
        framesOfWaiting = 0
    }

    fun stayAbove() {
        height.snapTo(1f)
        drawnHeight = 1f
    }

    /**
     * Returns whether the element is where it belongs.
     *
     * @param isArriving Whether the element is close enough
     * to its destination to descend.
     * @param isOriginLeaving Whether the content the element
     * comes from may still be on top.
     */
    fun advance(
        frame: Frame,
        isArriving: Boolean,
        hasArrived: Boolean,
        isOriginLeaving: Boolean
    ): Boolean {
        height.advance(frame.nanos, frame.durationScale)
        if (isArriving && isCovered == null) {
            val isCoveredNow = isCoveredNow()
            // this may just be the content the element came
            // from, which may still fade, or stay forever
            if (hasArrived) framesOfWaiting++

            val isWorthWaiting = isOriginLeaving && framesOfWaiting <= LeavingFrames
            if (isCoveredNow && isWorthWaiting)
                isLanding = true
            else
                isCovered = isCoveredNow
        }

        return when (isCovered) {
            true -> descend(isArriving, DescentMillis, frame)
            false -> true
            null -> false
        }
    }

    /**
     * For places that are leaving, and take the element along.
     *
     * @param isMovedAlong Whether the place moves without
     * the overlay, so both copies would be seen side by side.
     */
    fun leave(frame: Frame, isMovedAlong: Boolean): Boolean {
        if (isMovedAlong) {
            height.snapTo(0f)
            drawnHeight = 0f
            return true
        }

        height.advance(frame.nanos, frame.durationScale)

        return descend(true, DescentMillis / 2, frame)
    }

    private fun descend(
        isDown: Boolean,
        durationMillis: Int,
        frame: Frame
    ): Boolean {
        val target = if (isDown) 0f else 1f
        if (height.target != target) height.animate(
            to = target,
            spec = tween(durationMillis, easing = LinearEasing),
            startNanos = frame.nanos
        )

        drawnHeight = height.value

        return isDown && !height.isRunning
    }

    private fun isCoveredNow(): Boolean {
        val bounds = bounds ?: return false
        val own = bounds.boundsInRoot
        // neighbors that only touch it are reported as well
        return bounds.calculateOcclusions().fastAny { !it.isEmpty && it.overlaps(own) }
    }
}

// the lower copy appears before, the upper fades after
private const val OverlayFadeStart = 0.75f
private const val DescentMillis = 240
private const val LeavingFrames = 5
