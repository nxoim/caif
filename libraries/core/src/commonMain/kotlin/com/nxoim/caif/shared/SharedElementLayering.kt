package com.nxoim.caif.shared

import androidx.compose.runtime.Immutable

/**
 * What a shared element is above and below in flight.
 */
@Immutable
sealed interface SharedElementLayering {
    /**
     * Where the destination is drawn, so whatever clips,
     * transforms or covers that also does it to the element.
     */
    data object InPlace : SharedElementLayering

    /**
     * Above everything else in the [SharedElementLayout].
     *
     * @property zIndex Equal ones are ordered by nesting,
     * and then by when they took off. 0 by default.
     * @property isClippedToParent Clips and transforms this
     * along with the shared element it is declared in, while
     * both are in flight. On by default.
     * @property fadesWhenLanding Fades what covers the
     * destination, like a floating bar, back in instead of
     * showing it at once. Doesn't notice what only covers it
     * because of an `offset`. On by default.
     */
    @Immutable
    data class Overlay(
        val zIndex: Float? = null,
        val isClippedToParent: Boolean? = null,
        val fadesWhenLanding: Boolean? = null,
    ) : SharedElementLayering
}

internal fun SharedElementLayering?.merge(other: SharedElementLayering?): SharedElementLayering? =
    if (this is SharedElementLayering.Overlay && other is SharedElementLayering.Overlay)
        SharedElementLayering.Overlay(
            zIndex = other.zIndex ?: zIndex,
            isClippedToParent = other.isClippedToParent ?: isClippedToParent,
            fadesWhenLanding = other.fadesWhenLanding ?: fadesWhenLanding,
        )
    else other ?: this
