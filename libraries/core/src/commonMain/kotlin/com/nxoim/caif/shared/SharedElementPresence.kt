package com.nxoim.caif.shared

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import kotlin.math.abs

/**
 * Tells shared elements whether the content around them is
 * where the UI is heading.
 *
 * Not needed in caif stacks, or for content that simply enters and
 * leaves composition. Use [ProvideSharedElementPresence] for
 * [AnimatedVisibilityScope]s. Anything else can implement this.
 *
 * Content is only a destination within other destinations.
 */
@Stable
interface SharedElementPresence {
    /**
     * Must be backed by snapshot state.
     */
    val isDestination: Boolean

    /**
     * Not null while a gesture, like predictive back, scrubs
     * between the previous and the current destination, which
     * shared elements follow.
     */
    val seekFraction: Float? get() = null

    /**
     * Whether the gesture drags the place the element comes
     * from, like a screen that is swiped away. The element
     * stays there until let go, and only its layer follows, see
     * [SharedElementTransition.boundsFollowGestures].
     */
    val isOriginDragged: Boolean get() = false

    /**
     * Asks to keep the content composed while [isRunning],
     * until the result is closed. If it disappears anyway, it
     * is drawn as it looked last.
     */
    fun retainWhile(isRunning: () -> Boolean): AutoCloseable = AutoCloseable { }
}

/**
 * The closest one. Null where nothing swaps the content.
 */
val LocalSharedElementPresence = staticCompositionLocalOf<SharedElementPresence?> { null }

/**
 * For content that stays composed while it is not shown.
 */
@Composable
fun rememberSharedElementPresence(isDestination: Boolean): SharedElementPresence {
    val presence = remember { MutablePresence(isDestination) }
    presence.state.value = isDestination
    return presence
}

/**
 * Follows the [scope]'s transition, also while it is seeked,
 * and gives shared elements time to arrive before exiting
 * content is disposed.
 */
@Composable
fun rememberSharedElementPresence(scope: AnimatedVisibilityScope): SharedElementPresence {
    val presence = remember(scope.transition) { AnimatedVisibilityPresence(scope.transition) }
    presence.ProlongWhileRunning()
    return presence
}

/**
 * Makes shared elements in [content] follow [presence],
 * within the enclosing one.
 */
@Composable
fun ProvideSharedElementPresence(
    presence: SharedElementPresence,
    content: @Composable () -> Unit
) {
    val parent = LocalSharedElementPresence.current
    val nested = remember(parent, presence) { presence.within(parent) }
    CompositionLocalProvider(LocalSharedElementPresence provides nested, content)
}

/**
 * Makes shared elements in [content] follow this
 * [AnimatedVisibilityScope].
 */
@Composable
fun AnimatedVisibilityScope.ProvideSharedElementPresence(content: @Composable () -> Unit) =
    ProvideSharedElementPresence(rememberSharedElementPresence(this), content)

private class MutablePresence(isDestination: Boolean) : SharedElementPresence {
    val state = mutableStateOf(isDestination)
    override val isDestination get() = state.value
}

internal fun SharedElementPresence.within(parent: SharedElementPresence?) =
    if (parent == null) this else NestedPresence(parent, own = this)

private class NestedPresence(
    private val parent: SharedElementPresence,
    private val own: SharedElementPresence,
) : SharedElementPresence, FrameObserver {
    override val isDestination get() = parent.isDestination && own.isDestination
    override val seekFraction get() = own.seekFraction ?: parent.seekFraction
    override val isOriginDragged
        get() = if (own.seekFraction != null) own.isOriginDragged else parent.isOriginDragged

    override val isUndecided get() = own.isUndecided || parent.isUndecided

    override fun onFrame(frame: Frame) {
        parent.observeFrame(frame)
        own.observeFrame(frame)
    }

    override fun retainWhile(isRunning: () -> Boolean): AutoCloseable {
        val parentRetention = parent.retainWhile(isRunning)
        val ownRetention = own.retainWhile(isRunning)
        return AutoCloseable {
            ownRetention.close()
            parentRetention.close()
        }
    }
}

/**
 * Learns about seeking from how time passes in flight.
 */
private interface FrameObserver {
    // whether it is unknown if the element moves on its own
    val isUndecided: Boolean
    fun onFrame(frame: Frame)
}

internal val SharedElementPresence.isUndecided get() = (this as? FrameObserver)?.isUndecided == true

internal fun SharedElementPresence.observeFrame(frame: Frame) {
    (this as? FrameObserver)?.onFrame(frame)
}

private class AnimatedVisibilityPresence(
    private val transition: Transition<EnterExitState>
) : SharedElementPresence, FrameObserver {
    private val animations = mutableStateListOf<() -> Boolean>()
    private val clock = TransitionClock()

    // the one that is seeked, children just follow it
    private val root: Transition<*>
        get() {
            var root: Transition<*> = transition
            while (true) root = root.parentTransition ?: return root
        }

    private val isTransitioning get() = transition.currentState != transition.targetState

    override val isDestination get() = transition.targetState == EnterExitState.Visible
    override val isUndecided get() = isTransitioning && clock.state == TransitionClock.State.Undecided

    override val seekFraction: Float?
        get() {
            if (!isTransitioning || clock.state != TransitionClock.State.Seeking) return null
            val root = root
            val total = root.totalDurationNanos
            if (total <= 0L) return 0f
            return (root.playTimeNanos.toDouble() / total).toFloat().coerceIn(0f, 1f)
        }

    override fun onFrame(frame: Frame) {
        val root = root
        clock.onFrame(
            target = root.targetState,
            playTimeNanos = root.playTimeNanos,
            frame = frame,
            isAtEnd = root.playTimeNanos >= root.totalDurationNanos
        )
    }

    override fun retainWhile(isRunning: () -> Boolean): AutoCloseable {
        animations.add(isRunning)
        return AutoCloseable { animations.remove(isRunning) }
    }

    /**
     * Prolongs the transition for as long as elements usually
     * need, by being a part of it. Seeking needs to know all
     * durations, so it can't wait for longer.
     */
    @Composable
    fun ProlongWhileRunning() {
        val hasElements = animations.isNotEmpty()
        val targetState = transition.targetState
        // the destination is only found at layout, when an
        // instant exit would be over
        val isMatchPending = remember(targetState) { mutableStateOf(true) }

        LaunchedEffect(isMatchPending) {
            repeat(MatchFrames + 1) { withFrameNanos { } }
            isMatchPending.value = false
        }

        val isNeeded = hasElements &&
                isTransitioning &&
                (isMatchPending.value || animations.any { it() })

        transition.animateFloat(
            transitionSpec = {
                if (isNeeded) tween(ExitDurationMillis, easing = LinearEasing) else snap()
            },
            label = "Shared elements",
        ) { state ->
            if (isNeeded && state == targetState) 1f else 0f
        }
    }
}

/**
 * Workaround for Compose not telling whether a transition
 * is played or seeked, like by predictive back. Even its
 * isSeeking is false for both. Only when played, it advances
 * by exactly as much as frames do.
 *
 * Can go once Compose tells them apart.
 */
private class TransitionClock {
    enum class State { Undecided, Playing, Seeking }

    var state = State.Undecided
        private set

    private var target: Any? = Unset
    private var lastPlayTime = 0L
    private var lastFrame: Long? = null
    private var lastFrameDelta = 0L
    private var mismatches = 0

    fun onFrame(
        target: Any?,
        playTimeNanos: Long,
        frame: Frame,
        isAtEnd: Boolean
    ) {
        val (frameNanos, previousFrame, durationScale) = frame
        val lastFrame = lastFrame
        // only called in flight, so frames may be missing
        val hasMissedFrames = lastFrame != previousFrame && lastFrame != frameNanos

        if (this.target != target || lastFrame == null || hasMissedFrames) {
            this.target = target
            state = State.Undecided
            mismatches = 0
            lastFrameDelta = 0L
        } else if (frameNanos > lastFrame) {
            val frameDelta = ((frameNanos - lastFrame) / durationScale).toLong()
            val playDelta = playTimeNanos - lastPlayTime

            if (playTimeNanos != 0L || lastPlayTime != 0L) {
                // the transition may update later in a frame, so
                // the previous one counts as well
                val isInSync = abs(playDelta - frameDelta) <= RoundingNanos ||
                        abs(playDelta - lastFrameDelta) <= RoundingNanos

                mismatches = if (isInSync) 0 else mismatches + 1
                state = when {
                    isInSync -> State.Playing
                    // interrupted transitions skip to their end, but
                    // their animations go on
                    isAtEnd && state != State.Seeking -> State.Playing
                    // a single hiccup must not cause a jump
                    state == State.Playing && mismatches < 2 -> State.Playing
                    else -> State.Seeking
                }
            }

            lastFrameDelta = frameDelta
        }

        lastPlayTime = playTimeNanos
        this.lastFrame = frameNanos
    }

    private object Unset
}

private const val RoundingNanos = 2000L
private const val ExitDurationMillis = 500
