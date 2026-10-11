package com.nxoim.caif.stack

import androidx.compose.runtime.mutableStateOf
import com.nxoim.caif.prefabs.stack.RenderOrderStrategy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StackOrchestratorValidationTest {
    /** Negative participation limits are rejected when an orchestrator is created. */
    @Test
    fun givenNegativeAffectedLimit_whenConstructed_thenRejectsItClearly() = runTest {
        val error = assertFailsWith<IllegalArgumentException> {
            createStackOrchestratorHarness(
                scope = backgroundScope,
                stack = mutableStateOf(emptyList()),
                maxAffected = -1,
            )
        }

        assertTrue(error.message.orEmpty().contains("maxAffected"))
    }

    /** A draw-order policy returning an unrelated key is rejected. */
    @Test
    fun givenRenderOrderReturnsAnUnrelatedKey_whenCycleRuns_thenRejectsTheResult() = runTest {
        val harness = createStackOrchestratorHarness(
            scope = backgroundScope,
            stack = mutableStateOf(emptyList()),
            renderOrder = RenderOrderStrategy { _, _ -> listOf("unrelated") },
        )
        runCurrent()

        val error = assertFailsWith<IllegalArgumentException> {
            harness.orchestrator.startCycle(listOf("item"))
        }

        assertTrue(error.message.orEmpty().contains("every active key exactly once"))
        harness.orchestrator.dispose()
    }
}
