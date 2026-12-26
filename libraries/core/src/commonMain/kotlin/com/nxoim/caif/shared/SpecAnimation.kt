package com.nxoim.caif.shared

import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.TwoWayConverter

/**
 * Unlike an `Animatable`, this is advanced by hand and starts
 * without losing a frame. Flights have to advance their parts
 * in order, and to know how much time is left.
 */
internal class SpecAnimation<T, V : AnimationVector>(
    private val converter: TwoWayConverter<T, V>,
    private val zeroVelocity: V,
    initial: T
) {
    private var animation: TargetBasedAnimation<T, V>? = null
    private var startNanos: Long? = null

    var value = initial
        private set
    var velocity = zeroVelocity
        private set
    var target = initial
        private set

    var playedFraction = 1f
        private set

    val isRunning get() = animation != null

    val remainingNanos: Long
        get() = animation
            ?.let { ((1.0 - playedFraction) * it.durationNanos).toLong() }
            ?: 0L

    // starts on the next frame without startNanos
    fun animate(
        from: T = value,
        to: T,
        spec: FiniteAnimationSpec<T>,
        velocity: V = this.velocity,
        startNanos: Long? = null
    ) {
        value = from
        target = to
        this.velocity = velocity
        this.startNanos = startNanos
        playedFraction = 0f
        animation = TargetBasedAnimation(
            animationSpec = spec,
            typeConverter = converter,
            initialValue = from,
            targetValue = to,
            initialVelocityVector = velocity
        )
    }

    fun snapTo(value: T) = holdAt(value, zeroVelocity)

    // stops, but the next animation takes off with velocity
    fun holdAt(value: T, velocity: V) {
        this.value = value
        this.velocity = velocity
        target = value
        playedFraction = 1f
        animation = null
    }

    fun advance(frameNanos: Long, durationScale: Float) {
        val animation = animation ?: return
        val start = startNanos ?: frameNanos.also { startNanos = it }
        val playTime = ((frameNanos - start) / durationScale).toLong().coerceAtLeast(0L)

        if (animation.isFinishedFromNanos(playTime)) {
            snapTo(animation.targetValue)
        } else {
            value = animation.getValueFromNanos(playTime)
            velocity = animation.getVelocityVectorFromNanos(playTime)
            playedFraction =
                (playTime.toDouble() / animation.durationNanos).toFloat().coerceIn(0f, 1f)
        }
    }
}
