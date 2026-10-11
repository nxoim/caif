package com.nxoim.caif.stack

import com.nxoim.caif.prefabs.stack.AffectedItemsPolicy
import com.nxoim.caif.prefabs.stack.StackOrder
import kotlin.test.Test
import kotlin.test.assertEquals

class AffectedItemsPolicyTest {
    /** A fully visible stack selects no more participants than the configured work limit. */
    @Test
    fun givenLargeVisibleStack_whenSelectingFromTop_thenStopsAtTheConfiguredLimit() {
        val stack = (0 until 2_000).map { "item-$it" }
        val keys = stack.associateWith { it }
        val contexts = stack.associateWith { Unit }
        val policy = AffectedItemsPolicy.fromTop<String, String, Unit>(StackOrder.TopmostLast)

        val affected = policy.selectAffectedItems(
            stack = stack,
            keys = keys,
            isVisible = { _, _ -> true },
            currentContexts = contexts,
            targetContexts = contexts,
            previousContexts = emptyMap(),
            maxAffected = 10,
            minAffected = 2,
        )

        assertEquals(10, affected.size)
    }
}
