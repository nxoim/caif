package com.nxoim.caif.stack

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import com.nxoim.caif.prefabs.stack.ExternalAnimationRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalAnimationRegistryTest {
    /** A key becomes idle only after all of its running registrations finish or unregister; other keys do not block it. */
    @Test
    fun givenSeveralRegistrations_whenWaitingForAKey_thenWaitsOnlyForItsRunningAnimations() = runTest {
        val registry = ExternalAnimationRegistry<String>()
        val firstRunning = mutableStateOf(true)
        val secondRunning = mutableStateOf(true)
        val unrelatedRunning = mutableStateOf(true)
        val first = registry.register("item") { firstRunning.value }
        val second = registry.register("item") { secondRunning.value }
        val unrelated = registry.register("other") { unrelatedRunning.value }
        val idle = async { registry.awaitIdle("item") }
        runCurrent()
        assertFalse(idle.isCompleted)

        Snapshot.withMutableSnapshot { firstRunning.value = false }
        runCurrent()
        assertFalse(idle.isCompleted)

        Snapshot.withMutableSnapshot { second.unregister() }
        runCurrent()
        idle.await()

        assertTrue(idle.isCompleted)
        first.unregister()
        unrelated.unregister()
    }
}
