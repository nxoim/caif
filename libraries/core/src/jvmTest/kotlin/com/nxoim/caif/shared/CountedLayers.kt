package com.nxoim.caif.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalGraphicsContext
import kotlin.test.assertTrue

/**
 * Finds out if shared elements release what they create.
 */
internal class CountedLayers {
    private val layers = mutableSetOf<GraphicsLayer>()
    val size get() = layers.size

    /**
     * A [SharedElementLayout] that counts its layers, but not
     * those of its [content].
     */
    @Composable
    fun Layout(isEnabled: Boolean = true, content: @Composable () -> Unit) {
        val real = LocalGraphicsContext.current
        val counting = remember(real) {
            object : GraphicsContext by real {
                override fun createGraphicsLayer() = real.createGraphicsLayer().also { layers += it }
                override fun releaseGraphicsLayer(layer: GraphicsLayer) {
                    assertTrue(layers.remove(layer), "Released twice")
                    real.releaseGraphicsLayer(layer)
                }
            }
        }

        CompositionLocalProvider(LocalGraphicsContext provides counting) {
            SharedElementLayout(enabled = isEnabled) {
                CompositionLocalProvider(LocalGraphicsContext provides real, content)
            }
        }
    }
}
