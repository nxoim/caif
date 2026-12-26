package com.nxoim.caif.shared

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.ui.geometry.Rect
import com.nxoim.caif.springs.smooth

/**
 * Picks a spec by the distance to travel, in the coordinates
 * of the [SharedElementLayout].
 */
fun interface SharedBoundsSpec {
    fun create(origin: Rect, destination: Rect): FiniteAnimationSpec<Rect>
}

/**
 * Not a lambda, as those are never equal.
 */
internal data class UniformBoundsSpec(
    private val spec: FiniteAnimationSpec<Rect>
) : SharedBoundsSpec {
    override fun create(origin: Rect, destination: Rect) = spec
}

internal val RectOnePixel = Rect(1f, 1f, 1f, 1f)
internal val DefaultBoundsSpring = smooth(visibilityThreshold = RectOnePixel)
