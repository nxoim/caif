package com.nxoim.caif.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DelegatableNode.RegistrationHandle
import androidx.compose.ui.spatial.RelativeLayoutBounds
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.toSize

/**
 * A place a shared element can be at. Outlives its modifier
 * while the element still has to come from there.
 */
internal class Participant(
    val element: SharedElement,
    val layer: GraphicsLayer,
    var config: SharedElementConfig,
    // redraws the place, which may be what draws the flight
    private val invalidate: (Participant) -> Unit,
    // reports the bounds, and what is drawn above them
    val observeBounds: ((RelativeLayoutBounds) -> Unit) -> RegistrationHandle,
) {
    // the closest place around this one, which clips it
    var parent: Participant? = null
    val depth: Int get() = parent
        ?.let { it.depth + 1 }
        ?: 0

    // whether it is captured there, and drawn elsewhere
    val isWithinFlight: Boolean
        get() = parent
            ?.let { it.role == Role.InFlight || it.isWithinFlight }
            ?: false

    var role = Role.InPlace
        set(value) {
            if (field == value) return
            field = value
            if (value != Role.InFlight) remeasureTo = null
            updateTrace()
            invalidate()
        }

    var isAttached = true

    // false if it is still here, but not shared anymore
    var isContentGone = false
    var isPlaced = false
    var isDestination = false
    val canHoldElement get() = isAttached && isPlaced && isDestination

    var presence: SharedElementPresence? = null
    // content that is gone can't be scrubbed
    val seekingPresence
        get() = presence?.takeIf { isAttached && it.seekFraction != null }
    val isUndecided get() = isAttached && presence?.isUndecided == true

    var density = Density(1f)
    var layoutDirection = LayoutDirection.Ltr

    // size in the layout when not affected by a flight
    var naturalSize = IntSize.Zero

    var capturedSize = IntSize.Zero

    var remeasureTo: IntSize? by mutableStateOf(null)

    var hasNaturalChildren = false

    var isLarger = true

    // null if measured with the size of the container instead
    val scale: SharedContentSizing.Scale?
        get() {
            val sizing = config.sizing
            val isRemeasured = sizing == SharedContentSizing.Remeasure || hasNaturalChildren
            return when {
                sizing is SharedContentSizing.Scale -> sizing
                sizing == SharedContentSizing.Auto && isLarger -> Covering
                // content that is gone can't be measured
                isRemeasured && isAttached -> null
                else -> FillingWidth
            }
        }

    val tracker = BoundsVelocityTracker()

    /**
     * What this looks like within the element around it, or null
     * if there is none. That one may leave the composition as
     * a picture, but this can still disappear from it.
     */
    val traceInParent: GraphicsLayer?
        get() {
            if (trace == null && parent != null) {
                trace = element.scope.graphicsContext.createGraphicsLayer()
                updateTrace()
            }

            return trace
        }

    /**
     * Whether a container that moves as one brings the
     * element here from [origin], as it has both within.
     */
    fun isCarriedFrom(origin: Participant) = containers.any { here ->
        here.config.transition.movesAsOne &&
                origin.containers.any { it !== here && it.element === here.element }
    }

    fun onPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        isPlaced = true
        refresh()
    }

    fun onStyled(shape: Shape, clip: Boolean) {
        restingShape = shape
        isClippedInPlace = clip
    }

    fun observeFrame(frame: Frame) {
        presence?.observeFrame(frame)
    }

    /**
     * Where the content is visible right now, including the
     * transformations around it, or was seen last.
     */
    fun visibleBounds(): Rect = element.scope.windowToRoot(visibleBoundsInWindow())

    // unlike visibleBounds, stays correct if the layout moves
    fun visibleBoundsInWindow(): Rect {
        refresh()
        return lastBounds.translate(lastRootPosition)
    }

    /**
     * How much of the position is motion to follow directly, like
     * scrolling. See `withMotionFrameOfReferencePlacement`.
     */
    fun frameOfReference(): Offset {
        refresh()
        return lastFrameOfReference
    }

    fun lookAt(
        size: Size,
        progress: Float,
        velocity: Velocity,
        origin: Rect,
        destination: Rect
    ): FlightLayerScope {
        val look = FlightLayerScope(
            size = size,
            density = density,
            progress = progress,
            velocity = velocity,
            origin = origin,
            destination = destination
        )

        // contents rarely fit a container that changes its size
        look.clip = true
        config.layer?.invoke(look)

        return look
    }

    /**
     * What the content looked like when it was measured last.
     * A shape that isn't clipped to describes the content, like
     * that of a button that rounds itself.
     */
    fun capturedOutline(): Outline {
        val size = capturedSize.toSize()
        return if (isClippedInPlace) Outline.Rectangle(size.toRect())
        else restingShape.createOutline(size, layoutDirection, density)
    }

    fun invalidate() = invalidate(this)

    fun release() {
        element.scope.graphicsContext.releaseGraphicsLayer(layer)
        trace?.let(element.scope.graphicsContext::releaseGraphicsLayer)
        trace = null
    }

    private val containers get() = generateSequence(parent) { it.parent }

    private var trace: GraphicsLayer? = null

    private fun updateTrace() {
        trace?.alpha = if (role == Role.InPlace) 1f else 0f
    }

    private var restingShape: Shape = RectangleShape
    private var isClippedInPlace = false

    private val root get() = element.scope.rootCoordinates
    private var coordinates: LayoutCoordinates? = null
    private val matrix = Matrix()
    private var lastBounds = Rect.Zero
    private var lastFrameOfReference = Offset.Zero
    private var lastRootPosition = Offset.Zero

    private fun refresh() {
        // layers and their transformations are gone by then
        val coordinates = coordinates
            ?.takeIf { isPlaced && isAttached && it.isAttached }
            ?: return
        val root = root
            ?.takeIf { it.isAttached }
            ?: return

        root.transformFrom(coordinates, matrix)
        lastBounds = matrix.map(naturalSize.toSize().toRect())
        lastRootPosition = root.positionInWindow()
        lastFrameOfReference = root.localPositionOf(coordinates) -
                root.localPositionOf(coordinates, includeMotionFrameOfReference = false)
    }
}

internal enum class Role {
    InPlace,
    InFlight,
    // an empty slot, as the element is somewhere else
    Away
}

internal val FillingWidth = SharedContentSizing.Scale(ContentScale.FillWidth)
private val Covering = SharedContentSizing.Scale(ContentScale.Crop)
