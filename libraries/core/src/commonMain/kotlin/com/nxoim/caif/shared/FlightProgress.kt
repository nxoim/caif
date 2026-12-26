package com.nxoim.caif.shared

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.util.lerp
import com.nxoim.caif.utils.AnimationVector1DZero

/**
 * How far the layer or the content of a flight is, by an
 * animation or along with the container.
 */
internal class FlightProgress {
    private val animation = SpecAnimation(
        Float.VectorConverter,
        AnimationVector1DZero,
        0f
    )

    // from curveStart to 1, null if nothing is followed
    private var easing: Easing? = null
    private var curveStart = 0f

    // how much of its way the container covered since
    private var covered = 0f

    val value get() = valueAfter(0f)
    val isRunning get() = easing != null || animation.isRunning
    val isWithdrawing get() = animation.isRunning && animation.target == 0f

    // unknown while following, but at most the container's
    val remainingNanos get() = animation.remainingNanos

    // the value after a gesture with that much of the rest
    fun valueAfter(fraction: Float): Float {
        val easing = easing ?: return lerp(animation.value, 1f, fraction)
        return lerp(curveStart, 1f, easing.transform(lerp(covered, 1f, fraction)))
    }

    /**
     * Goes on from the current [value].
     *
     * @param canFollow If the container moves enough.
     */
    fun start(
        spec: FiniteAnimationSpec<Float>,
        canFollow: Boolean,
        startNanos: Long?
    ) {
        if (spec is FollowBoundsSpec && canFollow) {
            follow(spec.easing)
        } else {
            stopFollowing()
            animation.animate(to = 1f, spec = spec, startNanos = startNanos)
        }
    }

    /**
     * @param wayLeft How much is left of the last frame's way.
     */
    fun advance(frame: Frame, wayLeft: Float) = when {
        easing == null -> animation.advance(frame.nanos, frame.durationScale)
        wayLeft <= 0f -> snapTo(1f)
        else -> covered = 1f - (1f - covered) * wayLeft
    }

    fun snapTo(value: Float) {
        easing = null
        animation.snapTo(value)
    }

    fun hold(fraction: Float = 0f) {
        if (easing == null)
            snapTo(valueAfter(fraction).coerceIn(0f, 1f))
        else
            covered = lerp(covered, 1f, fraction).coerceIn(0f, 1f)
    }

    fun withdraw(spec: FiniteAnimationSpec<Float>) {
        stopFollowing()
        animation.animate(to = 0f, spec = spec)
    }

    // the origin and the destination have swapped
    fun mirror() {
        stopFollowing()
        animation.holdAt(1f - value, AnimationVector1D(-animation.velocity.value))
    }

    private fun follow(easing: Easing) {
        // continues after a gesture instead of starting over
        if (this.easing == easing) return
        curveStart = value
        covered = 0f
        snapTo(curveStart)
        this.easing = easing
    }

    private fun stopFollowing() {
        if (easing != null) snapTo(value)
    }
}
