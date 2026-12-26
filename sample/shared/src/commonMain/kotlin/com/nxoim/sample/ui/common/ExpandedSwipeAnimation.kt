package com.nxoim.sample.ui.common

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.nxoim.caif.core.BaseItemAnimation
import com.nxoim.caif.core.animateFloat
import com.nxoim.caif.core.animateOffset
import com.nxoim.caif.decompose.StackAnimationContext
import com.nxoim.caif.decompose.SwipeCapability
import com.nxoim.caif.prefabs.stack.StackItemPosition
import com.nxoim.caif.prefabs.stack.TargetProximityCapability
import com.nxoim.caif.prefabs.stack.calculateProximity
import com.nxoim.caif.prefabs.stack.isTopmost
import com.nxoim.caif.springs.smooth
import kotlin.math.sqrt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

internal class ExpansionSwipeStackAnimation(
    private val maximumDistance: Dp = 800.dp,
    private val scaleReduction: Float = ExpandedSwipeScaleReductionDefault,
    private val minimumScale: Float = ExpandedSwipeMinimumScaleDefault,
    backgroundContentScale: Float = ExpandedSwipeBackgroundContentScaleDefault,
    overlayAlphaPerDepth: Float = ExpandedSwipeOverlayAlphaPerDepthDefault,
    springDuration: Duration = 300.milliseconds,
) : BaseItemAnimation<StackAnimationContext>(),
    SwipeCapability,
    TargetProximityCapability<StackAnimationContext> {
    private val StackAnimationContext.scaleOnePixel get() = 1f / maxOf(environment.viewportSize.width, environment.viewportSize.height)

    private val StackAnimationContext.restingScale
        get() = if (position is StackItemPosition.Removed) 0.6f else 1f

    private val offset = animateOffset(
        spec = { smooth(duration = springDuration, visibilityThreshold = Offset.VisibilityThreshold) },
        value = { Offset.Zero },
    )

    private val scale = animateFloat(
        spec = { smooth(duration = springDuration, visibilityThreshold = scaleOnePixel) },
        value = { restingScale },
    )

    private val animatedAlpha = animateFloat(
        spec = { smooth(duration = springDuration) },
        stopOnTargetReached = { position is StackItemPosition.Removed },
        value = { if (position is StackItemPosition.Removed) 0f else 1f },
    )

    private val contentScale = animateFloat(
        spec = { smooth(duration = springDuration, visibilityThreshold = scaleOnePixel) },
        value = {
            if ((position as? StackItemPosition.Inside)?.index == 1)
                backgroundContentScale
            else
                1f
        },
    )

    // how far what is above was dragged. settles like it does,
    // so that this is still there until it is covered again
    private val uncoveredBy = animateOffset(
        spec = { smooth(duration = springDuration, visibilityThreshold = Offset.VisibilityThreshold) },
        value = { Offset.Zero },
    )

    private val overlayAlpha = animateFloat(
        spec = { smooth(duration = springDuration) },
        value = {
            val depth = (position as? StackItemPosition.Inside)?.index ?: 0
            (depth * overlayAlphaPerDepth).coerceAtMost(1f)
        },
    )

    override val modifier = Modifier
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)

            layout(placeable.width, placeable.height) {
                withMotionFrameOfReferencePlacement {
                    placeable.placeRelativeWithLayer(offset.value.round()) {
                        scaleX = scale.value
                        scaleY = scale.value
                        alpha = animatedAlpha.value.coerceIn(0f, 1f)
                    }
                }
            }
        }
        .shrinksContent { contentScale.value }
        .drawWithContent {
            drawContent()
            val uncovered = swipeDistanceFraction(uncoveredBy.value, maximumDistance.toPx())
            val alpha = overlayAlpha.value * (1f - uncovered)
            if (alpha > 0f) {
                drawRect(Color.Black.copy(alpha = alpha.coerceAtMost(1f)))
            }
        }

    override fun StackAnimationContext.isVisibleWhen(): Boolean = position.isTopmost

    override fun proximity(
        to: StackAnimationContext,
        from: StackAnimationContext?
    ) = calculateProximity(scale.value, to, from ?: currentContext) { restingScale }

    context(density: Density)
    override fun onSwipeUpdate(delta: Offset) {
        if (currentContext?.position?.isTopmost == true) {
            offset.value += delta
            val maxPx = with(density) { maximumDistance.toPx() }
            scale.value = (1f - swipeDistanceFraction(offset.value, maxPx) * scaleReduction)
                .coerceAtLeast(minimumScale)
        } else {
            uncoveredBy.value += delta
        }
    }

    context(density: Density)
    override fun onSwipeEnd(velocity: Velocity) {
        if (currentContext?.position?.isTopmost == true) {
            offset.prepareVelocity(Offset(velocity.x, velocity.y))
        } else {
            uncoveredBy.prepareVelocity(Offset(velocity.x, velocity.y))
        }
    }
}

private fun swipeDistanceFraction(offset: Offset, maximumDistance: Float): Float {
    if (maximumDistance <= 0f) return 0f
    return sqrt(offset.x * offset.x + offset.y * offset.y) / maximumDistance
}

private const val ExpandedSwipeScaleReductionDefault = 0.35f
private const val ExpandedSwipeMinimumScaleDefault = 0.85f
private const val ExpandedSwipeBackgroundContentScaleDefault = 0.9f
private const val ExpandedSwipeOverlayAlphaPerDepthDefault = 0.3f
