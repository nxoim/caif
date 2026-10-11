package com.nxoim.caif.stack

import com.nxoim.caif.prefabs.stack.AppearanceIntention
import com.nxoim.caif.prefabs.stack.ContextFactory
import com.nxoim.caif.prefabs.stack.ContextResolver
import com.nxoim.caif.prefabs.stack.StackCreationContext
import com.nxoim.caif.prefabs.stack.defaultStackContextResolver
import com.nxoim.caif.prefabs.stack.indexOf
import com.nxoim.caif.prefabs.stack.previousIndexOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StackContextResolverTest {
    /** Without a prior stack, current lookup works, missing current items return -1, and prior indices remain absent. */
    @Test
    fun givenNoPreviousSnapshot_whenResolving_thenPreviousIndicesAreNullAndAbsentItemsHaveNoIndex() {
        val resolver = contextResolver<String, String> { it }
        val contexts = resolver.buildContexts(
            stack = listOf("home", "task"),
            previousStack = null,
            treatNewEnteringAsPreparing = false,
            recalculateEnteringToMoving = false,
        )
        val task = contexts.getValue("task").first

        assertEquals(1, task.indexOf("task"))
        assertNull(task.previousIndexOf("task"))
        assertEquals(-1, task.indexOf("missing"))
        assertNull(task.previousIndexOf("missing"))
    }

    /** Retained, entering, and removed items receive intentions and indices from both snapshots. */
    @Test
    fun givenRetainedAddedAndRemovedItems_whenResolving_thenUsesBothSnapshotIndices() {
        val resolver = contextResolver<String, String> { it }
        val contexts = resolver.buildContexts(
            stack = listOf("home", "profile"),
            previousStack = listOf("home", "task"),
            treatNewEnteringAsPreparing = true,
            recalculateEnteringToMoving = false,
        )
        val home = contexts.getValue("home").first
        val profile = contexts.getValue("profile").first
        val task = contexts.getValue("task").first

        assertEquals(AppearanceIntention.Movement, home.intention)
        assertEquals(0, home.indexOf("home"))
        assertEquals(0, home.previousIndexOf("home"))
        assertEquals(AppearanceIntention.Entrance, profile.intention)
        assertEquals(1, profile.indexOf("profile"))
        assertNull(profile.previousIndexOf("profile"))
        assertEquals(AppearanceIntention.Removal, task.intention)
        assertEquals(-1, task.indexOf("task"))
        assertEquals(1, task.previousIndexOf("task"))
    }

    /** Direct resolution of equal items uses the first matching position in each snapshot. */
    @Test
    fun givenEqualItems_whenResolvingDirectly_thenIndexLookupUsesTheFirstMatch() {
        data class GroupedItem(val group: String, val id: String) {
            override fun equals(other: Any?) = other is GroupedItem && group == other.group
            override fun hashCode() = group.hashCode()
        }
        val first = GroupedItem("same", "first")
        val second = GroupedItem("same", "second")
        val resolver = contextResolver<GroupedItem, String> { it.id }
        val contexts = resolver.buildContexts(
            stack = listOf(first, second),
            previousStack = listOf(first, second),
            treatNewEnteringAsPreparing = false,
            recalculateEnteringToMoving = false,
        )
        val secondContext = contexts.getValue("second").second

        assertEquals(0, secondContext.indexOf(second))
        assertEquals(0, secondContext.previousIndexOf(second))
    }

    /** Nullable stack entries can be located in both current and previous snapshots. */
    @Test
    fun givenNullableItems_whenResolving_thenLooksUpTheNullItemPosition() {
        val resolver = contextResolver<String?, String> { it ?: "<null>" }
        val contexts = resolver.buildContexts(
            stack = listOf("before", null, "after"),
            previousStack = listOf("before", null),
            treatNewEnteringAsPreparing = false,
            recalculateEnteringToMoving = false,
        )
        val nullContext = contexts.getValue("<null>").second

        assertEquals(1, nullContext.indexOf(null))
        assertEquals(1, nullContext.previousIndexOf(null))
    }

    /** A copied context reads its replacement snapshots without changing lookup behavior on the original context. */
    @Test
    fun givenCopiedCreationContext_whenSnapshotChanges_thenEachContextUsesItsOwnSnapshot() {
        val resolver = contextResolver<String, String> { it }
        val original = resolver.buildContexts(
            stack = listOf("home", "task"),
            previousStack = null,
            treatNewEnteringAsPreparing = false,
            recalculateEnteringToMoving = false,
        ).getValue("task").second
        val copied = original.copy(
            stackSnapshot = listOf("task", "home"),
            previousSnapshot = listOf("home", "task"),
        )

        assertEquals(1, original.indexOf("task"))
        assertNull(original.previousIndexOf("task"))
        assertEquals(0, copied.indexOf("task"))
        assertEquals(1, copied.previousIndexOf("task"))
        assertEquals(1, original.indexOf("task"))
        assertNull(original.previousIndexOf("task"))
    }

    private fun <ItemType, Key : Any> contextResolver(
        keyFor: (ItemType) -> Key,
    ): ContextResolver<ItemType, Key, StackCreationContext<ItemType>, StackCreationContext<ItemType>> =
        defaultStackContextResolver(
            contextFactory = ContextFactory<ItemType, StackCreationContext<ItemType>, StackCreationContext<ItemType>> { _ ->
                this
            },
            keyFor = keyFor,
        )
}
