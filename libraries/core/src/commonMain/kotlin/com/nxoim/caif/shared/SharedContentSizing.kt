package com.nxoim.caif.shared

import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale

/**
 * How the content of an element fills its container in flight.
 */
@Immutable
sealed interface SharedContentSizing {
    /**
     * Scales the larger content to cover the container. Stretches the
     * smaller one around whatever has [keepNaturalSize], like the
     * text in a card, or else scales it to the width of the container.
     */
    data object Auto : SharedContentSizing

    /**
     * Lays the content out once and scales the result. Best
     * for screens and images.
     */
    @Immutable
    data class Scale(
        val contentScale: ContentScale = ContentScale.FillWidth,
        val alignment: Alignment = Alignment.TopCenter,
    ) : SharedContentSizing

    /**
     * Measures the content with the size of the container
     * on every frame. Best for backgrounds, like a card. Use
     * [keepNaturalSize] for children that shouldn't reflow.
     *
     * Content that left the composition is scaled instead.
     */
    data object Remeasure : SharedContentSizing
}
