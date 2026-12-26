package com.nxoim.caif.decompose

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.round
import com.arkivanov.essenty.backhandler.BackEvent
import com.nxoim.caif.core.BaseItemAnimation
import com.nxoim.caif.core.animateFloat
import com.nxoim.caif.core.animateOffset
import com.nxoim.caif.prefabs.stack.StackItemPosition
import com.nxoim.caif.prefabs.stack.TargetProximityCapability
import com.nxoim.caif.prefabs.stack.calculateProximity
import com.nxoim.caif.prefabs.stack.isTopmost
import com.nxoim.caif.springs.smooth
import com.nxoim.caif.springs.springA
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource


class CupertinoStackAnimation(
    private val overlayAlphaPerDepth: Float = CupertinoOverlayAlphaPerDepthDefault,
    slideSpec: StackAnimationContext.() -> AnimationSpec<Offset> = {
        springA(
            duration = CupertinoSlideDurationDefault.let { if (position is StackItemPosition.Removed) it * 0.95 else it},
            bounce =  if (position is StackItemPosition.Removed) 0.1f else 0f,
            visibilityThreshold = HalfPixel
        )
    },
    overlayAlphaSpec: StackAnimationContext.() -> AnimationSpec<Float> = {
        springA(
            duration = CupertinoSlideDurationDefault,
            visibilityThreshold = CupertinoOverlayAlphaThreshold
        )
    },
) : BaseItemAnimation<StackAnimationContext>(),
    SwipeCapability,
    TargetProximityCapability<StackAnimationContext> {
    private val slide = animateOffset(
        spec = slideSpec,
        stopOnTargetReached = { position is StackItemPosition.Removed },
        value = { cupertinoSlideOffset() },
    )

    private val overlayAlpha = animateFloat(
        spec = overlayAlphaSpec,
        value = { cupertinoOverlayAlpha(position, overlayAlphaPerDepth) },
    )

    override val modifier: Modifier = Modifier
        .drawWithContent {
            drawContent()
            if (overlayAlpha.value > 0f) {
                drawRect(Color.Black.copy(alpha = overlayAlpha.value.coerceAtMost(1f)))
            }
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                withMotionFrameOfReferencePlacement {
                    placeable.placeRelative(slide.value.round())
                }
            }
        }

    override fun StackAnimationContext.isVisibleWhen() = position.isTopmost

    override fun proximity(
        to: StackAnimationContext,
        from: StackAnimationContext?
    ) = calculateProximity(slide.value.x, to, from ?: currentContext) {
        cupertinoSlideOffset().x
    }

    context(density: Density)
    override fun onSwipeUpdate(delta: Offset) {
        val context = currentContext ?: return
        val width = context.environment.viewportSize.width
        val parallax = context.cupertinoParallax()
        val rest = context.cupertinoSlideOffset().x
        val x = (slide.value.x + delta.x * parallax).coerceIn(rest, rest + width * parallax)

        slide.value = Offset(x, 0f)
        if (!context.position.isTopmost)
            overlayAlpha.value = overlayAlphaPerDepth * -x / (width * CupertinoParallax)
    }

    context(density: Density)
    override fun onSwipeEnd(velocity: Velocity) {
        val context = currentContext ?: return
        slide.prepareVelocity(Offset(velocity.x * 1.5f, 0f))
        if (!context.position.isTopmost)
            overlayAlpha.prepareVelocity(
                -overlayAlphaPerDepth * velocity.x / context.environment.viewportSize.width
            )
    }
}

class MaterialStackAnimation(
    horizontalBiasSpec: StackAnimationContext.() -> AnimationSpec<Float> = {
        smooth(
            duration = MaterialSpringDurationDefault,
            visibilityThreshold = halfPixelBias
        )
    },
    verticalDeltaSpec: StackAnimationContext.() -> AnimationSpec<Float> = {
        smooth(duration = MaterialSpringDurationDefault, visibilityThreshold = 1f)
    },
    scaleSpec: StackAnimationContext.() -> AnimationSpec<Float> = {
        smooth(
            duration = MaterialSpringDurationDefault,
            visibilityThreshold = halfPixelBias
        )
    },
    alphaSpec: StackAnimationContext.() -> AnimationSpec<Float> = { smooth(duration = MaterialSpringDurationDefault) },
    overlayAlphaSpec: StackAnimationContext.() -> AnimationSpec<Float> = { smooth(duration = MaterialSpringDurationDefault) },
) : BaseItemAnimation<StackAnimationContext>(),
    PredictiveBackCapability,
    TargetProximityCapability<StackAnimationContext> {
    private val velocityTracker = VelocityTracker()
    private var trackingStart: TimeMark? = null
    private var previousTouchPosition = Offset.Zero

    private val animatedHorizontalBias = animateFloat(
        spec = horizontalBiasSpec,
        value = { 0f },
    )

    private val animatedVerticalDelta = animateFloat(
        spec = verticalDeltaSpec,
        value = { 0f },
    )

    private val animatedScaleFraction = animateFloat(
        spec = scaleSpec,
        value = { materialScale() },
    )

    private val animatedAlpha = animateFloat(
        spec = alphaSpec,
        stopOnTargetReached = { position is StackItemPosition.Removed },
        value = { if (position is StackItemPosition.Removed) 0f else 1f },
    )

    private val animatedOverlayAlpha = animateFloat(
        spec = overlayAlphaSpec,
        value = { 0f },
    )

    // the item only previews where it is going
    override val isDragged get() = false

    // keys have no touch position. the preview just plays,
    // too fast for anything to travel along
    private var isTouched by mutableStateOf(false)

    private val isTopmost get() = currentContext?.position?.isTopmost == true
    private var swipeEdge = BackEvent.SwipeEdge.UNKNOWN
    private var currentHorizontalBias = 0f
    private var currentUnderlyingHorizontalBias = 0f
    private var currentVerticalOffset = 0f

    override val modifier: Modifier = Modifier
        .drawWithContent {
            drawContent()
            if (animatedOverlayAlpha.value > 0f) {
                drawRect(Color.Black.copy(alpha = animatedOverlayAlpha.value.coerceIn(0f, 1f)))
            }
        }
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                withMotionFrameOfReferencePlacement {
                    placeable.placeWithLayer(
                        x = (animatedHorizontalBias.value * placeable.width).roundToInt(),
                        y = animatedVerticalDelta.value.roundToInt(),
                    ) {
                        scaleX = animatedScaleFraction.value
                        scaleY = animatedScaleFraction.value
                        alpha = animatedAlpha.value.coerceIn(0f, 1f)
                    }
                }
            }
        }

    override fun StackAnimationContext.isVisibleWhen() = position.isTopmost

    override fun proximity(
        to: StackAnimationContext,
        from: StackAnimationContext?
    ) = if (isTouched)
        calculateProximity(animatedScaleFraction.value, to, from ?: currentContext) { materialScale() }
    else
        0f

    override fun onStart(
        progress: Float,
        touchPosition: Offset,
        swipeEdge: BackEvent.SwipeEdge
    ) {
        velocityTracker.resetTracking()
        trackingStart = TimeSource.Monotonic.markNow()
        previousTouchPosition = touchPosition
        isTouched = touchPosition != Offset.Zero
        this.swipeEdge = swipeEdge
        currentHorizontalBias = predictiveBackHorizontalBias(progress, swipeEdge)
        currentUnderlyingHorizontalBias = predictiveBackUnderlyingHorizontalBias()
        currentVerticalOffset = 0f

        animatedHorizontalBias.value =
            if (isTopmost) currentHorizontalBias else currentUnderlyingHorizontalBias
        animatedScaleFraction.value =
            if (isTopmost) predictiveBackScale(progress) else predictiveBackUnderlyingScale(progress)
        animatedVerticalDelta.value = currentVerticalOffset
        animatedOverlayAlpha.value =
            if (isTopmost) 0f else predictiveBackUnderlyingOverlayAlpha(progress)
        record(progress, touchPosition.y)
    }

    override fun onProgress(
        progress: Float,
        touchPosition: Offset,
        swipeEdge: BackEvent.SwipeEdge
    ) {
        val delta = touchPosition - previousTouchPosition
        previousTouchPosition = touchPosition
        this.swipeEdge = swipeEdge
        currentHorizontalBias = predictiveBackHorizontalBias(progress, swipeEdge)
        currentUnderlyingHorizontalBias = predictiveBackUnderlyingHorizontalBias()
        currentVerticalOffset += delta.y / PredictiveBackVerticalDamping

        animatedVerticalDelta.value = currentVerticalOffset
        if (isTopmost) {
            animatedHorizontalBias.value = currentHorizontalBias
            animatedScaleFraction.value = predictiveBackScale(progress)
            animatedOverlayAlpha.value = 0f
        } else {
            animatedHorizontalBias.value = currentUnderlyingHorizontalBias
            animatedScaleFraction.value = predictiveBackUnderlyingScale(progress)
            animatedOverlayAlpha.value = predictiveBackUnderlyingOverlayAlpha(progress)
        }
        record(progress, touchPosition.y)
    }

    override fun onEnd() {
        val velocity = velocityTracker.calculateVelocity()
        if (isTopmost) {
            val direction = predictiveBackHorizontalBiasDirection(swipeEdge)
            val horizontalVelocity = velocity.x * direction
            animatedHorizontalBias.prepareVelocity(horizontalVelocity)
        }
        animatedVerticalDelta.prepareVelocity(velocity.y / PredictiveBackVerticalDamping)
    }

    private fun record(progress: Float, touchY: Float) {
        val timestamp = trackingStart?.elapsedNow()?.inWholeMilliseconds ?: return
        velocityTracker.addPosition(timestamp, Offset(progress, touchY))
    }
}

private fun StackAnimationContext.cupertinoSlideOffset(): Offset =
    when (val currentPosition = position) {
        StackItemPosition.PreEntered,
        StackItemPosition.Removed -> Offset(environment.viewportSize.width * 1.05f, 0f)
        is StackItemPosition.Inside -> Offset(
            (-environment.viewportSize.width * CupertinoParallax) * currentPosition.index,
            0f,
        )
    }

private fun StackAnimationContext.cupertinoParallax() =
    if (position is StackItemPosition.Inside && !position.isTopmost)
        CupertinoParallax
    else
        1f


private fun cupertinoOverlayAlpha(
    position: StackItemPosition,
    overlayAlphaPerDepth: Float = CupertinoOverlayAlphaPerDepthDefault,
): Float = when (position) {
    StackItemPosition.PreEntered,
    StackItemPosition.Removed -> 0f

    is StackItemPosition.Inside ->
        (position.index * overlayAlphaPerDepth).coerceAtMost(1f)
}

private fun StackAnimationContext.materialScale(): Float =
    if (position is StackItemPosition.Removed) PredictiveBackScaleAtFullProgress else 1f

private fun predictiveBackScale(progress: Float): Float =
    1f - (1f - PredictiveBackScaleAtFullProgress) * progress.coerceIn(0f, 1f)

private fun predictiveBackUnderlyingScale(progress: Float): Float =
    1f - (1f - PredictiveBackUnderlyingScaleAtFullProgress) * progress.coerceIn(0f, 1f)

private fun predictiveBackUnderlyingOverlayAlpha(progress: Float): Float =
    (1f - progress.coerceIn(0f, 1f)) * PredictiveBackUnderlyingInitialOverlayAlpha

private fun predictiveBackHorizontalBias(
    progress: Float,
    swipeEdge: BackEvent.SwipeEdge,
): Float = predictiveBackHorizontalBiasDirection(swipeEdge) *
        PredictiveBackHorizontalOffsetAtFullProgress * progress.coerceIn(0f, 1f)

private fun predictiveBackHorizontalBiasDirection(
    swipeEdge: BackEvent.SwipeEdge,
): Float = when (swipeEdge) {
    BackEvent.SwipeEdge.LEFT -> 1f
    BackEvent.SwipeEdge.RIGHT -> -1f
    BackEvent.SwipeEdge.UNKNOWN -> 0f
}

private fun predictiveBackUnderlyingHorizontalBias(): Float =
    -PredictiveBackUnderlyingHorizontalOffset

private val CupertinoSlideDurationDefault = 320.milliseconds
private val MaterialSpringDurationDefault = 300.milliseconds

// leaves the screen at speed instead of slowing down
// at its edge. nothing is seen of the bounce itself
private const val CupertinoParallax = 0.3f
private const val CupertinoOverlayAlphaPerDepthDefault = 0.1f
private const val CupertinoOverlayAlphaThreshold = 0.001f
private const val PredictiveBackScaleAtFullProgress = 0.85f
private const val PredictiveBackUnderlyingScaleAtFullProgress = 0.90f
private const val PredictiveBackHorizontalOffsetAtFullProgress = 0.15f
private const val PredictiveBackUnderlyingHorizontalOffset = 0.20f
private const val PredictiveBackUnderlyingInitialOverlayAlpha = 0.25f
private const val PredictiveBackVerticalDamping = 10f
private val HalfPixel = Offset(0.5f, 0.5f)
private val StackAnimationContext.halfPixelBias: Float
    get() = 0.5f / environment.viewportSize.width