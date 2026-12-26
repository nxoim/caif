package com.nxoim.caif.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil

/**
 * What a [flight] looks like: both contents, in a container
 * with a look in between.
 *
 * Nothing is prepared ahead of time, as the layout may still
 * move after the flight has advanced.
 */
internal class FlightDrawing(private val flight: Flight) {
    private val scope get() = flight.element.scope
    private val outgoing get() = flight.outgoing
    private val incoming get() = flight.incoming

    private var drawnFrame by mutableIntStateOf(0)
    private var overlayLayer: GraphicsLayer? = null
    private var placeLayer: GraphicsLayer? = null

    // paths are native, and needed on every frame
    private var clip: Path? = null
    private var lastLook: FlightLayerScope? = null

    // the look when interrupted, instead of the origin's
    private var interruptedLook: FlightLayerScope? = null
    val isInterrupted get() = interruptedLook != null

    fun DrawScope.drawInOverlay() {
        val opacity = flight.overlayOpacity
        if (opacity <= 0f) return

        val layer = overlayLayer
            ?: scope.graphicsContext.createGraphicsLayer().also { overlayLayer = it }

        draw(layer, opacity)
    }

    // expects the coordinates of the SharedElementLayout
    fun DrawScope.drawInPlace() {
        val layer = placeLayer
            ?: scope.graphicsContext.createGraphicsLayer().also { placeLayer = it }

        draw(layer, flight.placeOpacity)
    }

    // has to be called before the destination changes
    fun interrupt(bounds: Rect) {
        interruptedLook = lastLook ?: lookAt(bounds)
    }

    fun invalidate() {
        drawnFrame++
    }

    fun release() {
        overlayLayer?.let(scope.graphicsContext::releaseGraphicsLayer)
        placeLayer?.let(scope.graphicsContext::releaseGraphicsLayer)
        overlayLayer = null
        placeLayer = null
    }

    private fun DrawScope.draw(layer: GraphicsLayer, opacity: Float) {
        drawnFrame // redraws every frame
        if (flight.element.isWithdrawn) return

        val bounds = flight.currentBounds()
        if (bounds.width <= 0f || bounds.height <= 0f) return
        val look = lookAt(bounds).also { lastLook = it }
        val outline =
            look.shape.createOutline(bounds.size, incoming.layoutDirection, incoming.density)

        // layers clip at whole pixels on Android, so edges
        // tremble. only done if an effect reaches past them
        val isClippedByLayer = look.clip && look.renderEffect != null
        val isClippedByContent = look.clip && !isClippedByLayer

        layer.record(IntSize(ceil(bounds.width).toInt(), ceil(bounds.height).toInt())) {
            // layers have whole sizes, containers rarely do
            inset(
                left = 0f,
                top = 0f,
                right = size.width - bounds.width,
                bottom = size.height - bounds.height
            ) {
                clipTo(outline.takeIf { isClippedByContent }, reusedPath = ::reusedClip) {
                    drawEffect(
                        effect = incoming.config.transition.effect,
                        contents = contentsIn(bounds.size, outline)
                    )

                    translate(-bounds.left, -bounds.top) {
                        with(scope) { drawFlights(host = flight) }
                    }
                }
            }
        }

        look.applyTo(layer, outline)
        layer.alpha *= flight.opacity * opacity
        layer.clip = isClippedByLayer
        translate(bounds.left, bounds.top) { drawLayer(layer) }
    }

    private fun lookAt(bounds: Rect): FlightLayerScope {
        val progress = flight.currentLayerProgress()
        val velocity = flight.centerVelocity()
        val destination = incoming.visibleBounds()
        fun Participant.look() = lookAt(
            size = bounds.size,
            progress = progress,
            velocity = velocity,
            origin = flight.originBounds,
            destination = destination
        )

        return blend(from = interruptedLook ?: outgoing.place.look(), to = incoming.look())
    }

    private fun reusedClip() = clip
        ?.apply { rewind() }
        ?: Path().also { clip = it }

    private fun contentsIn(container: Size, outline: Outline): SharedElementContents {
        val zoom = zoomToCover(outgoing.participants() + incoming, container)
        fun Participant.fitted() = ParticipantContent(
            participant = this,
            container = container,
            containerOutline = outline,
            zoom = zoom
        )
        fun Participant.fittedOrNull() = if (capturedSize == IntSize.Zero) null else fitted()

        return FlightContents(
            progress = flight.currentContentProgress(),
            origin = when (val outgoing = outgoing) {
                is Outgoing.Live -> outgoing.participant.fittedOrNull()
                is Outgoing.Interrupted -> BlendedContent(
                    outgoing = outgoing.outgoing.participant.fittedOrNull(),
                    incoming = outgoing.incoming.fitted(),
                    progress = outgoing.progress,
                    effect = outgoing.effect
                )
            },
            destination = incoming.fitted(),
            velocity = flight.centerVelocity()
        )
    }
}

private inline fun DrawScope.clipTo(
    outline: Outline?,
    reusedPath: () -> Path,
    block: DrawScope.() -> Unit
) = when (outline) {
    null -> block()
    is Outline.Rectangle -> clipRect { block() }
    is Outline.Rounded ->
        clipPath(reusedPath().also { it.addRoundRect(outline.roundRect) }) { block() }

    is Outline.Generic -> clipPath(outline.path) { block() }
}
