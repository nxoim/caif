package com.nxoim.caif.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.registerOnLayoutRectChanged
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.UnplacedAwareModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.findNearestAncestor
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.updateLayerBlock
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize

/**
 * A [graphicsLayer] that all places with the same [key] share.
 * When the element's place changes, it flies there within
 * the closest [SharedElementLayout], and its look turns into
 * the one it has there.
 *
 * ```kotlin
 * Card(
 *     Modifier.sharedElement(task.id) {
 *         shape = cardShape
 *         clip = true
 *     },
 *     shape = RectangleShape
 * )
 *
 * Screen(Modifier.sharedElement(task.id))
 * ```
 *
 * Needs no setup in caif stacks, or when places
 * replace each other in composition. See [visible] and
 * [ProvideSharedElementPresence] for everything else.
 *
 * @param key Null for content that isn't shared, which keeps
 * its look.
 * @param visible Whether this place is shown, for content
 * that stays composed while it is not.
 * @param sizing How the content fills the container.
 * @param slot What stays behind while the element is
 * somewhere else.
 * @param transition How the element gets here.
 * @param layer What the element looks like, in its place and
 * in flight. Leave shapes and shadows to it, as those of the
 * content stay within the container.
 */
@Composable
fun Modifier.sharedElement(
    key: Any?,
    visible: Boolean = true,
    sizing: SharedContentSizing = SharedContentSizing.Auto,
    slot: SharedElementSlot = SharedElementSlot.Default,
    transition: SharedElementTransition = SharedElementTransition.Inherited,
    layer: (SharedElementLayerScope.() -> Unit)? = null,
): Modifier =
    if (LocalSharedElementScope.current == null)
        if (layer == null) this else graphicsLayer { RestingLayerScope(this).layer() }
    else {
        // if the node was removed for null keys, the element
        // would fade out on top of content that is still there
        this then SharedElementElement(
            SharedElementConfig(
                key = key,
                isVisible = visible,
                sizing = sizing,
                slot = slot,
                transition = LocalSharedElementTransition.current.merge(transition).resolve(),
                layer = layer
            )
        ) then SharedContentElement
    }

internal data class SharedElementConfig(
    val key: Any?,
    val isVisible: Boolean,
    val sizing: SharedContentSizing,
    val slot: SharedElementSlot,
    val transition: ResolvedTransition,
    val layer: (SharedElementLayerScope.() -> Unit)?,
)

private data class SharedElementElement(
    private val config: SharedElementConfig
) : ModifierNodeElement<SharedElementNode>() {
    override fun create() = SharedElementNode(config)
    override fun update(node: SharedElementNode) = node.update(config)
    override fun InspectorInfo.inspectableProperties() {
        name = "sharedElement"
        value = config.key
    }
}

internal class SharedElementNode(
    private var config: SharedElementConfig
) : Modifier.Node(),
    LayoutModifierNode,
    DrawModifierNode,
    GlobalPositionAwareModifierNode,
    UnplacedAwareModifierNode,
    CompositionLocalConsumerModifierNode,
    ObserverModifierNode,
    TraversableNode {
    override val traverseKey get() = TraverseKey

    // layers change often, which doesn't concern the layout
    override val shouldAutoInvalidate get() = false

    var participant: Participant? = null
        private set
    var content: SharedContentNode? = null

    // how many children have keepNaturalSize
    var naturalChildren = 0
        set(value) {
            field = value
            participant?.hasNaturalChildren = value > 0
        }

    // whether children get temporary constraints
    val isRemeasuring
        get() = !isMeasuringNaturally &&
                participant?.remeasureTo != null &&
                participant?.scale == null

    private var presence: SharedElementPresence? = null
    private var retention: AutoCloseable? = null

    private var isPlaced = false
    private var naturalConstraints: Constraints? = null
    private var naturalSize = IntSize.Zero
    private var isMeasuringNaturally = false
    private val rootToLocal = Matrix()

    private val restingLook: GraphicsLayerScope.() -> Unit = {
        val participant = participant
        if (participant == null || participant.role == Role.InPlace) {
            config.layer?.invoke(RestingLayerScope(this))
            participant?.onStyled(shape, clip)
        }
    }

    override fun onAttach() = join()

    override fun onDetach() = leave(isContentGone = true)

    fun update(new: SharedElementConfig) {
        val old = config
        config = new

        if ((old.layer == null) != (new.layer == null))
            invalidatePlacement()
        else if (old.layer !== new.layer)
            updateLook()

        if (old.key != new.key) {
            leave(isContentGone = false)
            join()
            return
        }

        participant?.config = new
        if (old.isVisible != new.isVisible) observePresence()
        if (old.sizing != new.sizing || old.slot != new.slot) invalidateMeasurement()
        if (old.transition.overlay != new.transition.overlay) {
            invalidateDraw()
            participant?.element?.scope?.invalidateOverlay()
        }
    }

    override fun onObservedReadsChanged() = observePresence()

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val participant = participant
        val containerSize = participant?.remeasureTo

        // the container flies to the natural size, which only
        // changes with the constraints
        if (containerSize == null || naturalConstraints != constraints) {
            isMeasuringNaturally = true
            val placeable = measurable.measure(constraints)
            isMeasuringNaturally = false

            naturalConstraints = constraints
            naturalSize = IntSize(placeable.width, placeable.height)
            participant?.let {
                it.naturalSize = naturalSize
                it.capturedSize = naturalSize
                it.density = this
                it.layoutDirection = layoutDirection
            }

            if (containerSize == null) return layout(naturalSize.width, naturalSize.height) {
                placeContent(placeable)
            }
        }

        val contentConstraints = if (participant.scale == null)
            Constraints.fixed(containerSize.width, containerSize.height)
        else
            constraints

        val placeable = measurable.measure(contentConstraints)
        participant.capturedSize = IntSize(placeable.width, placeable.height)

        val reportedSize = if (config.slot.followsFlightSize) containerSize else naturalSize
        return layout(reportedSize.width, reportedSize.height) { placeContent(placeable) }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!isPlaced) {
            isPlaced = true
            updateLook()
        }

        val participant = participant ?: return
        val isNew = !participant.isPlaced
        // it is drawn like any other content then
        if (isNew && !participant.element.scope.isInSameWindow(coordinates)) return
        // children are attached before their parents
        if (isNew) participant.parent =
            (findNearestAncestor(TraverseKey) as? SharedElementNode)?.participant

        participant.onPositioned(requireLayoutCoordinates())
        participant.element.scope.onMoved(participant)
        if (isNew) participant.element.evaluate()
    }

    override fun onUnplaced() {
        isPlaced = false
        val participant = participant ?: return
        participant.isPlaced = false
        participant.element.evaluate()
    }

    override fun ContentDrawScope.draw() {
        val participant = participant ?: return drawContent()

        val trace = participant.traceInParent
        if (trace == null) {
            drawContent()
        } else {
            trace.record(participant.naturalSize) { this@draw.drawContent() }
            drawLayer(trace)
        }

        if (participant.role == Role.InFlight) drawFlightInPlace(participant)
    }

    private fun join() {
        val key = config.key ?: return
        val scope = currentValueOf(LocalSharedElementScope) as SharedElementScopeImpl? ?: return
        if (scope.isDisposed) return

        val element = scope.elementFor(key)
        val participant = Participant(
            element = element,
            layer = scope.graphicsContext.createGraphicsLayer(),
            config = config,
            invalidate = { if (this.participant === it) redraw() },
            observeBounds = { registerOnLayoutRectChanged(0L, 0L, it) }
        )

        participant.naturalSize = naturalSize
        participant.capturedSize = naturalSize
        participant.hasNaturalChildren = naturalChildren > 0
        this.participant = participant

        element.add(participant)
        observePresence()
        invalidateMeasurement()
        redraw()
    }

    private fun leave(isContentGone: Boolean) {
        val participant = participant ?: return
        this.participant = null
        retention?.close()
        retention = null
        presence = null
        participant.element.remove(participant, isContentGone)
        if (!isContentGone) redraw()
    }

    private fun observePresence() {
        val participant = participant ?: return
        var newPresence = presence
        var isDestination = false

        observeReads {
            newPresence = currentValueOf(LocalSharedElementPresence)
            isDestination = config.isVisible && newPresence?.isDestination != false
        }

        if (newPresence != presence) {
            retention?.close()
            retention = newPresence?.retainWhile { participant.element.needsContent }
            presence = newPresence
            participant.presence = newPresence
        }

        if (isDestination && !participant.isDestination) {
            participant.element.onBecameDestination(participant)
        }

        participant.isDestination = isDestination
        participant.element.evaluate()
    }

    private fun redraw() {
        if (!isAttached) return
        updateLook()
        invalidateDraw()
        content?.takeIf { it.isAttached }?.invalidateDraw()
    }

    /**
     * Happens at once, as an outdated layer would cast its
     * shadow for another frame. Content that isn't placed
     * would only get a layer because of this.
     */
    private fun updateLook() {
        if (isPlaced && isAttached && config.layer != null) updateLayerBlock(restingLook)
    }

    private fun Placeable.PlacementScope.placeContent(placeable: Placeable) =
        if (config.layer == null) placeable.place(0, 0)
        else placeable.placeWithLayer(0, 0, layerBlock = restingLook)

    // for flights that land here, or opted out of the overlay
    private fun DrawScope.drawFlightInPlace(participant: Participant) {
        val flight = participant.element.flight
            ?.takeIf { it.isVisibleIn(participant) }
            ?: return
        val root = participant.element.scope.rootCoordinates
            ?.takeIf { it.isAttached }
            ?: return

        requireLayoutCoordinates().transformFrom(root, rootToLocal)
        drawContext.canvas.save()
        drawContext.canvas.concat(rootToLocal)
        with(flight.drawing) { drawInPlace() }
        drawContext.canvas.restore()
    }

    companion object TraverseKey
}

/**
 * Has to be directly within a [SharedElementElement].
 */
private data object SharedContentElement : ModifierNodeElement<SharedContentNode>() {
    override fun create() = SharedContentNode()
    override fun update(node: SharedContentNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "sharedElementContent"
    }
}

/**
 * Captures the content without its look, which belongs to
 * the container in flight. The layer with the look is between
 * this and [SharedElementNode].
 */
internal class SharedContentNode : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() {
        val element = findNearestAncestor(SharedElementNode.TraverseKey) as? SharedElementNode
        element?.content = this@SharedContentNode
        val participant = element?.participant ?: return drawContent()

        participant.layer.record(participant.capturedSize) { this@draw.drawContent() }
        if (participant.role == Role.InPlace) drawLayer(participant.layer)
    }
}
