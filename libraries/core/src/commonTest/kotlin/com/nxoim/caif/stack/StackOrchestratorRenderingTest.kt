package com.nxoim.caif.stack

import androidx.compose.runtime.mutableStateOf
import com.nxoim.caif.prefabs.stack.AffectedItemsPolicy
import com.nxoim.caif.prefabs.stack.RenderOrderStrategy
import com.nxoim.caif.prefabs.stack.StackOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StackOrchestratorRenderingTest {
    /** Reordering during an exit retains the departing item at its prior drawing depth until completion. */
    @Test
    fun givenTopmostFirstStack_whenAnItemExitsDuringReorder_thenKeepsItsDrawingDepth() = runTest {
        val exit = CompletableDeferred<Unit>()
        val stack = mutableStateOf(listOf("a", "b", "c", "d"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { key -> RecordingStackAnimation(removalGate = exit.takeIf { key == "b" }) },
            stackOrder = StackOrder.TopmostFirst,
        )
        runCurrent()
        assertEquals(listOf("d", "c", "b", "a"), harness.renderedKeysInOrder())

        updateStack(stack, listOf("d", "c", "a"))
        runCurrent()

        assertEquals(listOf("a", "c", "b", "d"), harness.renderedKeysInOrder())
        exit.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "c", "d"), harness.renderedKeysInOrder())
        harness.orchestrator.dispose()
    }

    /** A topmost-last middle item keeps its drawing position while its exit remains active. */
    @Test
    fun givenTopmostLastStack_whenMiddleItemExits_thenKeepsItsDrawingDepthUntilCompletion() = runTest {
        val exit = CompletableDeferred<Unit>()
        val stack = mutableStateOf(listOf("bottom", "middle", "top"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { key -> RecordingStackAnimation(removalGate = exit.takeIf { key == "middle" }) },
        )
        runCurrent()

        updateStack(stack, listOf("bottom", "top"))
        runCurrent()

        assertEquals(listOf("bottom", "middle", "top"), harness.renderedKeysInOrder())
        exit.complete(Unit)
        runCurrent()
        assertEquals(listOf("bottom", "top"), harness.renderedKeysInOrder())
        harness.orchestrator.dispose()
    }

    /** Insertion rendering preserves the actual mount order across many stack additions. */
    @Test
    fun givenManyItemsMountInOrder_whenUsingInsertionRendering_thenKeepsTheirMountOrder() = runTest {
        val stack = mutableStateOf(listOf("item-0"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            affectedItemsPolicy = allCurrentItemsInOrder(),
            renderOrder = RenderOrderStrategy.insertionOrder(),
        )
        runCurrent()

        for (index in 1..12) {
            updateStack(stack, stack.value + "item-$index")
            runCurrent()
        }

        assertEquals((0..12).map { "item-$it" }, harness.renderedKeysInOrder())
        harness.orchestrator.dispose()
    }

    /** An exiting entry keeps its mount slot while pending; later additions append and cleanup removes only that slot. */
    @Test
    fun givenEntriesAreAddedAndRemoved_whenAnExitIsPending_thenPreservesMountHistoryUntilItFinishes() = runTest {
        val exit = CompletableDeferred<Unit>()
        val stack = mutableStateOf(listOf("a"))
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = stack,
            animationFor = { key -> RecordingStackAnimation(removalGate = exit.takeIf { key == "b" }) },
            renderOrder = RenderOrderStrategy.insertionOrder(),
        )
        runCurrent()
        updateStack(stack, listOf("a", "b"))
        runCurrent()
        updateStack(stack, listOf("a", "b", "c"))
        runCurrent()

        updateStack(stack, listOf("a", "c"))
        runCurrent()
        assertEquals(listOf("a", "b", "c"), harness.renderedKeysInOrder())

        updateStack(stack, listOf("a", "c", "d"))
        runCurrent()
        assertEquals(listOf("a", "b", "c", "d"), harness.renderedKeysInOrder())

        exit.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "c", "d"), harness.renderedKeysInOrder())
        harness.orchestrator.dispose()
    }

    /** Synchronous cancellation during disposal finishes the suspended exit and leaves no rendered child jobs. */
    @Test
    fun givenDisposeCancelsAnExitSynchronously_whenUsingUnconfinedScope_thenLeavesNoRenderedJobs() =
        runTest(kotlinx.coroutines.test.UnconfinedTestDispatcher()) {
            val exit = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            val stack = mutableStateOf(listOf("home", "detail"))
            val harness = createStackOrchestratorHarness(
                scope = backgroundScope,
                stack = stack,
                animationFor = { key ->
                    RecordingStackAnimation(
                        removalGate = exit.takeIf { key == "detail" },
                        removalCancelled = cancelled.takeIf { key == "detail" },
                    )
                },
            )
            runCurrent()

            updateStack(stack, listOf("home"))
            runCurrent()
            harness.orchestrator.dispose()
            runCurrent()

            assertTrue(cancelled.isCompleted)
            assertTrue(harness.orchestrator.itemsToRender.isEmpty())
            assertEquals(true, backgroundScope.coroutineContext[Job]?.children?.none())
        }
}

private fun allCurrentItemsInOrder(): AffectedItemsPolicy<String, String, StackTestContext> =
    AffectedItemsPolicy { stack, keys, _, _, _, _, _, _ ->
        LinkedHashSet<String>().apply { stack.forEach { add(keys.getValue(it)) } }
    }

private fun StackOrchestratorHarness.renderedKeysInOrder(): List<String> =
    orchestrator.itemsToRender.map { it.first.first }
