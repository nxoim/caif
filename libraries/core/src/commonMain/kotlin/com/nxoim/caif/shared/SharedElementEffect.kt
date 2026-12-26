package com.nxoim.caif.shared

import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.fastForEach

/**
 * Draws what is inside of the container in flight. Its bounds
 * and shape are not up to the effect.
 *
 * ```kotlin
 * val Wipe = SharedElementEffect { contents ->
 *     contents.origin?.draw()
 *     clipRect(right = size.width * contents.progress) {
 *         contents.destination.draw()
 *     }
 * }
 * ```
 */
@Stable
fun interface SharedElementEffect {
    /**
     * Uses the coordinates and the size of the container.
     */
    fun DrawScope.draw(contents: SharedElementContents)

    companion object {
        /**
         * Fades with opacities that always add up to 100%, so
         * nothing shines through opaque contents. Where only
         * one of them reaches, it is drawn as is.
         */
        val Crossfade: SharedElementEffect = SharedElementEffect { crossfade(it) }

        /**
         * Shows the destination from the start, for contents that
         * look the same anyway.
         */
        val DestinationOnly: SharedElementEffect = SharedElementEffect { it.destination.draw() }

        /**
         * Shows one capture of the [of] content twice, fitted
         * the way each place asks for, and combines both with
         * [effect]. The other content may be empty.
         */
        fun duplicate(
            of: SharedElementSide = SharedElementSide.Destination,
            effect: SharedElementEffect = Crossfade
        ): SharedElementEffect = DuplicateEffect(of, effect)
    }
}

/**
 * One of the two places an element flies between.
 */
enum class SharedElementSide { Origin, Destination }

/**
 * What there is to draw at a point of a flight.
 */
interface SharedElementContents {
    /**
     * From 0, at the origin, to 1, at the destination.
     */
    val progress: Float

    /**
     * Null if the origin never got to draw anything.
     */
    val origin: SharedElementContent?
    val destination: SharedElementContent

    /**
     * Of the container's center, in pixels per second.
     */
    val velocity: Velocity
}

/**
 * What a place looks like, without animations around it.
 */
sealed interface SharedElementContent {
    /**
     * Where its [SharedContentSizing] puts the content.
     */
    val placement: Rect

    /**
     * This content, but fitted like [other] is.
     */
    fun fittedLike(other: SharedElementContent): SharedElementContent

    /**
     * Every call draws an independent copy.
     */
    context(scope: DrawScope)
    fun draw(
        alpha: Float = 1f,
        blendMode: BlendMode = BlendMode.SrcOver,
        colorFilter: ColorFilter? = null,
    )
}

internal class FlightContents(
    override val progress: Float,
    override val origin: SharedElementContent?,
    override val destination: SharedElementContent,
    override val velocity: Velocity
) : SharedElementContents

private data class DuplicateEffect(
    private val of: SharedElementSide,
    private val effect: SharedElementEffect
) : SharedElementEffect {
    override fun DrawScope.draw(contents: SharedElementContents) {
        val origin = contents.origin ?: contents.destination
        val source = if (of == SharedElementSide.Destination) contents.destination else origin
        val copies = FlightContents(
            progress = contents.progress,
            origin = source.fittedLike(origin),
            destination = source.fittedLike(contents.destination),
            velocity = contents.velocity
        )

        with(effect) { draw(copies) }
    }
}

private fun DrawScope.crossfade(contents: SharedElementContents) {
    val progress = contents.progress
    val origin = contents.origin as FittedContent?
    val destination = contents.destination as FittedContent

    val destinationCoverage = destination.coverage()
    if (origin == null || progress >= 1f && destinationCoverage == Coverage.Everything) {
        return destination.draw()
    }

    val originCoverage = origin.coverage()

    // where only one content reaches, fading would make the
    // element translucent. both sides overlap, as antialiased
    // edges are translucent, too. the last part fades what
    // reaches past its coverage
    clipOut(originCoverage) {
        destination.draw()
        origin.draw(alpha = 1f - progress)
    }

    clipOut(destinationCoverage) {
        origin.draw()
        destination.draw(alpha = progress)
    }

    isolated {
        origin.draw(alpha = 1f - progress)
        destination.draw(alpha = progress, blendMode = BlendMode.Plus)
        eraseOutside(originCoverage)
        eraseOutside(destinationCoverage)
    }
}

private inline fun DrawScope.clipOut(coverage: Coverage, block: DrawScope.() -> Unit) {
    if (coverage is Coverage.Part) clipOut(coverage.cores, block)
}

// has to be called within isolated
private fun DrawScope.eraseOutside(coverage: Coverage) {
    if (coverage is Coverage.Part) clipOut(coverage.paths) {
        // buffers have whole sizes, so they are slightly larger
        val area = size.toRect().inflate(1f)
        drawRect(Color.Black, area.topLeft, area.size, blendMode = BlendMode.Clear)
    }
}

private inline fun DrawScope.clipOut(paths: List<Path>, block: DrawScope.() -> Unit) =
    withTransform(
        transformBlock = {
            paths.fastForEach { clipPath(it, ClipOp.Difference) }
        },
        drawBlock = block
    )
