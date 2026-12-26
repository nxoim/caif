package com.nxoim.caif.shared

import androidx.collection.MutableObjectList
import androidx.collection.MutableScatterMap
import androidx.collection.MutableScatterSet
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.fastFirstOrNull
import androidx.compose.ui.util.fastForEach
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext

/**
 * Shared elements fly within this, above everything else
 * in [content]. Usually wraps the whole app, but may be as
 * small as a single component.
 *
 * @param transition What elements use unless they
 * ask for something else, also in nested layouts. See
 * [ProvideSharedElementTransition] to change it for some of
 * the [content].
 * @param enabled Turning this off ends every flight at once,
 * and leaves regular content behind.
 */
@Composable
fun SharedElementLayout(
    modifier: Modifier = Modifier,
    transition: SharedElementTransition = SharedElementTransition.Inherited,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val graphicsContext = LocalGraphicsContext.current
    val scope = remember(graphicsContext, enabled) {
        if (enabled) SharedElementScopeImpl(graphicsContext) else null
    }

    LaunchedEffect(scope) { scope?.runFrames() }
    DisposableEffect(scope) { onDispose { scope?.dispose() } }

    CompositionLocalProvider(LocalSharedElementScope provides scope) {
        ProvideSharedElementTransition(transition) {
            Box(
                modifier = modifier
                    .then(OverlayElement(scope))
                    // the overlay redraws without the content
                    .graphicsLayer(),
                content = content
            )
        }
    }
}

/**
 * The closest [SharedElementLayout]. Null if there is none
 * or it is disabled, so shared elements are regular content.
 */
val LocalSharedElementScope = staticCompositionLocalOf<SharedElementScope?> { null }

/**
 * Everything here is backed by snapshot state.
 */
@Stable
sealed interface SharedElementScope {
    /**
     * Whether any element is in flight.
     */
    val isTransitionActive: Boolean

    /**
     * Null while the element with this [key] is not in flight.
     */
    fun flightOf(key: Any): SharedElementFlight?
}

/**
 * An element on its way, backed by snapshot state.
 */
@Stable
sealed interface SharedElementFlight {
    /**
     * In the coordinates of the [SharedElementLayout].
     */
    val bounds: Rect

    /**
     * How much of the content has changed, see
     * [SharedElementTransition.content].
     */
    val contentProgress: Float

    /**
     * How fast the container's center is moving.
     */
    val velocity: Velocity
}

internal class SharedElementScopeImpl(
    val graphicsContext: GraphicsContext
) : SharedElementScope {
    override val isTransitionActive get() = flights.isNotEmpty()

    var rootCoordinates: LayoutCoordinates? = null
    var overlay: OverlayNode? = null
    var isDisposed = false
        private set

    // null while no frames are produced, so never outdated
    var lastFrameNanos: Long? = null
        private set

    var warn: (String) -> Unit = ::println
    var hasWarned = false
        private set

    private val elements = MutableScatterMap<Any, SharedElement>()

    // what forEachActive visits, reused on every frame
    private val active = MutableObjectList<SharedElement>()

    // unlike the elements, their flights are observable
    private val flights = mutableStateListOf<Flight>()

    // in drawing order, valid until the next frame
    private var flightsByHost: Map<Flight?, List<Flight>>? = null
    private val moving = MutableScatterSet<Participant>()
    private val frameRequests = Channel<Unit>(Channel.CONFLATED)

    override fun flightOf(key: Any): SharedElementFlight? =
        flights.fastFirstOrNull { it.element.key == key }

    // suspended while nothing moves
    suspend fun runFrames() {
        val durationScale = currentCoroutineContext()[MotionDurationScale]
        while (true) {
            frameRequests.receive()
            while (needsFrames()) {
                withFrameNanos { onFrame(it, durationScale?.scaleFactor ?: 1f) }
            }

            lastFrameNanos = null
        }
    }

    // in the coordinates of the SharedElementLayout
    fun DrawScope.drawFlights(host: Flight?) {
        // grouped once a frame, as every flight asks for its
        // own. equal items stay in the order they took off in
        val flightsByHost = flightsByHost ?: flights
            .sortedWith(DrawingOrder)
            .groupBy { it.host }
            .also { flightsByHost = it }

        flightsByHost[host]?.fastForEach { with(it.drawing) { drawInOverlay() } }
    }

    fun dispose() {
        isDisposed = true
        flights.clear()
        elements.forEachValue(SharedElement::dispose)
        elements.clear()
        moving.clear()
    }

    fun elementFor(key: Any) = elements.getOrPut(key) { SharedElement(key, this) }

    fun forget(element: SharedElement) {
        // disposing iterates over the elements
        if (!isDisposed && elements[element.key] === element) elements.remove(element.key)
    }

    fun release(participant: Participant) {
        moving.remove(participant)
        participant.release()
    }

    fun onFlightStarted(flight: Flight) {
        flights.add(flight)
        invalidateOverlay()
        requestFrames()
    }

    fun onFlightEnded(flight: Flight) {
        flights.remove(flight)
        flight.release()
        invalidateOverlay()
    }

    fun onMoved(participant: Participant) {
        if (moving.add(participant)) requestFrames()
    }

    fun requestFrames() {
        frameRequests.trySend(Unit)
    }

    fun invalidateOverlay() {
        flightsByHost = null
        overlay?.invalidateDraw()
    }

    fun warnAboutRivals(key: Any) {
        if (hasWarned) return
        hasWarned = true
        warn(
            "Two places with the shared element key '$key' are shown at once, so the element can't " +
                    "fly between them. If one of them isn't meant to be shown, tell it with " +
                    "sharedElement(key, visible = false). Within AnimatedContent and " +
                    "AnimatedVisibility, wrap the content in ProvideSharedElementPresence { }."
        )
    }

    fun windowToRoot(rect: Rect): Rect =
        rootCoordinates
            ?.takeIf { it.isAttached }
            ?.let { rect.translate(-it.positionInWindow()) }
            ?: rect

    // nothing can fly to a dialog or popup
    fun isInSameWindow(coordinates: LayoutCoordinates): Boolean {
        val root = rootCoordinates
            ?.takeIf { it.isAttached }
            ?: return true

        return root.findRootCoordinates() === coordinates.findRootCoordinates()
    }

    private fun needsFrames() = moving.isNotEmpty() || elements.any { _, it -> it.needsFrames }

    private fun onFrame(frameNanos: Long, durationScale: Float) {
        // derived state may deliver changes that redirect
        // flights, which costs a frame once they advance
        forEachActive { it.flight?.findSeekingPresence() }

        flightsByHost = null
        val frame = Frame(frameNanos, lastFrameNanos, durationScale)
        lastFrameNanos = frameNanos

        moving.removeIf {
            it.tracker.add(frameNanos, it.visibleBounds())
            !it.isAttached || it.tracker.isStill
        }

        forEachActive { it.onFrame(frame) }
    }

    // the action may add or remove elements
    private inline fun forEachActive(action: (SharedElement) -> Unit) {
        elements.forEachValue { if (it.needsFrames) active.add(it) }
        active.forEach(action)
        active.clear()
    }
}

/**
 * @property previousNanos Null if the frame before this one
 * wasn't observed.
 */
internal data class Frame(
    val nanos: Long,
    val previousNanos: Long?,
    val durationScale: Float
)

private data class OverlayElement(
    private val scope: SharedElementScopeImpl?
) : ModifierNodeElement<OverlayNode>() {
    override fun create() = OverlayNode(scope)
    override fun update(node: OverlayNode) = node.updateScope(scope)
    override fun InspectorInfo.inspectableProperties() {
        name = "sharedElementOverlay"
    }
}

internal class OverlayNode(
    private var scope: SharedElementScopeImpl?
) : Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode {
    private var coordinates: LayoutCoordinates? = null

    override fun onAttach() {
        scope?.overlay = this
    }

    override fun onDetach() {
        scope?.overlay = null
    }

    fun updateScope(new: SharedElementScopeImpl?) {
        if (scope === new) return
        scope = new
        new?.overlay = this
        // it isn't placed again only because of this
        new?.rootCoordinates = coordinates
        invalidateDraw()
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
        scope?.rootCoordinates = coordinates
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        scope?.run { drawFlights(host = null) }
    }
}

// compareBy would box every number, on every frame
private val DrawingOrder = Comparator<Flight> { a, b ->
    val byIndex = a.zIndex.compareTo(b.zIndex)
    if (byIndex != 0) byIndex else a.depth.compareTo(b.depth)
}
