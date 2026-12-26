package com.nxoim.caif.shared

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.fastForEach
import kotlin.math.abs
import kotlin.math.roundToInt

internal sealed class FittedContent : SharedElementContent {
    abstract val container: Size
    abstract fun coverage(): Coverage

    protected abstract fun DrawScope.drawFitted()

    context(scope: DrawScope)
    override fun draw(
        alpha: Float,
        blendMode: BlendMode,
        colorFilter: ColorFilter?
    ) {
        val isPlain = blendMode == BlendMode.SrcOver && colorFilter == null
        if (isPlain && alpha <= 0f) return
        if (isPlain && alpha >= 1f) return scope.drawFitted()

        val paint = Paint().also {
            it.alpha = alpha.coerceIn(0f, 1f)
            it.blendMode = blendMode
            it.colorFilter = colorFilter
        }

        scope.drawContext.canvas.withSaveLayer(container.toRect(), paint) { scope.drawFitted() }
    }
}

internal class ParticipantContent(
    private val participant: Participant,
    override val container: Size,
    private val containerOutline: Outline,
    private val zoom: Float,
    private val scale: SharedContentSizing.Scale? = participant.scale,
) : FittedContent() {
    override val placement = scale.placementOf(
        content = participant.capturedSize,
        container = container,
        layoutDirection = participant.layoutDirection,
        zoom = zoom
    )

    override fun fittedLike(other: SharedElementContent): SharedElementContent =
        if (other is ParticipantContent)
            ParticipantContent(
                participant = participant,
                container = container,
                containerOutline = containerOutline,
                zoom = zoom,
                scale = other.scale ?: FillingWidth
            )
        else
            this

    override fun coverage(): Coverage {
        val size = participant.capturedSize.toSize()
        if (size.isEmpty()) return Coverage.Part(emptyList(), emptyList())

        val outline = participant.capturedOutline()
        if (reachesEveryCorner(outline)) return Coverage.Everything

        fun outlineWithin(target: Rect) = Path().also {
            if (target.isEmpty) return@also
            it.addOutline(outline)
            it.transform(
                Matrix().apply {
                    translate(target.left, target.top)
                    scale(target.width / size.width, target.height / size.height)
                }
            )
        }

        return Coverage.Part(
            paths = listOf(outlineWithin(placement)),
            cores = listOf(outlineWithin(placement.deflate(1f)).also { it.addSharedEdges(outline) })
        )
    }

    override fun DrawScope.drawFitted() {
        val captured = participant.capturedSize
        if (captured.width == 0 || captured.height == 0) return

        withTransform(
            transformBlock = {
                translate(placement.left, placement.top)
                scale(
                    scaleX = placement.width / captured.width,
                    scaleY = placement.height / captured.height,
                    pivot = Offset.Zero
                )
            }
        ) {
            drawLayer(participant.layer)
        }
    }

    /**
     * Avoids an outline of the other content where this one
     * ends together with the container.
     */
    private fun Path.addSharedEdges(outline: Outline) {
        val corners = when (outline) {
            is Outline.Rectangle -> RoundRect(outline.rect)
            is Outline.Rounded -> outline.roundRect
            is Outline.Generic -> return
        }

        val scaleX = placement.width / participant.capturedSize.width
        val scaleY = placement.height / participant.capturedSize.height

        val isLeftShared = abs(placement.left) <= 1f
        val isTopShared = abs(placement.top) <= 1f
        val isRightShared = abs(placement.right - container.width) <= 1f
        val isBottomShared = abs(placement.bottom - container.height) <= 1f

        // past the container, but not into an overlap
        val straight = Rect(
            left = placement.left + if (isLeftShared) -1f else 1f,
            top = placement.top + if (isTopShared) -1f else 1f,
            right = placement.right + if (isRightShared) 1f else -1f,
            bottom = placement.bottom + if (isBottomShared) 1f else -1f
        )

        fun addHorizontal(y: Float, left: CornerRadius, right: CornerRadius) {
            val start = straight.left + left.x * scaleX
            val end = straight.right - right.x * scaleX
            if (start < end) addRect(Rect(start, y - 2f, end, y + 2f))
        }

        fun addVertical(x: Float, top: CornerRadius, bottom: CornerRadius) {
            val start = straight.top + top.y * scaleY
            val end = straight.bottom - bottom.y * scaleY
            if (start < end) addRect(Rect(x - 2f, start, x + 2f, end))
        }

        with(corners) {
            if (isTopShared)
                addHorizontal(placement.top, topLeftCornerRadius, topRightCornerRadius)
            if (isBottomShared)
                addHorizontal(placement.bottom, bottomLeftCornerRadius, bottomRightCornerRadius)
            if (isLeftShared)
                addVertical(placement.left, topLeftCornerRadius, bottomLeftCornerRadius)
            if (isRightShared)
                addVertical(placement.right, topRightCornerRadius, bottomRightCornerRadius)
        }
    }

    // the content may be rounder than the container
    private fun reachesEveryCorner(outline: Outline): Boolean {
        val bounds = container.toRect()
        if (!placement.contains(bounds, tolerance = 0.5f)) return false
        if (outline is Outline.Rectangle) return true

        return outline is Outline.Rounded &&
                containerOutline is Outline.Rounded &&
                bounds.contains(placement, tolerance = 0.5f) &&
                outline.roundRect.isRoundedNoMoreThan(containerOutline.roundRect)
    }
}

/**
 * A flight, frozen when it was interrupted.
 */
internal class BlendedContent(
    private val outgoing: FittedContent?,
    private val incoming: FittedContent,
    private val progress: Float,
    private val effect: SharedElementEffect,
) : FittedContent() {
    override val container get() = incoming.container
    override val placement get() = container.toRect()
    override fun fittedLike(other: SharedElementContent) = this
    override fun coverage(): Coverage {
        val coverages = listOfNotNull(outgoing, incoming).map { it.coverage() as? Coverage.Part }
        if (coverages.any { it == null }) return Coverage.Everything

        val parts = coverages.filterNotNull()
        return Coverage.Part(
            paths = parts.flatMap { it.paths },
            cores = parts.flatMap { it.cores }
        )
    }

    override fun DrawScope.drawFitted() =
        drawEffect(
            effect,
            FlightContents(
                progress = progress,
                origin = outgoing,
                destination = incoming,
                velocity = Velocity.Zero
            )
        )
}

/**
 * The part of a container a content reaches.
 */
internal sealed interface Coverage {
    data object Everything : Coverage

    /**
     * Everything within any of the [paths]. Skia sometimes
     * fails to combine them into one.
     *
     * @property cores Slightly smaller, to overlap what is
     * drawn on both sides of the edge.
     */
    class Part(val paths: List<Path>, val cores: List<Path>) : Coverage
}

internal fun DrawScope.drawEffect(effect: SharedElementEffect, contents: SharedElementContents) =
    with(effect) { draw(contents) }

// blending then only involves what block draws
internal inline fun DrawScope.isolated(block: DrawScope.() -> Unit) =
    drawContext.canvas.withSaveLayer(size.toRect(), PlainPaint) { block() }

internal val PlainPaint = Paint()

/**
 * How much contents have to grow for one of them to reach
 * every edge. Momentum gives containers proportions neither
 * content has, which leaves gaps.
 */
internal fun zoomToCover(participants: List<Participant>, container: Size): Float {
    var smallestZoom = Float.MAX_VALUE
    participants.fastForEach {
        val placement =
            it.scale.placementOf(it.capturedSize, container, it.layoutDirection)
        if (placement.isEmpty) return@fastForEach
        if (placement.contains(container.toRect(), tolerance = 0.5f)) return 1f

        val contentScale = it.scale?.contentScale
        if (contentScale == ContentScale.FillWidth || contentScale == ContentScale.FillHeight) {
            smallestZoom = minOf(
                smallestZoom,
                maxOf(container.width / placement.width, container.height / placement.height)
            )
        }
    }

    return if (smallestZoom == Float.MAX_VALUE) 1f else maxOf(1f, smallestZoom)
}

internal fun Rect.contains(other: Rect, tolerance: Float) =
    left <= other.left + tolerance &&
            top <= other.top + tolerance &&
            right >= other.right - tolerance &&
            bottom >= other.bottom - tolerance

/**
 * @receiver Null if measured for the container.
 */
private fun SharedContentSizing.Scale?.placementOf(
    content: IntSize,
    container: Size,
    layoutDirection: LayoutDirection,
    zoom: Float = 1f
): Rect {
    if (content.width == 0 || content.height == 0) return Rect.Zero
    val contentSize = content.toSize()

    if (this == null) {
        // layouts have whole sizes, so edges would tremble
        val isMeasuredForContainer = abs(contentSize.width - container.width) <= 1.5f &&
                abs(contentSize.height - container.height) <= 1.5f

        return if (isMeasuredForContainer) container.toRect() else contentSize.toRect()
    }

    val factor = contentScale.computeScaleFactor(contentSize, container)
    val isFilling =
        contentScale == ContentScale.FillWidth || contentScale == ContentScale.FillHeight
    val scaled = Size(contentSize.width * factor.scaleX, contentSize.height * factor.scaleY) *
            if (isFilling) zoom else 1f
    if (!scaled.isSpecified) return container.toRect()

    // alignment has whole numbers, too coarse for motion
    val offset =
        alignment.align(scaled.inSubpixels(), container.inSubpixels(), layoutDirection)

    return Rect(Offset(offset.x / SubpixelSteps, offset.y / SubpixelSteps), scaled)
}

private fun Size.inSubpixels() =
    IntSize((width * SubpixelSteps).roundToInt(), (height * SubpixelSteps).roundToInt())

private fun RoundRect.isRoundedNoMoreThan(other: RoundRect) =
    topLeftCornerRadius.isWithin(other.topLeftCornerRadius) &&
            topRightCornerRadius.isWithin(other.topRightCornerRadius) &&
            bottomRightCornerRadius.isWithin(other.bottomRightCornerRadius) &&
            bottomLeftCornerRadius.isWithin(other.bottomLeftCornerRadius)

private fun CornerRadius.isWithin(other: CornerRadius) = x <= other.x + 0.5f && y <= other.y + 0.5f

private const val SubpixelSteps = 32f
