package com.nxoim.caif.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.util.fastLastOrNull

/**
 * Everything with the same key. Exists in one place at a
 * time, the [holder], and flies whenever that changes.
 */
internal class SharedElement(
    val key: Any,
    val scope: SharedElementScopeImpl
) {
    var flight: Flight? by mutableStateOf(null)
        private set

    private val participants = mutableListOf<Participant>()
    private var holder: Participant? = null

    /**
     * The holder isn't a destination anymore, but nothing took
     * its place yet. Lazy layouts and loading screens may
     * take a few frames for that.
     */
    private var vacancy: Vacancy? = null

    /**
     * Where a container that moves as one took the element
     * in flight. The next [holder], once the flight has left.
     */
    private var successor: Participant? = null
    private var isMatchPending by mutableStateOf(false)

    // several places are shown, which is fine for a moment
    private var contest: Wait? = null

    val needsContent
        get() = isMatchPending || !isLeftBehind && flight?.isLanding == false

    val needsFrames get() = flight != null || vacancy?.isExpired == false || contest != null

    /**
     * Whether the element was heading to content that isn't
     * shared anymore. That shows itself, so the flight has to hide.
     */
    val isWithdrawn: Boolean
        get() {
            val holder = holder ?: return false
            return vacancy != null && !holder.isAttached && !holder.isContentGone
        }

    /**
     * Whether the element's place is leaving and nothing took
     * over in time, so it leaves with its surroundings.
     */
    val isLeftBehind get() = vacancy != null && !isMatchPending

    fun add(participant: Participant) {
        participants.add(participant)
    }

    fun remove(participant: Participant, isContentGone: Boolean) {
        // its look may still be needed as the origin
        participant.isAttached = false
        participant.isContentGone = isContentGone

        val isNeeded = participant === holder ||
                participant === successor ||
                flight?.involves(participant) == true

        if (isNeeded && !scope.isDisposed) evaluate() else forget(participant)
        if (flight != null) scope.invalidateOverlay()
    }

    // the latest destination wins
    fun onBecameDestination(participant: Participant) {
        if (participants.remove(participant)) participants.add(participant)
    }

    fun evaluate() {
        val next = holder?.takeIf { it.canHoldElement }
            ?: participants.fastLastOrNull { it !== holder && it.canHoldElement }

        val successor = successor
        val isSucceeded = successor != null &&
                next != null &&
                next !== holder &&
                next !== successor &&
                !next.isCarriedFrom(successor)

        // it can only fly once, so the leaving flight gives up
        if (isSucceeded) moveTo(successor)

        val holder = holder

        when {
            next == null -> if (holder != null) vacate(holder)

            next === holder -> {
                closeVacancy()
                this.successor = null
            }

            holder != null && next.isCarriedFrom(holder) ->
                if (flight == null) {
                    moveTo(next)
                } else {
                    this.successor = next
                    vacate(holder)
                }

            else -> {
                val vacancy = vacancy
                val origin = (vacancy?.originInWindow ?: holder?.visibleBoundsInWindow())
                    ?.let(scope::windowToRoot)
                val isTooLate = vacancy?.isExpired == true
                val flight = flight
                closeVacancy()
                this.holder = next
                this.successor = null

                if (flight != null) {
                    flight.redirect(next)
                } else if (holder != null && origin != null && !origin.isEmpty && !isTooLate) {
                    val takeoff = Flight(
                        element = this,
                        origin = holder,
                        destination = next,
                        originBounds = origin
                    )
                    this.flight = takeoff
                    scope.onFlightStarted(takeoff)
                } else if (holder?.isAttached == false) {
                    forget(holder)
                }
            }
        }

        assignRoles()
        findRivals()
    }

    fun onFrame(frame: Frame) {
        vacancy?.let { advanceVacancy(it, frame.nanos) }
        contest?.let {
            it.advance(frame.nanos)
            if (it.frames > MatchFrames && it.nanos > ContestNanos) {
                contest = null
                scope.warnAboutRivals(key)
            }
        }

        val flight = flight ?: return
        if (flight.advance(frame)) land()
    }

    fun dispose() {
        flight?.release()
        flight = null
        holder = null
        successor = null
        closeVacancy()
        participants.toList().fastForEach(::forget)
    }

    // without flying there
    private fun moveTo(place: Participant) {
        val flight = flight
        this.flight = null
        holder = place
        successor = null
        closeVacancy()
        participants.toList().fastForEach { if (!it.isAttached && it !== place) forget(it) }
        flight?.let(scope::onFlightEnded)
    }

    private fun vacate(holder: Participant) {
        if (vacancy == null) {
            vacancy = Vacancy(holder.visibleBoundsInWindow())
            isMatchPending = true
            scope.requestFrames()
        } else if (vacancy?.isExpired == true) {
            giveUpIfGone(holder)
        }
    }

    // too late to be replaced, but content may stay
    private fun giveUpIfGone(holder: Participant) {
        if (holder.isAttached) return
        val flight = flight
        if (flight != null) {
            if (holder.isContentGone) flight.dismiss() else land()
        } else {
            closeVacancy()
            this.holder = null
            forget(holder)
        }
    }

    private fun closeVacancy() {
        vacancy = null
        isMatchPending = false
    }

    private fun assignRoles() {
        val holder = holder
        val flight = flight
        // it can be seen there for as long as that place exists,
        // and must not show up in others that are leaving
        val isStillThere = holder != null && holder.isAttached && holder.isPlaced
        val isHeld = holder != null &&
                (isStillThere || flight != null || vacancy?.isExpired == false)

        participants.fastForEach {
            it.role = when {
                flight?.involves(it) == true -> Role.InFlight
                it === holder -> Role.InPlace
                !it.isAttached -> Role.Away
                isHeld &&
                        it.isPlaced &&
                        !it.isDestination &&
                        !it.config.slot.isVisibleWhileAway &&
                        // containers have a picture of it
                        !holder.isCarriedFrom(it) -> Role.Away

                else -> Role.InPlace
            }
        }
    }

    private fun findRivals() {
        val hasRivals = participants.count { it.canHoldElement } > 1
        if (!hasRivals || scope.hasWarned || scope.isDisposed) {
            contest = null
        } else if (contest == null) {
            contest = Wait()
            scope.requestFrames()
        }
    }

    private fun advanceVacancy(vacancy: Vacancy, frameNanos: Long) {
        val holder = holder ?: return closeVacancy()

        vacancy.advance(frameNanos)
        if (vacancy.frames > 1) vacancy.originInWindow = null
        if (vacancy.frames > MatchFrames) isMatchPending = false

        val isOver = when {
            // a single slow frame may use up all the time
            holder.isAttached -> vacancy.frames > MatchFrames && vacancy.nanos > LateMatchNanos
            // there is something to look at already
            isWithdrawn && flight != null -> true
            else -> vacancy.frames > MatchFrames
        }

        if (isOver && !vacancy.isExpired) {
            vacancy.isExpired = true
            evaluate()
        }
    }

    private fun land() {
        val flight = flight ?: return
        successor?.let {
            moveTo(it)
            return evaluate()
        }

        this.flight = null
        if (holder?.isAttached == false) {
            holder = null
            closeVacancy()
        }

        assignRoles()
        participants.toList().fastForEach { if (!it.isAttached && it !== holder) forget(it) }
        scope.onFlightEnded(flight)
    }

    private fun forget(participant: Participant) {
        if (participants.remove(participant)) scope.release(participant)
        if (holder === participant) holder = null
        findRivals()
        if (participants.isEmpty() && flight == null) scope.forget(this)
    }

    /**
     * @property originInWindow Bounds before the layout
     * reacted, null once it did.
     */
    private class Vacancy(var originInWindow: Rect?) : Wait() {
        var isExpired = false
    }

    private open class Wait {
        private var startNanos = 0L
        var frames = 0
            private set
        var nanos = 0L
            private set

        fun advance(frameNanos: Long) {
            if (frames == 0) startNanos = frameNanos
            frames++
            nanos = frameNanos - startNanos
        }
    }
}

// how long content that left may still be replaced
internal const val MatchFrames = 3
private const val LateMatchNanos = 300000000L

// composing a replacement is faster, transitions slower
private const val ContestNanos = 50000000L
