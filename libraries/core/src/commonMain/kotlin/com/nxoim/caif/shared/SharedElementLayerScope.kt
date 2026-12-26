package com.nxoim.caif.shared

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.DefaultCameraDistance
import androidx.compose.ui.graphics.DefaultShadowColor
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Interpolatable
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.setOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.layer.CompositingStrategy as LayerCompositingStrategy

/**
 * What a shared element looks like at a place, like with
 * `Modifier.graphicsLayer`. In flight the container gets a blend
 * of both by [progress], so each place only describes itself:
 *
 * - Numbers and colors are mixed.
 * - Shapes turn into each other if they are `Interpolatable`
 *   with one another, like rounded corners. Any other shape
 *   is the destination's from the start.
 * - What can't be mixed, like [renderEffect], is the
 *   destination's, or else the origin's.
 * - [clip] is on in flight, unless either place turns it off.
 *
 * ```kotlin
 * Modifier.sharedElement("card") {
 *     shape = cardShape
 *     clip = true
 *     rotationY = (velocity.x / 200f).coerceIn(-12f, 12f)
 * }
 * ```
 */
sealed interface SharedElementLayerScope : GraphicsLayerScope {
    /**
     * From 0, at the [origin], to 1, at the [destination]. See
     * [SharedElementTransition.layer].
     */
    val progress: Float

    /**
     * Of the container's center, in pixels per second, also
     * while a gesture scrubs it.
     */
    val velocity: Velocity

    /**
     * For a look only needed on the way, like a shadow.
     */
    val isInFlight: Boolean

    /**
     * Where the flight took off, or was interrupted last, in the
     * coordinates of the [SharedElementLayout]. The same as
     * [destination] while the element is in its place.
     */
    val origin: Rect

    /**
     * Where the element belongs, in the same coordinates.
     */
    val destination: Rect
}

internal class RestingLayerScope(
    scope: GraphicsLayerScope
) : SharedElementLayerScope, GraphicsLayerScope by scope {
    override val progress get() = 1f
    override val velocity get() = Velocity.Zero
    override val isInFlight get() = false
    override val origin get() = size.toRect()
    override val destination get() = origin
}

internal class FlightLayerScope(
    override val size: Size,
    density: Density,
    override val progress: Float,
    override val velocity: Velocity,
    override val origin: Rect,
    override val destination: Rect,
) : SharedElementLayerScope {
    // GraphicsLayerScope() always has a density of 1
    override val density = density.density
    override val fontScale = density.fontScale
    override val isInFlight get() = true

    override var scaleX = 1f
    override var scaleY = 1f
    override var alpha = 1f
    override var translationX = 0f
    override var translationY = 0f
    override var shadowElevation = 0f
    override var ambientShadowColor = DefaultShadowColor
    override var spotShadowColor = DefaultShadowColor
    override var rotationX = 0f
    override var rotationY = 0f
    override var rotationZ = 0f
    override var cameraDistance = DefaultCameraDistance
    override var transformOrigin = TransformOrigin.Center
    override var shape: Shape = RectangleShape
    override var clip = false
    override var renderEffect: RenderEffect? = null
    override var blendMode = BlendMode.SrcOver
    override var colorFilter: ColorFilter? = null
    override var compositingStrategy = CompositingStrategy.Auto
    override var outsets = LayerOutsets.Zero

    // does everything but clipping, which is up to the caller
    fun applyTo(layer: GraphicsLayer, outline: Outline) {
        layer.scaleX = scaleX
        layer.scaleY = scaleY
        layer.alpha = alpha
        layer.translationX = translationX
        layer.translationY = translationY
        layer.setOutline(outline)
        layer.shadowElevation = shadowElevation
        layer.ambientShadowColor = ambientShadowColor
        layer.spotShadowColor = spotShadowColor
        layer.rotationX = rotationX
        layer.rotationY = rotationY
        layer.rotationZ = rotationZ
        layer.cameraDistance = cameraDistance
        layer.pivotOffset = Offset(
            transformOrigin.pivotFractionX * size.width,
            transformOrigin.pivotFractionY * size.height
        )
        layer.renderEffect = renderEffect
        layer.blendMode = blendMode
        layer.colorFilter = colorFilter
        layer.compositingStrategy = when (compositingStrategy) {
            CompositingStrategy.Offscreen -> LayerCompositingStrategy.Offscreen
            CompositingStrategy.ModulateAlpha -> LayerCompositingStrategy.ModulateAlpha
            else -> LayerCompositingStrategy.Auto
        }
        layer.setOutsets(
            left = outsets.left.roundToPx(),
            top = outsets.top.roundToPx(),
            right = outsets.right.roundToPx(),
            bottom = outsets.bottom.roundToPx()
        )
    }
}

internal fun blend(from: FlightLayerScope, to: FlightLayerScope): FlightLayerScope {
    val fraction = to.progress
    fun mix(property: FlightLayerScope.() -> Float) = lerp(from.property(), to.property(), fraction)

    val blended = with(to) {
        FlightLayerScope(
            size = size,
            density = this,
            progress = progress,
            velocity = velocity,
            origin = origin,
            destination = destination
        )
    }

    blended.shape = lerp(from.shape, to.shape, fraction)
    blended.clip = from.clip && to.clip
    blended.scaleX = mix { scaleX }
    blended.scaleY = mix { scaleY }
    blended.alpha = mix { alpha }
    blended.translationX = mix { translationX }
    blended.translationY = mix { translationY }
    blended.shadowElevation = mix { shadowElevation }
    blended.ambientShadowColor = lerp(from.ambientShadowColor, to.ambientShadowColor, fraction)
    blended.spotShadowColor = lerp(from.spotShadowColor, to.spotShadowColor, fraction)
    blended.rotationX = mix { rotationX }
    blended.rotationY = mix { rotationY }
    blended.rotationZ = mix { rotationZ }
    blended.cameraDistance = mix { cameraDistance }
    blended.transformOrigin = TransformOrigin(
        mix { transformOrigin.pivotFractionX },
        mix { transformOrigin.pivotFractionY }
    )

    fun <T> either(default: T, property: FlightLayerScope.() -> T): T =
        to.property().takeIf { it != default } ?: from.property()
    blended.renderEffect = either(null) { renderEffect }
    blended.colorFilter = either(null) { colorFilter }
    blended.blendMode = either(BlendMode.SrcOver) { blendMode }
    blended.compositingStrategy = either(CompositingStrategy.Auto) { compositingStrategy }
    blended.outsets = either(LayerOutsets.Zero) { outsets }

    return blended
}

/**
 * Just [to] if the shapes aren't [Interpolatable].
 */
@Suppress("NOTHING_TO_INLINE")
private inline fun lerp(from: Shape, to: Shape, fraction: Float): Shape {
    if (from == to) return to

    val blended = (from as? Interpolatable)?.lerp(to, fraction)
        ?: (to as? Interpolatable)?.lerp(from, 1f - fraction)
    return blended as? Shape ?: to
}