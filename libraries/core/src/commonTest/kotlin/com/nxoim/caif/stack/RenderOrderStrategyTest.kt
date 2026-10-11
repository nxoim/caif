package com.nxoim.caif.stack

import com.nxoim.caif.prefabs.stack.RenderOrderStrategy
import com.nxoim.caif.prefabs.stack.StackOrder
import kotlin.test.Test
import kotlin.test.assertEquals

class RenderOrderStrategyTest {
    /** Topmost-first snapshots still render from the back of the stack toward the front. */
    @Test
    fun givenTopmostFirstStack_whenOrdered_thenRendersTheReversedStack() {
        val order = RenderOrderStrategy.byStackIndex<String>(StackOrder.TopmostFirst)

        assertEquals(
            listOf("bottom", "middle", "top"),
            order.order(setOf("top", "middle", "bottom"), listOf("top", "middle", "bottom")),
        )
    }

    /** The default and explicit topmost-last settings order only active items from bottom to top. */
    @Test
    fun givenTopmostLastStack_whenUsingDefaultOrExplicitOrder_thenRendersBottomToTop() {
        val active = setOf("bottom", "top")
        val stack = listOf("bottom", "middle", "top")
        val expected = listOf("bottom", "top")

        assertEquals(expected, RenderOrderStrategy.byStackIndex<String>().order(active, stack))
        assertEquals(
            expected,
            RenderOrderStrategy.byStackIndex<String>(StackOrder.TopmostLast).order(active, stack),
        )
    }

    /** An exiting key omitted from the target stack remains after ordered in-stack items while it is active. */
    @Test
    fun givenActiveKeyOutsideStackOrder_whenOrdered_thenAppendsTheExitingKey() {
        val order = RenderOrderStrategy.byStackIndex<String>(StackOrder.TopmostLast)

        assertEquals(
            listOf("bottom", "top", "exiting"),
            order.order(
                activeKeys = linkedSetOf("exiting", "top", "bottom"),
                stackOrderKeys = listOf("bottom", "middle", "top"),
            ),
        )
    }

    /** Filtering inactive keys does not disturb back-to-front order for topmost-first stacks. */
    @Test
    fun givenTopmostFirstStackWithSubsetActive_whenOrdered_thenReversesOnlyActiveKeys() {
        val order = RenderOrderStrategy.byStackIndex<String>(StackOrder.TopmostFirst)

        assertEquals(
            listOf("bottom", "top"),
            order.order(setOf("bottom", "top"), listOf("top", "middle", "bottom")),
        )
    }

    /** The insertion strategy preserves the iteration order supplied by its caller. */
    @Test
    fun givenInsertionOrder_whenOrdered_thenPreservesTheActiveKeyIterationOrder() {
        val active = linkedSetOf("third", "first", "second")

        assertEquals(active.toList(), RenderOrderStrategy.insertionOrder<String>().order(active, emptyList()))
    }
}
