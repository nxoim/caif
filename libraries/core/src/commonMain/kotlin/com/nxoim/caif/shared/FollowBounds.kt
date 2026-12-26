package com.nxoim.caif.shared

import androidx.compose.animation.core.EaseInOutExpo
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing

/**
 * Ties [SharedElementTransition.content] or
 * [SharedElementTransition.layer] to how much of its way
 * the container has covered. So a crossfade keeps up with
 * elements that are thrown, or chase a moving destination.
 *
 * ```kotlin
 * SharedElementTransition(content = followBounds())
 * ```
 *
 * They never turn back, even if the container overshoots.
 *
 * @param easing Turns the container's progress into theirs.
 * By default almost everything happens around the middle.
 * [LinearEasing] shows both contents for longer, as springs
 * slow down towards the end.
 * @param otherwise What drives elements that hardly move.
 */
fun followBounds(
    easing: Easing = EaseInOutExpo,
    otherwise: FiniteAnimationSpec<Float> = DefaultContentSpec
): FiniteAnimationSpec<Float> = FollowBoundsSpec(easing, otherwise)

internal data class FollowBoundsSpec(
    val easing: Easing,
    private val otherwise: FiniteAnimationSpec<Float>
) : FiniteAnimationSpec<Float> by otherwise
