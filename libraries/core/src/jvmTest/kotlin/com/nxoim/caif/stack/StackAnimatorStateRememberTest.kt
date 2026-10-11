package com.nxoim.caif.stack

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import com.nxoim.caif.core.ItemAnimation
import com.nxoim.caif.core.ItemAnimationFactory
import com.nxoim.caif.core.buildAnimationFactory
import com.nxoim.caif.core.fromItem
import com.nxoim.caif.core.getAndSelectCapability
import com.nxoim.caif.prefabs.stack.AffectedItemsPolicy
import com.nxoim.caif.prefabs.stack.StackAnimatorState
import com.nxoim.caif.prefabs.stack.StackItemPosition
import com.nxoim.caif.prefabs.stack.StackOrder
import com.nxoim.caif.prefabs.stack.rememberStackAnimatorState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class StackAnimatorStateRememberTest {
    /**
     * Default and explicit stack directions agree on the top participants, drawing
     * order, and current/previous depths across push and pop, without replacing
     * the remembered animator.
     */
    @Test
    fun rememberedDefaultsKeepParticipantsDrawingAndDepthsAlignedOnPushAndPop() = runTest {
        runOrderScenario(
            scope = backgroundScope,
            order = StackOrder.TopmostLast,
            explicitOrder = false,
            initial = listOf("bottom", "middle", "top"),
            top = "top",
            adjacent = "middle",
            pushed = listOf("bottom", "middle", "top", "detail"),
        )
        runOrderScenario(
            scope = backgroundScope,
            order = StackOrder.TopmostLast,
            explicitOrder = true,
            initial = listOf("bottom", "middle", "top"),
            top = "top",
            adjacent = "middle",
            pushed = listOf("bottom", "middle", "top", "detail"),
        )
        runOrderScenario(
            scope = backgroundScope,
            order = StackOrder.TopmostFirst,
            explicitOrder = true,
            initial = listOf("top", "middle", "bottom"),
            top = "top",
            adjacent = "middle",
            pushed = listOf("detail", "top", "middle", "bottom"),
        )
    }

    /**
     * Recomposition with an equal factory configuration preserves the existing
     * item animation, including when a later stack change starts another cycle.
     */
    @Test
    fun equivalentFactoryConfigurationKeepsExistingInstancesThroughTheNextCycle() = runTest {
        val stack = mutableStateOf(listOf("a", "b"))
        val revision = mutableStateOf(0)
        var factory = ConfiguredPositionFactory("stable")
        lateinit var animator: StackAnimatorState<String, String, StackItemPosition>

        withHeadlessComposition(
            scope = backgroundScope,
            content = {
                revision.value
                animator = rememberStackAnimatorState(
                    stack = stack,
                    keyFor = { it },
                    factory = factory,
                    scope = backgroundScope,
                )
            },
        ) { flush ->
            val original = animationFor(animator, "b").getAndSelectCapability<TaggedPositionAnimation>()!!

            factory = ConfiguredPositionFactory("stable")
            mutateSnapshot { revision.value++ }
            flush()
            mutateSnapshot { stack.value = listOf("a", "b", "c") }
            flush()

            assertSame(original, animationFor(animator, "b").getAndSelectCapability<TaggedPositionAnimation>())
        }
    }

    /**
     * A changed factory preserves the animator and current animation during
     * recomposition; its replacement animation becomes active on the next stack cycle.
     */
    @Test
    fun updatedFactoryRebindsItemsOnNextCycleWithoutReplacingAnimator() = runTest {
        val stack = mutableStateOf(listOf("a", "b", "c"))
        val revision = mutableStateOf(0)
        val policyCalls = mutableListOf<String>()
        var factory = taggedFactory("first")
        val policy = selectingPolicy("stable", setOf("c"), policyCalls)
        lateinit var animator: StackAnimatorState<String, String, StackItemPosition>

        withHeadlessComposition(
            scope = backgroundScope,
            content = {
                revision.value
                animator = rememberStackAnimatorState(
                    stack = stack,
                    keyFor = { it },
                    factory = factory,
                    affectedItemsPolicy = policy,
                    maxAffected = 3,
                    scope = backgroundScope,
                )
            },
        ) { flush ->
            val originalAnimator = animator
            val originalC = animationFor(animator, "c").getAndSelectCapability<TaggedPositionAnimation>()!!
            assertEquals("first:c", originalC.id)

            factory = taggedFactory("second")
            mutateSnapshot { revision.value++ }
            flush()

            assertSame(originalAnimator, animator)
            assertSame(originalC, animationFor(animator, "c").getAndSelectCapability<TaggedPositionAnimation>())

            mutateSnapshot { stack.value = listOf("a", "b", "c", "d") }
            flush()

            assertSame(originalAnimator, animator)
            assertEquals("stable", policyCalls.last())
            val updatedC = animationFor(animator, "c").getAndSelectCapability<TaggedPositionAnimation>()
            assertEquals("second:c", updatedC?.id)
            assertNotSame(originalC, updatedC)
        }
    }

    /**
     * A replacement participation policy takes effect on the next stack change.
     * Recomposition preserves the animator and does not apply the policy early.
     */
    @Test
    fun replacedParticipationPolicyIsUsedOnNextCycleWithoutReplacingAnimator() = runTest {
        val stack = mutableStateOf(listOf("a", "b", "c"))
        val revision = mutableStateOf(0)
        val policyCalls = mutableListOf<String>()
        val factory = taggedFactory("stable")
        var policy = selectingPolicy("initial", setOf("b", "c"), policyCalls)
        lateinit var animator: StackAnimatorState<String, String, StackItemPosition>

        withHeadlessComposition(
            scope = backgroundScope,
            content = {
                revision.value
                animator = rememberStackAnimatorState(
                    stack = stack,
                    keyFor = { it },
                    factory = factory,
                    affectedItemsPolicy = policy,
                    maxAffected = 3,
                    scope = backgroundScope,
                )
            },
        ) { flush ->
            val originalAnimator = animator
            val b = animationFor(animator, "b").getAndSelectCapability<TaggedPositionAnimation>()!!
            val c = animationFor(animator, "c").getAndSelectCapability<TaggedPositionAnimation>()!!
            val bTargetCount = b.targets.size
            val cTargetCount = c.targets.size

            policy = selectingPolicy("updated", setOf("c"), policyCalls)
            mutateSnapshot { revision.value++ }
            flush()

            assertSame(originalAnimator, animator)
            assertEquals("initial", policyCalls.last())

            mutateSnapshot { stack.value = listOf("a", "b", "c", "d") }
            flush()

            assertSame(originalAnimator, animator)
            assertEquals("updated", policyCalls.last())
            assertEquals(cTargetCount + 1, c.targets.size)
            assertEquals(bTargetCount, b.targets.size)
        }
    }

    /**
     * Remembering a delegating factory preserves its declared common source,
     * so the background participant receives the chosen destination's animation.
     */
    @Test
    fun rememberedWrapperRetainsDeclaredCommonSourceDefinitions() = runTest {
        val stack = mutableStateOf(listOf("feed", "detail"))
        val declared = buildAnimationFactory<String, String, StackItemPosition>(
            selectionStrategy = fromItem { it.last() },
        ) { item, _ ->
            defaultAnimation { TaggedPositionAnimation("wrapped:$item") }
        }
        val wrapped = object : ItemAnimationFactory<String, String, StackItemPosition> by declared {}
        lateinit var animator: StackAnimatorState<String, String, StackItemPosition>

        withHeadlessComposition(
            scope = backgroundScope,
            content = {
                animator = rememberStackAnimatorState(
                    stack = stack,
                    keyFor = { it },
                    factory = wrapped,
                    maxAffected = 2,
                    scope = backgroundScope,
                )
            },
        ) {
            val feed = animationFor(animator, "feed")
            assertEquals("wrapped:detail", feed.getAndSelectCapability<TaggedPositionAnimation>()?.id)
        }
    }
}

private suspend fun TestScope.runOrderScenario(
    scope: CoroutineScope,
    order: StackOrder,
    explicitOrder: Boolean,
    initial: List<String>,
    top: String,
    adjacent: String,
    pushed: List<String>,
) {
    val stack = mutableStateOf(initial)
    val animations = mutableMapOf<String, PositionProbeAnimation>()
    val factory = buildAnimationFactory<String, String, StackItemPosition> { item, _ ->
        defaultAnimation { PositionProbeAnimation(item).also { animations[item] = it } }
    }
    lateinit var animator: StackAnimatorState<String, String, StackItemPosition>
    withHeadlessComposition(
        scope = scope,
        content = {
            animator = if (explicitOrder) {
                rememberStackAnimatorState(
                    stack = stack,
                    keyFor = { it },
                    factory = factory,
                    stackOrder = order,
                    maxAffected = 2,
                    scope = scope,
                )
            } else {
                rememberStackAnimatorState(
                    stack = stack,
                    keyFor = { it },
                    factory = factory,
                    maxAffected = 2,
                    scope = scope,
                )
            }
        },
    ) { flush ->
        assertEquals(listOf(adjacent, top), animator.itemsToRender.map { it.first.first })
        assertEquals(0, (animations.getValue(top).targets.last() as StackItemPosition.Inside).index)
        assertEquals(1, (animations.getValue(adjacent).targets.last() as StackItemPosition.Inside).index)
        val originalAnimator = animator

        mutateSnapshot { stack.value = pushed }
        flush()

        assertSame(originalAnimator, animator)
        assertEquals(listOf(top, "detail"), animator.itemsToRender.map { it.first.first })
        assertEquals(StackItemPosition.Inside(1, 0), animations.getValue(top).targets.last())
        assertEquals(StackItemPosition.Inside(0, null), animations.getValue("detail").targets.last())

        mutateSnapshot { stack.value = initial }
        flush()

        assertSame(originalAnimator, animator)
        assertEquals(listOf(adjacent, top), animator.itemsToRender.map { it.first.first })
        assertEquals(StackItemPosition.Inside(0, 1), animations.getValue(top).targets.last())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun TestScope.withHeadlessComposition(
    scope: CoroutineScope,
    content: @Composable () -> Unit,
    verify: suspend (suspend () -> Unit) -> Unit,
) {
    val frameClock = BroadcastFrameClock()
    val recomposer = Recomposer(scope.coroutineContext + frameClock)
    val composition = Composition(UnitApplier(), recomposer)
    val recomposerJob: Job = scope.launch(frameClock) { recomposer.runRecomposeAndApplyChanges() }
    var frameTimeNanos = 0L
    val flush: suspend () -> Unit = {
        runCurrent()
        frameTimeNanos += 16_000_000L
        frameClock.sendFrame(frameTimeNanos)
        runCurrent()
    }
    try {
        composition.setContent(content)
        flush()
        verify(flush)
    } finally {
        composition.dispose()
        recomposer.close()
        recomposerJob.cancel()
    }
}

private class UnitApplier : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}

private class PositionProbeAnimation(val id: String) : ItemAnimation<StackItemPosition> {
    override val modifier = Modifier
    val targets = mutableListOf<StackItemPosition>()

    override fun reset(context: StackItemPosition) = Unit
    override suspend fun animateTo(target: StackItemPosition) {
        targets += target
    }
    override fun willBeVisible(context: StackItemPosition) =
        context is StackItemPosition.Inside && context.index < 2
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? = null
}

private class TaggedPositionAnimation(val id: String) : ItemAnimation<StackItemPosition> {
    override val modifier = Modifier
    val targets = mutableListOf<StackItemPosition>()

    override fun reset(context: StackItemPosition) = Unit
    override suspend fun animateTo(target: StackItemPosition) {
        targets += target
    }
    override fun willBeVisible(context: StackItemPosition) = true

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        if (kClass.isInstance(this)) this as T else null
}

private fun animationFor(
    animator: StackAnimatorState<String, String, StackItemPosition>,
    key: String,
): ItemAnimation<StackItemPosition> = animator.itemsToRender.single { it.first.first == key }.second

private data class ConfiguredPositionFactory(val label: String) :
    ItemAnimationFactory<String, String, StackItemPosition> {
    override fun create(item: String, key: String): ItemAnimation<StackItemPosition> =
        TaggedPositionAnimation("$label:$item")
}

private fun taggedFactory(
    label: String,
): ItemAnimationFactory<String, String, StackItemPosition> =
    buildAnimationFactory { item, _ ->
        defaultAnimation { TaggedPositionAnimation("$label:$item") }
    }

private fun selectingPolicy(
    label: String,
    selected: Set<String>,
    calls: MutableList<String>,
): AffectedItemsPolicy<String, String, StackItemPosition> =
    AffectedItemsPolicy { _, keys, _, _, _, _, _, _ ->
        calls += label
        selected.mapNotNullTo(linkedSetOf()) { keys[it] }
    }

private fun mutateSnapshot(update: () -> Unit) {
    Snapshot.withMutableSnapshot { update() }
    Snapshot.sendApplyNotifications()
}
