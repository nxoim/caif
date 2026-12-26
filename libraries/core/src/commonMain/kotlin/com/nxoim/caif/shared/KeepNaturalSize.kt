package com.nxoim.caif.shared

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.findNearestAncestor
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints

/**
 * Keeps the layout of the content as if the shared element
 * around it wasn't in flight, skips to lookahead. So text doesn't
 * reflow while a [SharedContentSizing.Remeasure]d  background grows.
 */
fun Modifier.keepNaturalSize(): Modifier = this then KeepNaturalSizeElement

private data object KeepNaturalSizeElement : ModifierNodeElement<KeepNaturalSizeNode>() {
    override fun create() = KeepNaturalSizeNode()
    override fun update(node: KeepNaturalSizeNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "keepNaturalSize"
    }
}

private class KeepNaturalSizeNode : Modifier.Node(), LayoutModifierNode {
    private var naturalConstraints: Constraints? = null
    private var element: SharedElementNode? = null
        set(value) {
            if (field === value) return
            field?.let { it.naturalChildren-- }
            value?.let { it.naturalChildren++ }
            field = value
        }

    override fun onDetach() {
        element = null
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        // children are attached before their parents
        element = findNearestAncestor(SharedElementNode.TraverseKey) as? SharedElementNode
        val isRemeasuring = element?.isRemeasuring == true
        if (!isRemeasuring) naturalConstraints = constraints

        val placeable = measurable.measure(naturalConstraints ?: constraints)
        return layout(
            width = placeable.width.coerceIn(constraints.minWidth, constraints.maxWidth),
            height = placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)
        ) {
            placeable.place(0, 0)
        }
    }
}
