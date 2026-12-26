package com.nxoim.caif.selection

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import com.nxoim.caif.core.AnimationSelectionStrategy
import com.nxoim.caif.core.ItemAnimation
import com.nxoim.caif.core.ItemAnimationFactory
import com.nxoim.caif.core.buildAnimationFactory
import com.nxoim.caif.core.chooseStrategy
import com.nxoim.caif.core.fromItem
import com.nxoim.caif.core.getAndSelectCapability
import com.nxoim.caif.core.perItem
import com.nxoim.caif.prefabs.stack.AffectedItemsPolicy
import com.nxoim.caif.prefabs.stack.ContextResolver
import com.nxoim.caif.prefabs.stack.ItemAnimationRegistry
import com.nxoim.caif.prefabs.stack.RenderOrderStrategy
import com.nxoim.caif.prefabs.stack.StackOrchestrator
import com.nxoim.caif.prefabs.stack.StackOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AnimationSelectionApplicationTest {
    /**
     * Choose the input variant before calculating participation, so the policy
     * sees that variant's visibility rather than the default animation's visibility.
     */
    @Test
    fun selectedInputVisibilityDeterminesWhichItemsParticipate() = runTest {
        val stack = mutableStateOf(listOf("a", "b", "c"))
        val factory = buildAnimationFactory<String, String, SelectionContext> { _, _ ->
            defaultAnimation { VisibilityInputAnimation(visible = false) }
            onInput<ShowParticipantsInput> { VisibilityInputAnimation(visible = true) }
            onInput<HideParticipantsInput> { VisibilityInputAnimation(visible = false) }
        }
        val policy = AffectedItemsPolicy<String, String, SelectionContext> { _, keys, isVisible, _, targets, _, _, _ ->
            keys.values.filterTo(linkedSetOf()) { key -> isVisible(key, targets.getValue(key)) }
        }
        val orchestrator = StackOrchestrator(
            scope = backgroundScope,
            stack = stack,
            stackOrder = StackOrder.TopmostLast,
            registry = ItemAnimationRegistry(factory),
            resolver = SelectionContextResolver,
            affectedItemsPolicy = policy,
            maxAffected = Int.MAX_VALUE,
            renderOrder = RenderOrderStrategy.insertionOrder(),
        )
        try {
            runCurrent()

            assertEquals(setOf("a", "b", "c"), orchestrator.startCycle(ShowParticipantsInput::class).keys)
            assertTrue(orchestrator.startCycle(HideParticipantsInput::class).isEmpty())
        } finally {
            orchestrator.dispose()
        }
    }

    /**
     * A conditional strategy sees the input and target stack once per cycle.
     * Settling does not choose again; a later cycle can choose individual behavior
     * after an earlier cycle shared the source across all participants.
     */
    @Test
    fun conditionalChoiceReceivesTheInputAndSnapshotOncePerCycleAndPersistsThroughProgress() = runTest {
        val stack = mutableStateOf(listOf("feed", "detail"))
        val choices = mutableListOf<Pair<KClass<*>?, List<String>>>()
        val shared = fromItem<String> { it.last() }
        val individual = perItem<String>()
        var share = false
        val strategy = chooseStrategy<String> { input, _, target ->
            choices += input to target
            if (share && input == NavigationInput::class) shared else individual
        }
        val factory = buildAnimationFactory<String, String, SelectionContext>(strategy) { item, _ ->
            defaultAnimation { SelectedAnimation("$item:default") }
            onInput<NavigationInput> { NavigationInputAnimation("$item:input", removalGate = null) }
        }
        val orchestrator = StackOrchestrator(
            scope = backgroundScope,
            stack = stack,
            stackOrder = StackOrder.TopmostLast,
            registry = ItemAnimationRegistry(factory),
            resolver = SelectionContextResolver,
            maxAffected = Int.MAX_VALUE,
            renderOrder = RenderOrderStrategy.insertionOrder(),
        )
        try {
            runCurrent()
            choices.clear()
            share = true

            val sharedInput = orchestrator.startCycle(NavigationInput::class)

            assertEquals(
                mapOf<Any, String>("feed" to "detail:input", "detail" to "detail:input"),
                sharedInput.mapValues { it.value!!.id },
            )
            assertEquals(1, choices.size)
            assertEquals(NavigationInput::class, choices.single().first)
            assertSame(stack.value, choices.single().second)

            orchestrator.progressCycle(orchestrator.currentCycleId)
            runCurrent()
            assertEquals(1, choices.size)

            share = false
            val ownInput = orchestrator.startCycle(NavigationInput::class)
            assertEquals(mapOf<Any, String>("feed" to "feed:input", "detail" to "detail:input"), ownInput.mapValues { it.value!!.id })
            assertEquals(2, choices.size)
        } finally {
            orchestrator.dispose()
        }
    }

    /**
     * A strategy can select a departing item from the previous stack and apply
     * its declarations to items that remain after the pop.
     */
    @Test
    fun departingPreviousTopProvidesTheSharedDefinitionToRemainingItems() = runTest {
        var strategyCalls = 0
        val factory = buildAnimationFactory<String, String, SelectionContext>(
            selectionStrategy = AnimationSelectionStrategy { _, previous, target ->
                strategyCalls++
                if (target.size < previous.size && previous.take(target.size) == target) {
                    previous.lastOrNull()
                } else {
                    target.firstOrNull()
                }
            }
        ) { item, _ ->
            defaultAnimation { SelectedAnimation("source:$item") }
        }
        val stack = mutableStateOf(listOf("feed", "detail"))
        val registry = ItemAnimationRegistry(factory)
        val orchestrator = StackOrchestrator(
            scope = backgroundScope,
            stack = stack,
            stackOrder = StackOrder.TopmostLast,
            registry = registry,
            resolver = SelectionContextResolver,
            maxAffected = Int.MAX_VALUE,
            renderOrder = RenderOrderStrategy.byStackIndex(),
        )

        try {
            runCurrent()
            assertEquals("source:feed", registry.get("feed")?.getAndSelectCapability<SelectedAnimation>()?.id)
            val callsBeforePop = strategyCalls
            stack.value = listOf("feed")

            orchestrator.startCycle(stack.value)

            assertEquals(callsBeforePop + 1, strategyCalls)
            assertEquals("source:detail", registry.get("feed")?.getAndSelectCapability<SelectedAnimation>()?.id)
        } finally {
            orchestrator.dispose()
        }
    }

    /**
     * A shared source must belong to the previous or target stack; an unrelated
     * item is rejected with a diagnostic naming that selection requirement.
     */
    @Test
    fun sourceOutsideBothSnapshotsFailsWithTheSelectionContract() = runTest {
        val factory = buildAnimationFactory<String, String, SelectionContext>(
            selectionStrategy = AnimationSelectionStrategy { _, _, _ -> "outside" }
        ) { item, _ ->
            defaultAnimation { SelectedAnimation(item) }
        }
        val stack = mutableStateOf(listOf("feed"))
        val orchestrator = StackOrchestrator(
            scope = backgroundScope,
            stack = stack,
            stackOrder = StackOrder.TopmostLast,
            registry = ItemAnimationRegistry(factory),
            resolver = SelectionContextResolver,
            maxAffected = Int.MAX_VALUE,
            renderOrder = RenderOrderStrategy.byStackIndex(),
        )

        try {
            val failure = assertFailsWith<IllegalArgumentException> {
                orchestrator.startCycle(stack.value)
            }

            assertTrue(failure.message.orEmpty().contains("must belong to the previous or target stack snapshot"))
        } finally {
            orchestrator.dispose()
        }
    }

    /**
     * Narrowing visibility hides an ordinary view after settling and delays hiding
     * a view with a running external transition until it finishes. Both registered
     * wrappers survive hiding and are reused when visibility expands.
     */
    @Test
    fun hiddenViewsKeepTheirEntriesWhileExternalTransitionsFinishAndVisibilityReturns() = runTest {
        var factory = visibilityFactory(hiddenItems = emptySet())
        val stack = mutableStateOf(listOf("a", "b", "c", "d"))
        val registry = ItemAnimationRegistry.fromProvider { factory }
        val orchestrator = StackOrchestrator(
            scope = backgroundScope,
            stack = stack,
            stackOrder = StackOrder.TopmostLast,
            registry = registry,
            resolver = SelectionContextResolver,
            maxAffected = Int.MAX_VALUE,
            renderOrder = RenderOrderStrategy.byStackIndex(),
        )
        val externalRunning = mutableStateOf(true)
        val externalRegistration = orchestrator.registerExternalAnimation("b") { externalRunning.value }

        try {
            runCurrent()
            val ordinaryEntry = registry.animations.getValue("a")
            val externallyRetainedEntry = registry.animations.getValue("b")

            factory = visibilityFactory(hiddenItems = setOf("a", "b"))
            orchestrator.startCycle(stack.value)
            orchestrator.progressCycle()
            runCurrent()

            assertEquals(setOf("b", "c", "d"), orchestrator.itemsToRender.map { it.first.first }.toSet())
            assertSame(ordinaryEntry, registry.animations.getValue("a"))

            mutateSnapshot { externalRunning.value = false }
            runCurrent()
            assertEquals(setOf("c", "d"), orchestrator.itemsToRender.map { it.first.first }.toSet())
            assertSame(externallyRetainedEntry, registry.animations.getValue("b"))

            factory = visibilityFactory(hiddenItems = emptySet())
            orchestrator.startCycle(stack.value)
            orchestrator.progressCycle()
            runCurrent()

            assertEquals(setOf("a", "b", "c", "d"), orchestrator.itemsToRender.map { it.first.first }.toSet())
            assertSame(ordinaryEntry, registry.animations.getValue("a"))
            assertSame(externallyRetainedEntry, registry.animations.getValue("b"))
        } finally {
            externalRegistration.unregister()
            orchestrator.dispose()
        }
    }

    /**
     * Cancelling or confirming an input keeps the common source and each
     * participant's selected instance through settling. After a confirmed exit
     * finishes, the remaining participant still uses that same input instance.
     */
    @Test
    fun commonSourceAndParticipantInstancesRemainSelectedThroughCancelAndConfirmedPopProgress() = runTest {
        for (confirmPop in listOf(false, true)) {
            val removalGate = CompletableDeferred<Unit>()
            val stack = mutableStateOf(listOf("feed", "detail"))
            val factory = buildAnimationFactory<String, String, SelectionContext>(fromItem { it.last() }) { item, _ ->
                defaultAnimation { SelectedAnimation("$item:default") }
                onInput<NavigationInput> {
                    NavigationInputAnimation("$item:input", removalGate.takeIf { item == "detail" })
                }
            }
            val registry = ItemAnimationRegistry(factory)
            val orchestrator = StackOrchestrator(
                scope = backgroundScope,
                stack = stack,
                stackOrder = StackOrder.TopmostLast,
                registry = registry,
                resolver = SelectionContextResolver,
                maxAffected = Int.MAX_VALUE,
                renderOrder = RenderOrderStrategy.byStackIndex(),
            )

            try {
                runCurrent()
                val participants = orchestrator.startCycle(NavigationInput::class)
                assertEquals(
                    mapOf<Any, String>("feed" to "detail:input", "detail" to "detail:input"),
                    participants.mapValues { it.value!!.id },
                )
                val remaining = registry.animations.getValue("feed")
                    .getAndSelectCapability<NavigationInputAnimation>()!!
                val departing = registry.animations.getValue("detail")
                    .getAndSelectCapability<NavigationInputAnimation>()!!

                if (confirmPop) mutateSnapshot { stack.value = listOf("feed") }
                orchestrator.progressCycle(orchestrator.currentCycleId)
                runCurrent()

                assertSame(
                    remaining,
                    registry.animations.getValue("feed").getAndSelectCapability<NavigationInputAnimation>(),
                )
                assertSame(
                    departing,
                    registry.animations.getValue("detail").getAndSelectCapability<NavigationInputAnimation>(),
                )
                assertEquals(confirmPop, departing.targets.last().removed)

                if (confirmPop) {
                    removalGate.complete(Unit)
                    runCurrent()
                    assertSame(
                        remaining,
                        registry.animations.getValue("feed").getAndSelectCapability<NavigationInputAnimation>(),
                    )
                }
            } finally {
                orchestrator.dispose()
            }
        }
    }

    /**
     * Emptying a stack that previously shared the target top's animation clears
     * rendering once its removals finish.
     */
    @Test
    fun emptyTargetClearsRenderingAfterTargetTopmostSharedSelection() = runTest {
        val stack = mutableStateOf(listOf("feed", "detail"))
        val factory = buildAnimationFactory<String, String, SelectionContext>(fromItem { it.last() }) { item, _ ->
            defaultAnimation { SelectedAnimation("source:$item") }
        }
        val orchestrator = StackOrchestrator(
            scope = backgroundScope,
            stack = stack,
            stackOrder = StackOrder.TopmostLast,
            registry = ItemAnimationRegistry(factory),
            resolver = SelectionContextResolver,
            maxAffected = Int.MAX_VALUE,
            renderOrder = RenderOrderStrategy.byStackIndex(),
        )
        try {
            runCurrent()
            assertEquals(
                mapOf("feed" to "source:detail", "detail" to "source:detail"),
                orchestrator.itemsToRender.associate { (item, animation) ->
                    item.first to animation.getAndSelectCapability<SelectedAnimation>()!!.id
                },
            )

            mutateSnapshot { stack.value = emptyList() }
            runCurrent()

            assertTrue(orchestrator.itemsToRender.isEmpty())
        } finally {
            orchestrator.dispose()
        }
    }
}

private data class SelectionContext(val removed: Boolean = false)

private object SelectionContextResolver : ContextResolver<String, String, SelectionContext, Unit> {
    override fun keyFor(itemType: String): String = itemType

    override fun buildContexts(
        stack: List<String>,
        previousStack: List<String>?,
        treatNewEnteringAsPreparing: Boolean,
        recalculateEnteringToMoving: Boolean,
        previousContexts: Map<String, SelectionContext>?
    ): Map<String, Pair<SelectionContext, Unit>> =
        (previousStack.orEmpty() + stack).distinct().associateWith { item ->
            SelectionContext(removed = item !in stack) to Unit
        }
}

private class SelectedAnimation(
    val id: String,
    val visible: Boolean = true,
) : ItemAnimation<SelectionContext> {
    override val modifier = Modifier
    val targets = mutableListOf<SelectionContext>()

    override fun reset(context: SelectionContext) = Unit
    override suspend fun animateTo(target: SelectionContext) {
        targets += target
    }
    override fun willBeVisible(context: SelectionContext) = visible

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        if (kClass.isInstance(this)) this as T else null
}

private fun visibilityFactory(
    hiddenItems: Set<String>,
): ItemAnimationFactory<String, String, SelectionContext> =
    buildAnimationFactory { item, _ ->
        defaultAnimation { SelectedAnimation(item, visible = item !in hiddenItems) }
    }

private interface ShowParticipantsInput
private interface HideParticipantsInput

private class VisibilityInputAnimation(private val visible: Boolean) :
    ItemAnimation<SelectionContext>, ShowParticipantsInput, HideParticipantsInput {
    override val modifier = Modifier
    override fun reset(context: SelectionContext) = Unit
    override suspend fun animateTo(target: SelectionContext) = Unit
    override fun willBeVisible(context: SelectionContext) = visible

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        if (kClass.isInstance(this)) this as T else null
}

private interface NavigationInput {
    val id: String
}

private class NavigationInputAnimation(
    override val id: String,
    private val removalGate: CompletableDeferred<Unit>?,
) : ItemAnimation<SelectionContext>, NavigationInput {
    override val modifier = Modifier
    val targets = mutableListOf<SelectionContext>()

    override fun reset(context: SelectionContext) = Unit

    override suspend fun animateTo(target: SelectionContext) {
        targets += target
        if (target.removed) removalGate?.await()
    }

    override fun willBeVisible(context: SelectionContext) = true

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        if (kClass.isInstance(this)) this as T else null
}

private fun mutateSnapshot(update: () -> Unit) {
    Snapshot.withMutableSnapshot { update() }
    Snapshot.sendApplyNotifications()
}
