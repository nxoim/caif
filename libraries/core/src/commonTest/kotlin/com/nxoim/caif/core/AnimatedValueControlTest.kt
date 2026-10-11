package com.nxoim.caif.core

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import com.nxoim.caif.core.base.AnimatedFloat
import com.nxoim.caif.core.base.AnimatedInt
import com.nxoim.caif.core.base.AnimatedIntOffset
import com.nxoim.caif.core.base.AnimatedOffset
import com.nxoim.caif.core.base.GenericMutableAnimatedValue
import com.nxoim.caif.core.base.MutableAnimatedValue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AnimatedValueControlTest {
    /**
     * A direct assignment takes ownership immediately: it cancels motion, clears velocity, and cannot
     * be overwritten by later frames in either specialized or generic scalar storage.
     */
    @Test
    fun directWriteCancelsRunningAnimationPublishesValueAndClearsVelocity() = runTest {
        for (value in scalarValues()) {
            val clock = BroadcastFrameClock()
            val animation = launch(clock) { value.animateTo(100f, tween(1_000, easing = LinearEasing)) }
            frame(clock, 0)
            frame(clock, 100)

            value.value = -25f

            assertTrue(animation.isCancelled)
            assertEquals(-25f, value.value)
            assertEquals(0f, value.velocity)
            frame(clock, 500)
            assertEquals(-25f, value.value)
        }
    }

    /** After manual interruption, the next animation begins at the assigned position and reaches its new target. */
    @Test
    fun replacementAnimationStartsFromTheInterruptedValue() = runTest {
        val value = AnimatedFloat()
        val clock = BroadcastFrameClock()
        launch(clock) { value.animateTo(100f, tween(1_000, easing = LinearEasing)) }
        frame(clock, 0)
        frame(clock, 100)
        value.value = 40f

        val replacement = launch(clock) { value.animateTo(60f, tween(1_000, easing = LinearEasing)) }
        frame(clock, 200)
        assertEquals(40f, value.value)
        frame(clock, 1_200)

        assertTrue(replacement.isCompleted)
        assertEquals(60f, value.value)
    }

    /** Repeated manual scalar updates remain authoritative over later frames from each interrupted animation. */
    @Test
    fun repeatedScalarInterruptionsPreserveEachAssignedValueAfterLaterFrames() = runTest {
        for (value in scalarValues()) {
            val clock = BroadcastFrameClock()
            repeat(4) { index ->
                val start = index * 100L
                launch(clock) { value.animateTo(100f, tween(1_000)) }
                frame(clock, start)
                frame(clock, start + 16)

                val assigned = -10f * (index + 1)
                value.value = assigned
                frame(clock, start + 32)

                assertEquals(assigned, value.value)
            }
        }
    }

    /** Specialized and generic vector storage both protect each manual position from stale animation frames. */
    @Test
    fun repeatedVectorInterruptionsPreserveEachAssignedValueAfterLaterFrames() = runTest {
        val values = listOf<MutableAnimatedValue<Offset>>(
            AnimatedOffset(),
            GenericMutableAnimatedValue(Offset.VectorConverter, Offset.Zero, Offset.Zero, "vector")
        )
        for (value in values) {
            val clock = BroadcastFrameClock()
            repeat(4) { index ->
                val start = index * 100L
                launch(clock) { value.animateTo(Offset(100f, 200f), tween(1_000)) }
                frame(clock, start)
                frame(clock, start + 16)

                val assigned = Offset(-10f * (index + 1), 20f * (index + 1))
                value.value = assigned
                frame(clock, start + 32)

                assertEquals(assigned, value.value)
            }
        }
    }

    /** Integer values remain at each assigned position when running animations are repeatedly interrupted. */
    @Test
    fun repeatedIntegerInterruptionsPreserveEachAssignedValueAfterLaterFrames() = runTest {
        val value = AnimatedInt()
        val clock = BroadcastFrameClock()
        repeat(4) { index ->
            val start = index * 100L
            launch(clock) { value.animateTo(100, tween(1_000)) }
            frame(clock, start)
            frame(clock, start + 16)

            val assigned = -10 * (index + 1)
            value.value = assigned
            frame(clock, start + 32)

            assertEquals(assigned, value.value)
        }
    }

    /** Repeated interruption cannot let a stale frame overwrite either component of an assigned integer position. */
    @Test
    fun repeatedIntegerVectorInterruptionsPreserveEachAssignedValueAfterLaterFrames() = runTest {
        val value = AnimatedIntOffset()
        val clock = BroadcastFrameClock()
        repeat(4) { index ->
            val start = index * 100L
            launch(clock) { value.animateTo(IntOffset(100, 200), tween(1_000)) }
            frame(clock, start)
            frame(clock, start + 16)

            val assigned = IntOffset(-10 * (index + 1), 20 * (index + 1))
            value.value = assigned
            frame(clock, start + 32)

            assertEquals(assigned, value.value)
        }
    }

    /**
     * Target stopping converts an early overshoot into normal completion at the exact target with zero velocity,
     * without waiting for the animation's remaining duration or leaking cancellation to the caller.
     */
    @Test
    fun scalarBoundaryStoppingCompletesAtTheTargetOnAnOvershootingFrame() = runTest {
        val value = AnimatedFloat()
        val clock = BroadcastFrameClock()
        val animation = launch(clock) {
            value.animateTo(
                target = 100f,
                spec = keyframes {
                    durationMillis = 400
                    150f at 100
                },
                stopOnTargetReached = true
            )
        }
        frame(clock, 0)
        frame(clock, 100)

        assertTrue(animation.isCompleted && !animation.isCancelled)
        assertEquals(100f, value.value)
        assertEquals(0f, value.velocity)
    }

    /**
     * Crossing one axis alone must keep a vector animation running; once both axes cross, target stopping
     * completes normally at the exact target and clears both velocity components.
     */
    @Test
    fun vectorBoundaryStoppingWaitsUntilBothComponentsReachTheirTargets() = runTest {
        val value = AnimatedOffset()
        val clock = BroadcastFrameClock()
        val target = Offset(100f, -200f)
        val animation = launch(clock) {
            value.animateTo(
                target = target,
                spec = keyframes {
                    durationMillis = 400
                    Offset(150f, -100f) at 100
                    Offset(150f, -300f) at 200
                },
                stopOnTargetReached = true
            )
        }
        frame(clock, 0)
        frame(clock, 100)
        assertTrue(animation.isActive)
        frame(clock, 200)

        assertTrue(animation.isCompleted && !animation.isCancelled)
        assertEquals(target, value.value)
        assertEquals(Offset.Zero, value.velocity)
    }

    private fun scalarValues() = listOf<MutableAnimatedValue<Float>>(
        AnimatedFloat(),
        GenericMutableAnimatedValue(Float.VectorConverter, 0f, 0f, "scalar")
    )

    private fun TestScope.frame(clock: BroadcastFrameClock, millis: Long) {
        runCurrent()
        clock.sendFrame(millis * 1_000_000)
        runCurrent()
    }
}
