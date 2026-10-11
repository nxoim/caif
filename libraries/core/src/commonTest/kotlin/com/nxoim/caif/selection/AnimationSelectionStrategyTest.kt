package com.nxoim.caif.selection

import com.nxoim.caif.core.chooseStrategy
import com.nxoim.caif.core.fromItem
import com.nxoim.caif.core.perItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class AnimationSelectionStrategyTest {
    /**
     * Individual selection leaves the source unset so each participant supplies
     * its own animation declarations.
     */
    @Test
    fun perItemDoesNotChooseACommonSource() {
        assertNull(perItem<String>().sourceItem(String::class, listOf("old"), listOf("new")))
    }

    /**
     * The target-based selector reads the target snapshot and yields no source
     * for an empty target, even if the previous stack still contains items.
     */
    @Test
    fun fromItemSelectsOnlyFromTheTargetSnapshot() {
        val previous = listOf("departing")
        val target = listOf("base", "destination")
        val strategy = fromItem<String> { it.last() }

        assertSame(target.last(), strategy.sourceItem(String::class, previous, target))
        assertNull(strategy.sourceItem(String::class, previous, emptyList()))
    }

    /**
     * Consumers can choose a strategy from the input and both stack snapshots.
     * Each source lookup invokes that choice once and delegates to its result.
     */
    @Test
    fun chooseStrategyReceivesBothSnapshotsAndDelegatesForTheInput() {
        val previous = listOf("base", "departing")
        val target = listOf("base")
        var choices = 0
        val strategy = chooseStrategy<String> { input, previousSnapshot, targetSnapshot ->
            choices++
            assertSame(previous, previousSnapshot)
            assertSame(target, targetSnapshot)
            if (input == String::class) fromItem { it.first() } else perItem()
        }

        assertEquals("base", strategy.sourceItem(String::class, previous, target))
        assertEquals(1, choices)

        assertNull(strategy.sourceItem(Int::class, previous, target))
        assertEquals(2, choices)
    }
}
