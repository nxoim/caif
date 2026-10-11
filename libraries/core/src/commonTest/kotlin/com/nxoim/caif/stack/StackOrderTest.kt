package com.nxoim.caif.stack

import com.nxoim.caif.prefabs.stack.StackOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StackOrderTest {
    /** The configured end defines the topmost item, and an empty snapshot has no topmost item. */
    @Test
    fun givenEitherStackOrder_whenSelectingTopmost_thenReadsTheConfiguredEnd() {
        val stack = listOf("home", "task", "note")

        assertEquals("home", StackOrder.TopmostFirst.topmostItem(stack))
        assertEquals("note", StackOrder.TopmostLast.topmostItem(stack))
        assertNull(StackOrder.TopmostFirst.topmostItem(emptyList<String>()))
    }
}
