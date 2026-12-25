package com.nxoim.caif.stack

import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StackOrchestratorLifecycleTest {
    /** A push animates every affected item to its resolved visible context and keeps those items rendered. */
    @Test
    fun givenPush_whenStackChanges_thenEachItemReceivesItsResolvedTargetAndRenders() = runTest {
        val stack = mutableStateOf(listOf("home"))
        val harness = createStackOrchestratorHarness(backgroundScope, stack)
        runCurrent()

        updateStack(stack, listOf("home", "task"))
        runCurrent()

        assertEquals(StackTestContext.Visible("home"), harness.animations.getValue("home").targets.last())
        assertEquals(StackTestContext.Visible("task"), harness.animations.getValue("task").targets.last())
        assertEquals(setOf("home", "task"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /** A popped item remains rendered while its exit is pending and leaves after that exit completes. */
    @Test
    fun givenPop_whenExitIsStillRunning_thenRemovedItemStaysRenderedUntilExitCompletes() = runTest {
        val exit = CompletableDeferred<Unit>()
        val stack = mutableStateOf(listOf("home", "task"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { key -> RecordingStackAnimation(removalGate = exit.takeIf { key == "task" }) },
        )
        runCurrent()

        updateStack(stack, listOf("home"))
        runCurrent()

        assertEquals(StackTestContext.Removed, harness.animations.getValue("task").targets.last())
        assertEquals(setOf("home", "task"), harness.renderedKeys())

        exit.complete(Unit)
        runCurrent()

        assertEquals(setOf("home"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /** A replacement can render beside the departing item until the old item's exit finishes. */
    @Test
    fun givenReplacement_whenStackChanges_thenDepartingAndArrivingItemsCoexist() = runTest {
        val exit = CompletableDeferred<Unit>()
        val stack = mutableStateOf(listOf("root", "old"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { key -> RecordingStackAnimation(removalGate = exit.takeIf { key == "old" }) },
        )
        runCurrent()

        updateStack(stack, listOf("root", "new"))
        runCurrent()

        assertEquals(StackTestContext.Removed, harness.animations.getValue("old").targets.last())
        assertEquals(StackTestContext.Visible("new"), harness.animations.getValue("new").targets.last())
        assertEquals(setOf("root", "old", "new"), harness.renderedKeys())

        exit.complete(Unit)
        runCurrent()

        assertEquals(setOf("root", "new"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /** Multiple popped items begin their exits in one cycle and are removed independently as each exit completes. */
    @Test
    fun givenMultiplePoppedItems_whenStackChanges_thenExitsStartTogetherAndFinishIndependently() = runTest {
        val exits = mapOf(
            "first" to CompletableDeferred<Unit>(),
            "second" to CompletableDeferred(),
            "third" to CompletableDeferred(),
        )
        val stack = mutableStateOf(listOf("root", "first", "second", "third"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { key -> RecordingStackAnimation(removalGate = exits[key]) },
        )
        runCurrent()

        updateStack(stack, listOf("root"))
        runCurrent()

        exits.keys.forEach { key ->
            assertEquals(StackTestContext.Removed, harness.animations.getValue(key).targets.last())
        }
        assertEquals(setOf("root", "first", "second", "third"), harness.renderedKeys())

        exits.getValue("second").complete(Unit)
        runCurrent()
        assertEquals(setOf("root", "first", "third"), harness.renderedKeys())

        exits.getValue("first").complete(Unit)
        exits.getValue("third").complete(Unit)
        runCurrent()
        assertEquals(setOf("root"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /** Re-adding a key cancels its stale removal so a later completion cannot remove the restored item. */
    @Test
    fun givenRemovedItemIsReAddedBeforeExitCompletes_thenOldExitCannotRemoveRestoredItem() = runTest {
        val exit = CompletableDeferred<Unit>()
        val cancelledExit = CompletableDeferred<Unit>()
        val stack = mutableStateOf(listOf("home", "profile"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { key ->
                RecordingStackAnimation(
                    removalGate = exit.takeIf { key == "profile" },
                    removalCancelled = cancelledExit.takeIf { key == "profile" },
                )
            },
        )
        runCurrent()

        updateStack(stack, listOf("home"))
        runCurrent()
        assertEquals(setOf("home", "profile"), harness.renderedKeys())

        updateStack(stack, listOf("home", "profile"))
        runCurrent()
        assertTrue(cancelledExit.isCompleted)
        assertEquals(StackTestContext.Visible("profile"), harness.animations.getValue("profile").targets.last())

        exit.complete(Unit)
        runCurrent()

        assertEquals(setOf("home", "profile"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /**
     * What the gesture revealed has to be hidden again.
     */
    @Test
    fun givenOpenInputCycle_whenStackChanges_thenItemsOnlyTheInputRevealedAreHiddenAgain() = runTest {
        val stack = mutableStateOf(listOf("home", "task"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { RecordingStackAnimation(isShown = { it == stack.value.last() }) },
        )
        runCurrent()
        assertEquals(setOf("task"), harness.renderedKeys())

        harness.orchestrator.startCycle(Any::class)
        assertEquals(setOf("home", "task"), harness.renderedKeys())

        updateStack(stack, listOf("home", "task", "note"))
        runCurrent()

        assertEquals(setOf("note"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /**
     * A new item may arrive before that is observed.
     */
    @Test
    fun givenOpenInputCycle_whenItEndsTogetherWithANewItemArriving_thenTheNewItemRenders() = runTest {
        val stack = mutableStateOf(listOf("home", "task"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { RecordingStackAnimation(isShown = { it == stack.value.last() }) },
        )
        runCurrent()

        harness.orchestrator.startCycle(Any::class)
        updateStack(stack, listOf("login"))
        harness.orchestrator.progressCycle(harness.orchestrator.currentCycleId)
        runCurrent()

        assertEquals(setOf("login"), harness.renderedKeys())
        assertEquals(StackTestContext.Visible("login"), harness.animations.getValue("login").targets.last())
        harness.orchestrator.dispose()
    }

    /**
     * Only the gesture knows about its exit.
     */
    @Test
    fun givenItemRemovedJustBeforeAnInputCycle_whenStackChangesAgain_thenItStillLeaves() = runTest {
        val stack = mutableStateOf(listOf("home", "task"))
        val harness = createStackOrchestratorHarness(backgroundScope, stack)
        runCurrent()

        updateStack(stack, listOf("home", "note"))
        harness.orchestrator.startCycle(Any::class)
        updateStack(stack, listOf("home"))
        runCurrent()

        assertEquals(StackTestContext.Removed, harness.animations.getValue("task").targets.last())
        assertEquals(setOf("home"), harness.renderedKeys())
        assertEquals(setOf("home"), harness.registry.animations.keys)
        harness.orchestrator.dispose()
    }

    /**
     * Only the gesture in between has seen the change.
     */
    @Test
    fun givenInputCycleSawAChange_whenItIsRevertedBeforeBeingObserved_thenTheStackIsRestored() = runTest {
        val stack = mutableStateOf(listOf("home"))
        val harness = createStackOrchestratorHarness(backgroundScope, stack)
        runCurrent()

        updateStack(stack, listOf("home", "task"))
        harness.orchestrator.startCycle(Any::class)
        harness.orchestrator.progressCycle(harness.orchestrator.currentCycleId)
        updateStack(stack, listOf("home"))
        runCurrent()

        assertEquals(listOf("home"), harness.orchestrator.targetStackKeys)
        assertEquals(setOf("home"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /** Emptying a stack clears its rendered entries, and a later stack can populate the same orchestrator. */
    @Test
    fun givenEmptyStack_whenRepopulated_thenOnlyNewItemsRender() = runTest {
        val stack = mutableStateOf(listOf("old-root", "old-detail"))
        val harness = createStackOrchestratorHarness(backgroundScope, stack)
        runCurrent()

        updateStack(stack, emptyList())
        runCurrent()
        assertTrue(harness.orchestrator.itemsToRender.isEmpty())

        updateStack(stack, listOf("new-root", "new-detail"))
        runCurrent()

        assertEquals(setOf("new-root", "new-detail"), harness.renderedKeys())
        harness.orchestrator.dispose()
    }

    /** After rapid mixed updates settle, every item in the final stack is rendered. */
    @Test
    fun givenManyRapidStackMutations_whenSettled_thenFinalStackItemsAreRendered() = runTest {
        val stack = mutableStateOf(listOf("root"))
        val harness = createStackOrchestratorHarness(backgroundScope, stack, maxAffected = 10)
        runCurrent()
        var current = stack.value

        fun push(item: String): List<String> =
            if (current.size < 6) current + item else current.drop(1) + item

        for (step in 1..1_000) {
            current = when (step % 5) {
                0 -> if (current.size > 3) current.dropLast(1) else push("page-$step")
                1 -> push("page-$step")
                2 -> if (current.size > 2) current.reversed() else push("page-$step")
                3 -> if (current.size > 1) current.dropLast(1) + "replacement-$step" else push("page-$step")
                else -> push("page-$step")
            }
            updateStack(stack, current)
            if (step % 4 == 0) runCurrent()
        }
        runCurrent()

        current.forEach { key -> assertTrue(key in harness.renderedKeys()) }
        harness.orchestrator.dispose()
    }

    /** A failing removal is reported once and the faulty item is no longer rendered or registered. */
    @Test
    fun givenRemovalThrows_whenExitRuns_thenReportsOnceAndStopsRenderingThatItem() = runTest {
        val failure = IllegalStateException("exit failed")
        val failures = mutableListOf<Throwable>()
        val handler = CoroutineExceptionHandler { _, error -> failures += error }
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler) + handler)
        val stack = mutableStateOf(listOf("home", "broken"))
        val harness = createStackOrchestratorHarness(
            scope = scope,
            stack = stack,
            animationFor = { key -> RecordingStackAnimation(removalFailure = failure.takeIf { key == "broken" }) },
        )
        try {
            runCurrent()

            updateStack(stack, listOf("home"))
            runCurrent()

            assertEquals(listOf<Throwable>(failure), failures)
            assertEquals(setOf("home"), harness.renderedKeys())
            assertFalse("broken" in harness.registry.animations)
        } finally {
            try {
                harness.orchestrator.dispose()
            } finally {
                scope.cancel()
            }
        }
    }

    /** Disposing stops stack observation so later state changes cannot repopulate rendered items. */
    @Test
    fun givenDisposedOrchestrator_whenStackChangesLater_thenRemainsEmpty() = runTest {
        val stack = mutableStateOf(listOf("home"))
        val harness = createStackOrchestratorHarness(backgroundScope, stack)
        runCurrent()
        assertEquals(setOf("home"), harness.renderedKeys())

        harness.orchestrator.dispose()
        updateStack(stack, listOf("later"))
        runCurrent()

        assertTrue(harness.orchestrator.itemsToRender.isEmpty())
        assertFalse("later" in harness.animations)
    }
}

private fun StackOrchestratorHarness.renderedKeys(): Set<String> =
    orchestrator.itemsToRender.map { it.first.first }.toSet()
