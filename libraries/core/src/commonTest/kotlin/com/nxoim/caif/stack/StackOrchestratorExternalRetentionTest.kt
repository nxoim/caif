package com.nxoim.caif.stack

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StackOrchestratorExternalRetentionTest {
    /** A popped top item keeps its drawing slot until every matching external transition has ended or unregistered. */
    @Test
    fun givenPoppedTopHasMultipleExternalAnimations_whenOneRemainsRunning_thenRetainsItUntilLastUnregisters() = runTest {
        val stack = mutableStateOf(listOf("bottom", "middle", "top"))
        val harness = createStackOrchestratorHarness(backgroundScope, stack)
        runCurrent()
        val firstRunning = mutableStateOf(true)
        val secondRunning = mutableStateOf(true)
        val first = harness.orchestrator.registerExternalAnimation("top") { firstRunning.value }
        val second = harness.orchestrator.registerExternalAnimation("top") { secondRunning.value }

        Snapshot.withMutableSnapshot { stack.value = listOf("bottom", "middle") }
        runCurrent()
        assertEquals(listOf("bottom", "middle", "top"), harness.renderedKeysInOrder())

        Snapshot.withMutableSnapshot { firstRunning.value = false }
        runCurrent()
        assertEquals(listOf("bottom", "middle", "top"), harness.renderedKeysInOrder())

        Snapshot.withMutableSnapshot { second.unregister() }
        runCurrent()
        assertEquals(listOf("bottom", "middle"), harness.renderedKeysInOrder())

        first.unregister()
        harness.orchestrator.dispose()
    }
}

private fun StackOrchestratorHarness.renderedKeysInOrder(): List<String> =
    orchestrator.itemsToRender.map { it.first.first }
