package com.nxoim.caif.shared

import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntSize
import com.nxoim.caif.core.base.getValue
import com.nxoim.caif.core.base.mutableVelocityStateOf
import com.nxoim.caif.core.base.setValue
import com.nxoim.caif.utils.AnimationVector1DZero
import com.nxoim.caif.utils.AnimationVector4DZero
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One uninterrupted presence in the air, no matter how often
 * the destination changes. Drawn by [FlightDrawing].
 *
 * Motion that is meant to be followed directly, like scrolling,
 * is added while drawing instead of being animated. So a
 * moving destination takes the element along without any lag.
 */
internal class Flight(
    val element: SharedElement,
    origin: Participant,
    destination: Participant,
    originBounds: Rect
) : SharedElementFlight {
    override var bounds by mutableStateOf(originBounds)
        private set
    override var contentProgress by mutableFloatStateOf(0f)
        private set
    override var velocity by mutableVelocityStateOf(Velocity.Zero)
        private set

    var outgoing: Outgoing = Outgoing.Live(origin)
        private set
    var incoming = destination
        private set

    // where it took off, or was interrupted last
    var originBounds = originBounds
        private set

    val drawing = FlightDrawing(this)

    val zIndex get() = overlay?.zIndex ?: 0f
    val depth get() = incoming.depth

    val isLanding get() = descent.isLanding

    val opacity get() = opacityAnimation.value.coerceIn(0f, 1f)
    val overlayOpacity get() = if (isInOverlay) descent.overlayOpacity else 0f
    val placeOpacity get() = if (isInOverlay) descent.placeOpacity else 1f

    // the flight of the element this one is declared in
    val host: Flight?
        get() {
            val host = declaredHost()
            // elements may swap which one is within the other
            val isMutual = generateSequence(host) { it.declaredHost() }
                .take(MaxNesting)
                .any { it === this }

            return host.takeUnless { isMutual }
        }

    private val scope = element.scope
    private val overlay get() = incoming.config.transition.overlay
    private val isInOverlay get() = overlay != null

    private val boundsAnimation = SpecAnimation(
        Rect.VectorConverter,
        AnimationVector4DZero,
        originBounds
    )
    private val layerAnimation = FlightProgress()
    private val contentAnimation = FlightProgress()
    private val opacityAnimation = SpecAnimation(
        Float.VectorConverter,
        AnimationVector1DZero,
        1f
    )
    private var isDismissed = false

    // whether it chases the destination, or has a fixed timing
    private var isSpring = true

    // from where a timed animation ends to the destination
    private var drift = Rect.Zero

    private var isSeeking = false

    // whether the gesture drags the origin
    private var isDraggedWithOrigin = false

    // seeking may begin somewhere else than at the origin
    private var distanceToOrigin = Rect.Zero

    // whether it moved by itself towards the destination
    private var hasTakenOff = false
    private var seekFraction = 0f
    private val seekTracker = BoundsVelocityTracker()

    private val descent = Descent()

    init {
        val inherited =
            if (destination.config.transition.inheritsVelocity) origin.tracker.velocity()
            else AnimationVector4DZero
        start(originBounds, inherited, isInterruption = false)
        descent.start(incoming)
        compareSizes()
        updateMeasuring()
    }

    // returns true when there is nothing left to animate
    fun advance(frame: Frame): Boolean {
        val (frameNanos, _, durationScale) = frame
        if (durationScale <= 0f) return true

        incoming.observeFrame(frame)
        outgoing.participantOrNull()?.observeFrame(frame)
        val seek = findSeekingPresence()
        val isUndecided = incoming.isUndecided || outgoing.participantOrNull()?.isUndecided == true

        // something may still seek the flight
        val isWaiting = isUndecided &&
                !hasTakenOff &&
                !isDismissed &&
                boundsAnimation.velocity == AnimationVector4DZero

        val isOver = if (seek != null) {
            seekTo(seek, frame)
            false
        } else if (isWaiting) {
            false
        } else {
            continueAfterSeeking()
            val isFirstFrame = !hasTakenOff
            hasTakenOff = true
            val previousBounds = structuralBounds()
            boundsAnimation.advance(frameNanos, durationScale)
            opacityAnimation.advance(frameNanos, durationScale)
            followDestination(frameNanos)
            val wayLeft = wayLeftSince(previousBounds)
            layerAnimation.advance(frame, wayLeft)
            contentAnimation.advance(frame, wayLeft)

            val hasArrived = !boundsAnimation.isRunning &&
                    !layerAnimation.isRunning &&
                    !contentAnimation.isRunning
            val hasLanded = descend(frame, hasArrived)

            // nothing to be smooth about without an animation
            hasArrived && (hasLanded || isFirstFrame) ||
                    isDismissed && (!opacityAnimation.isRunning || isInOverlay && descent.isDone)
        }

        updateMeasuring()
        bounds = currentBounds()
        contentProgress = currentContentProgress()
        velocity = centerVelocity()
        drawing.invalidate()

        return isOver
    }

    fun redirect(destination: Participant) {
        val from = currentBounds()
        val velocity = boundsVelocity()
        val origin = outgoing.simplified()
        val isReversal = origin.participant === destination
        stopSeeking()

        // an interrupted look belongs to neither place
        if (isReversal && !drawing.isInterrupted) {
            originBounds = incoming.visibleBounds()
            layerAnimation.mirror()
        } else {
            drawing.interrupt(from)
            originBounds = from
            layerAnimation.snapTo(0f)
        }

        if (isReversal) {
            outgoing = Outgoing.Live(incoming)
            contentAnimation.mirror()
        } else {
            outgoing = Outgoing.Interrupted(
                outgoing = origin,
                incoming = incoming,
                progress = contentAnimation.value.coerceIn(0f, 1f),
                effect = incoming.config.transition.effect
            )
            contentAnimation.snapTo(0f)
        }

        incoming = destination
        isDismissed = false
        distanceToOrigin = from - outgoing.place.visibleBounds()
        opacityAnimation.snapTo(1f)
        start(from, velocity, isInterruption = true)
        descent.start(incoming)
        compareSizes()
        updateMeasuring()

        // a different place may draw it from now on
        scope.invalidateOverlay()
        incoming.invalidate()
    }

    // the destination is gone for good
    fun dismiss() {
        if (isDismissed) return
        isDismissed = true
        opacityAnimation.animate(to = 0f, spec = incoming.config.transition.content)
    }

    fun release() {
        drawing.release()
        descent.stop()
    }

    fun involves(participant: Participant) =
        incoming === participant || participant in outgoing.participants()

    fun isVisibleIn(participant: Participant) = incoming === participant && placeOpacity > 0f

    // only gestures that head to the same place count
    fun findSeekingPresence(): SharedElementPresence? =
        if (!incoming.isDestination || isDismissed) null
        else incoming.seekingPresence ?: outgoing.participantOrNull()?.seekingPresence

    // in the coordinates of the SharedElementLayout
    fun currentBounds(): Rect {
        val bounds = structuralBounds().translate(incoming.frameOfReference())
        // springs may overshoot to less than nothing
        return Rect(
            bounds.left,
            bounds.top,
            maxOf(bounds.left, bounds.right),
            maxOf(bounds.top, bounds.bottom)
        )
    }

    fun currentContentProgress() =
        if (isContentKept) contentAnimation.value.coerceIn(0f, 1f) else progressOf(contentAnimation)

    fun currentLayerProgress() = progressOf(layerAnimation)

    fun centerVelocity(): Velocity {
        val edges = boundsVelocity()
        return Velocity((edges.v1 + edges.v3) / 2f, (edges.v2 + edges.v4) / 2f)
    }

    private fun start(
        from: Rect,
        velocity: AnimationVector4D,
        isInterruption: Boolean
    ) {
        val transition = incoming.config.transition
        val origin = from.translate(-incoming.frameOfReference())
        val target = structuralDestination()
        val spec = transition.bounds.create(origin, target)

        val startNanos = if (velocity == AnimationVector4DZero) null else scope.lastFrameNanos

        drift = Rect.Zero
        hasTakenOff = false
        isSpring = spec is SpringSpec || isInterruption
        boundsAnimation.animate(
            from = origin,
            to = target,
            spec = if (isInterruption) spec.continuing() else spec.precise(),
            velocity = velocity,
            startNanos = startNanos
        )

        val leastDistance = with(incoming.density) { LeastDistanceToFollow.toPx() }
        val canFollow = origin.distanceTo(target) >= leastDistance
        layerAnimation.start(transition.layer, canFollow, startNanos)
        contentAnimation.start(transition.content, canFollow, startNanos)
    }

    private fun seekTo(seeking: SharedElementPresence, frame: Frame) {
        if (!isSeeking) {
            if (hasTakenOff) distanceToOrigin = currentBounds() - outgoing.place.visibleBounds()
            isSeeking = true
            seekTracker.reset()
            layerAnimation.hold()
            contentAnimation.hold()
        }

        seekFraction = seeking.seekFraction ?: seekFraction
        isDraggedWithOrigin = seeking.isOriginDragged
        seekTracker.add(frame.nanos, structuralBounds())

        // it would stay halfway to somewhere else until let go
        if (isContentKept && contentAnimation.value > 0f) {
            if (!contentAnimation.isWithdrawing)
                contentAnimation.withdraw(incoming.config.transition.content)

            contentAnimation.advance(frame, wayLeft = 1f)
        }
    }

    private fun continueAfterSeeking() {
        if (!isSeeking) return
        val from = currentBounds()
        val velocity = seekTracker.velocity()
        stopSeeking()
        start(from, velocity, isInterruption = true)
    }

    private fun stopSeeking() {
        if (!isSeeking) return
        layerAnimation.hold(seekFraction)
        contentAnimation.hold(if (isContentKept) 0f else seekFraction)
        isSeeking = false
    }

    private fun followDestination(frameNanos: Long) {
        if (!incoming.isAttached) return
        val target = structuralDestination()

        if (!isSpring) {
            drift = target - boundsAnimation.target
        } else if (!target.isCloseTo(boundsAnimation.target)) {
            val spec = incoming.config.transition.bounds.create(boundsAnimation.value, target)
            boundsAnimation.animate(to = target, spec = spec.continuing(), startNanos = frameNanos)
        }
    }

    /**
     * Ignores how the destination moves, so that nothing
     * jumps along with it. Moving away doesn't count, so that
     * nothing turns back.
     */
    private fun wayLeftSince(previousBounds: Rect): Float {
        if (!boundsAnimation.isRunning) return 0f
        val destination = structuralDestination()
        val before = previousBounds.distanceTo(destination)
        val now = structuralBounds().distanceTo(destination)
        return if (before <= 0f) 0f else (now / before).coerceAtMost(1f)
    }

    // returns true once it has landed, or can't
    private fun descend(frame: Frame, hasArrived: Boolean): Boolean {
        // nested elements move with the one around them
        val isOnItsOwn = host == null && !incoming.isWithinFlight
        val isFadeWanted = overlay?.fadesWhenLanding == true

        return when {
            !isInOverlay -> true
            // stays below if it was, or it would show up again
            isDismissed || !incoming.isAttached -> true
            element.isLeftBehind ->
                descent.leave(frame, isMovedAlong = incoming.isWithinFlight)

            incoming.isPlaced && isOnItsOwn && isFadeWanted -> descent.advance(
                frame = frame,
                isArriving = isWithinReach(DescentDistance) && remainingNanos() <= DescentNanos,
                hasArrived = hasArrived,
                isOriginLeaving = outgoing.participantOrNull()?.isAttached == true
            )

            else -> {
                descent.stayAbove()
                true
            }
        }
    }

    private fun remainingNanos() = maxOf(
        boundsAnimation.remainingNanos,
        layerAnimation.remainingNanos,
        contentAnimation.remainingNanos
    )

    private fun isWithinReach(distance: Dp): Boolean {
        val reach = with(incoming.density) { distance.toPx() }
        return currentBounds().isCloseTo(incoming.visibleBounds(), tolerance = reach)
    }

    private fun updateMeasuring() {
        val size = currentBounds().size.roundToIntSize()
        outgoing.participantOrNull()?.remeasure(size)
        incoming.remeasure(size)
    }

    private fun Participant.remeasure(size: IntSize) {
        remeasureTo = size.takeIf {
            scale == null || config.slot.followsFlightSize
        }
    }

    // for Auto sizing. equal places cover each other
    private fun compareSizes() {
        fun Participant.area() = naturalSize.width.toLong() * naturalSize.height
        val origin = outgoing.place
        origin.isLarger = origin.area() >= incoming.area()
        incoming.isLarger = incoming.area() >= origin.area()
    }

    private fun structuralBounds(): Rect = when {
        isSeeking -> seekedBounds().translate(-incoming.frameOfReference())
        isSpring -> boundsAnimation.value
        else -> boundsAnimation.value + drift * boundsAnimation.playedFraction
    }

    private fun structuralDestination() =
        incoming.visibleBounds().translate(-incoming.frameOfReference())

    private fun seekedBounds(): Rect {
        val origin = outgoing.place.visibleBounds() + distanceToOrigin
        return if (doBoundsFollowGesture) lerp(origin, incoming.visibleBounds(), seekFraction)
        else origin
    }

    private val doBoundsFollowGesture
        get() = incoming.config.transition.boundsFollowGestures ?: !isDraggedWithOrigin

    // whether the content waits until the gesture is over
    private val isContentKept: Boolean
        get() {
            val doesFollow =
                incoming.config.transition.contentFollowsGestures ?: doBoundsFollowGesture

            return isSeeking && !doesFollow
        }

    private fun progressOf(animation: FlightProgress) =
        animation.valueAfter(if (isSeeking) seekFraction else 0f).coerceIn(0f, 1f)

    private fun boundsVelocity() =
        if (isSeeking) seekTracker.velocity() else boundsAnimation.velocity

    private fun declaredHost(): Flight? {
        if (overlay?.isClippedToParent != true) return null
        return incoming.parent?.element?.flight
            ?: outgoing.participantOrNull()?.parent?.element?.flight
    }
}

// springs would spend a long time on invisible distances
private fun FiniteAnimationSpec<Rect>.precise(): FiniteAnimationSpec<Rect> =
    if (this is SpringSpec && visibilityThreshold == null)
        SpringSpec(dampingRatio, stiffness, RectOnePixel)
    else
        this

// only springs can continue another animation
private fun FiniteAnimationSpec<Rect>.continuing() =
    if (this is SpringSpec) precise() else DefaultBoundsSpring

private fun Rect.isCloseTo(other: Rect, tolerance: Float = 0.5f) =
    abs(left - other.left) < tolerance &&
            abs(top - other.top) < tolerance &&
            abs(right - other.right) < tolerance &&
            abs(bottom - other.bottom) < tolerance

// by all edges, so that resizing counts as well. without the
// last bit, which springs skip
private fun Rect.distanceTo(other: Rect): Float {
    val way = other - this
    val length = sqrt(
        way.left * way.left + way.top * way.top + way.right * way.right + way.bottom * way.bottom
    )

    return (length - 1f).coerceAtLeast(0f)
}

private operator fun Rect.minus(other: Rect) =
    Rect(left - other.left, top - other.top, right - other.right, bottom - other.bottom)

private operator fun Rect.plus(other: Rect) =
    Rect(left + other.left, top + other.top, right + other.right, bottom + other.bottom)

private operator fun Rect.times(factor: Float) =
    Rect(left * factor, top * factor, right * factor, bottom * factor)

// below this, progress would depend on just a few pixels
private val LeastDistanceToFollow = 8.dp

// close enough to only affect what covers the place
private val DescentDistance = 24.dp

// early enough to be over by the time springs have settled
private const val DescentNanos = 280000000L

// ends the search if elements are declared in each other
private const val MaxNesting = 32
