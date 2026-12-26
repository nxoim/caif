package com.nxoim.caif.shared

import androidx.compose.runtime.Immutable

/**
 * What a shared element leaves behind in the layout while
 * it is somewhere else.
 *
 * @property followsFlightSize Takes the size of the flying
 * container instead of the content's own.
 * @property isVisibleWhileAway Keeps drawing the content
 * in place. By default the slot is empty, as an element only
 * exists once.
 */
@Immutable
data class SharedElementSlot(
    val followsFlightSize: Boolean = false,
    val isVisibleWhileAway: Boolean = false,
) {
    companion object {
        val Default = SharedElementSlot()
    }
}
