package com.nxoim.caif.stack

import com.nxoim.caif.prefabs.stack.StackOrder
import com.nxoim.caif.prefabs.stack.StackTransitionRetentionPolicy
import kotlin.test.Test
import kotlin.test.assertEquals

class StackTransitionRetentionPolicyTest {
    /** Default and explicit stack directions retain the topmost item and its adjacent neighbor. */
    @Test
    fun givenEitherOrder_whenRetainingAdjacentItems_thenKeepsTopmostAndNeighbor() {
        val topmostLast = listOf("bottom", "middle", "top")
        val topmostFirst = listOf("top", "middle", "bottom")
        val expected = setOf("top", "middle")

        assertEquals(expected, StackTransitionRetentionPolicy.adjacent<String>().retainedKeys(topmostLast, null))
        assertEquals(
            expected,
            StackTransitionRetentionPolicy.adjacent<String>(StackOrder.TopmostLast).retainedKeys(topmostLast, null),
        )
        assertEquals(
            expected,
            StackTransitionRetentionPolicy.adjacent<String>(StackOrder.TopmostFirst).retainedKeys(topmostFirst, null),
        )
    }

    /** A departing transition source outside the target stack remains retained with the adjacent items. */
    @Test
    fun givenRemovedTransitionSource_whenRetainingAdjacentItems_thenKeepsTheSourceToo() {
        val policy = StackTransitionRetentionPolicy.adjacent<String>(StackOrder.TopmostLast)

        assertEquals(
            setOf("bottom", "middle", "top"),
            policy.retainedKeys(listOf("bottom", "middle"), transitionSource = "top"),
        )
    }
}
