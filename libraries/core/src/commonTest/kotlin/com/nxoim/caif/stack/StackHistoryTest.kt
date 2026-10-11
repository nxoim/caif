package com.nxoim.caif.stack

import com.nxoim.caif.prefabs.stack.ContextHistory
import com.nxoim.caif.prefabs.stack.ContextResolver
import com.nxoim.caif.prefabs.stack.StackHistory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StackHistoryTest {
    private data class Item(val id: String, val title: String)

    /** A push replaces the current ordered snapshot and preserves the prior one for transition resolution. */
    @Test
    fun givenSuccessiveStacks_whenPushed_thenPreservesOrderedCurrentAndPreviousSnapshots() {
        val history = StackHistory<Item, String> { it.id }
        val first = listOf(Item("home", "Home"), Item("task", "Task"))
        val second = listOf(Item("home", "Home"), Item("note", "Note"))

        history.push(first)
        history.push(second)

        assertEquals(first, history.previous)
        assertEquals(second, history.current)
        assertEquals(listOf("home", "note"), history.currentKeysInOrder)
    }

    /** Item associations and key membership reflect the supplied key function and current snapshot. */
    @Test
    fun givenItems_whenPushed_thenAssociatesEachItemWithItsDerivedKey() {
        val history = StackHistory<Item, String> { it.id }
        val home = Item("home", "Home")
        val task = Item("task", "Task")

        history.push(listOf(home, task))

        assertEquals(mapOf(home to "home", task to "task"), history.currentKeyMap)
        assertEquals(setOf("home", "task"), history.currentKeys)
    }

    /** Equal entries cannot coexist because context resolution addresses items through an equality-based map. */
    @Test
    fun givenDuplicateItems_whenPushed_thenRejectsTheSnapshot() {
        val history = StackHistory<Item, String> { it.id }
        val home = Item("home", "Home")

        assertFailsWith<IllegalArgumentException> {
            history.push(listOf(home, home.copy()))
        }
    }

    /** Distinct entries in one snapshot must have unique keys, with collisions reported to the caller. */
    @Test
    fun givenDifferentItemsWithTheSameKey_whenPushed_thenExplainsKeysMustBeUnique() {
        val history = StackHistory<Item, String> { it.id }

        val error = assertFailsWith<IllegalArgumentException> {
            history.push(listOf(Item("same", "First"), Item("same", "Second")))
        }

        assertTrue(error.message.orEmpty().contains("uniquely"))
    }

    /** Equal entries are rejected even when a key function gives them distinct keys. */
    @Test
    fun givenEqualItemsWithDifferentKeys_whenPushed_thenExplainsEqualItemsCannotBeRepresented() {
        class EqualItem(val id: String) {
            override fun equals(other: Any?) = other is EqualItem
            override fun hashCode() = 0
        }
        val history = StackHistory<EqualItem, String> { it.id }

        val error = assertFailsWith<IllegalArgumentException> {
            history.push(listOf(EqualItem("first"), EqualItem("second")))
        }

        assertTrue(error.message.orEmpty().contains("equal items"))
    }

    /** A later resolution can update selected values while retaining unresolved entries without mutating the prior snapshot. */
    @Test
    fun givenNewContextResolution_whenPreservingUnresolvedEntries_thenKeepsPriorSnapshotUnchanged() {
        val resolver = object : ContextResolver<String, String, Int, Unit> {
            override fun keyFor(itemType: String) = itemType

            override fun buildContexts(
                stack: List<String>,
                previousStack: List<String>?,
                treatNewEnteringAsPreparing: Boolean,
                recalculateEnteringToMoving: Boolean,
                previousContexts: Map<String, Int>?
            ): Map<String, Pair<Int, Unit>> = error("This test pushes resolved contexts directly")
        }
        val history = ContextHistory(resolver)

        history.pushResolved(mapOf("home" to (1 to Unit), "task" to (2 to Unit)))
        val firstSnapshot = history.current
        history.pushResolved(
            mapOf("task" to (20 to Unit), "note" to (30 to Unit)),
            preserveUnresolvedContexts = true,
        )

        assertEquals(mapOf("home" to 1, "task" to 20, "note" to 30), history.current)
        assertEquals(mapOf("home" to 1, "task" to 2), history.previous)
        assertEquals(mapOf("home" to 1, "task" to 2), firstSnapshot)
    }
}
