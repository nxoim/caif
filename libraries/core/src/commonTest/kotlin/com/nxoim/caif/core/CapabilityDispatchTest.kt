package com.nxoim.caif.core

import com.nxoim.caif.prefabs.stack.BaseCapabilityDispatcher
import com.nxoim.caif.prefabs.stack.StackCycleController
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalAtomicApi::class)
class CapabilityDispatchTest {
    /** During an active input cycle, each available affected capability receives one update; missing capabilities are skipped. */
    @Test
    fun activeCycleDispatchesToEveryAvailableAffectedCapability() {
        val invoked = mutableListOf<Int>()
        val controller = CycleController(mapOf(
            "first" to UpdateCapability { invoked.add(1) },
            "absent" to null,
            "second" to UpdateCapability { invoked.add(2) }
        ))
        val dispatcher = Dispatcher(controller)
        dispatcher.onStart()

        dispatcher.onUpdate()

        assertEquals(mapOf(1 to 1, 2 to 1), invoked.groupingBy { it }.eachCount())
    }

    /** An old dispatcher cannot deliver further updates after its controller declares the cycle inactive. */
    @Test
    fun staleCycleDispatchDoesNotInvokeCapabilities() {
        var calls = 0
        val controller = CycleController(mapOf("item" to UpdateCapability { calls++ }))
        val dispatcher = Dispatcher(controller)
        dispatcher.onStart()
        controller.active = false

        dispatcher.onUpdate()

        assertEquals(0, calls)
    }

    /** Finishing an input cycle releases the dispatcher's cycle identity and its retained participant references. */
    @Test
    fun progressingClearsTheDispatcherCycleAndAffectedItems() {
        val controller = CycleController(mapOf("item" to UpdateCapability {}))
        val dispatcher = Dispatcher(controller)
        dispatcher.onStart()

        dispatcher.onEnd()

        val state = dispatcher.state.load()
        assertNull(state.cycleId)
        assertTrue(state.affectedItems.isEmpty())
    }

    private fun interface UpdateCapability { fun update() }

    private class Dispatcher(controller: StackCycleController) :
        BaseCapabilityDispatcher<UpdateCapability>(UpdateCapability::class, controller) {
        fun onStart() = startCycle()
        fun onUpdate() = forEachAffectedItemsCapability { update() }
        fun onEnd() = progressCycle()
    }

    private class CycleController(private val capabilities: Map<Any, UpdateCapability?>) : StackCycleController {
        var active = true
        override val currentCycleId = 1L

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> startCycle(kClass: KClass<T>) = capabilities as Map<Any, T?>
        override fun isCycleActive(id: Long) = active
        override fun progressCycle() = Unit
    }
}
