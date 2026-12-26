package com.nxoim.sample.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.TraversableNode.Companion.TraverseDescendantsAction
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.node.traverseDescendants
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.util.fastForEach

/**
 * For animations. Scales every [shrinkInBackground] within
 * this towards the center of this. Draws nothing itself.
 */
internal fun Modifier.shrinksContent(scale: () -> Float) =
    this then ShrinkSourceElement(scale)

/**
 * For what a screen lets its animation shrink. Whatever is
 * around it, like the screen's background, stays.
 */
internal fun Modifier.shrinkInBackground() = this then ShrinkElement

private data class ShrinkSourceElement(
    private val scale: () -> Float
) : ModifierNodeElement<ShrinkSourceNode>() {
    override fun create() = ShrinkSourceNode(scale)

    override fun update(node: ShrinkSourceNode) {
        node.scale = scale
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "shrinksContent"
        properties["scale"] = scale
    }
}

private data object ShrinkElement : ModifierNodeElement<ShrinkNode>() {
    override fun create() = ShrinkNode()

    override fun update(node: ShrinkNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "shrinkInBackground"
    }
}

private class ShrinkSourceNode(scale: () -> Float) : Modifier.Node(), TraversableNode {
    override val traverseKey get() = ShrinkSourceNode::class

    var scale by mutableStateOf(scale)

    // like isAttached, but layers can observe it
    var isActive by mutableStateOf(false)
        private set

    override fun onAttach() {
        isActive = true
        // a screen that is already there gets the animation of
        // what opens above it. can't be found while attaching
        sideEffect {
            if (isAttached) traverseDescendants(ShrinkNode::class) {
                (it as ShrinkNode).findSources()
                TraverseDescendantsAction.ContinueTraversal
            }
        }
    }

    override fun onDetach() {
        isActive = false
    }
}

private class ShrinkNode : Modifier.Node(), LayoutModifierNode, TraversableNode {
    override val traverseKey get() = ShrinkNode::class

    // several when stacks are nested, the closest one first
    private var sources by mutableStateOf(emptyList<ShrinkSourceNode>())

    // only the layer reads the scale, so nothing is remeasured
    private val shrink: GraphicsLayerScope.() -> Unit = {
        var scale = 1f
        var offset = Offset.Zero

        sources.fastForEach { source ->
            val sourceScale = if (source.isActive) source.scale() else 1f
            if (sourceScale != 1f) {
                val center = centerOf(source)
                offset = center + (offset - center) * sourceScale
                scale *= sourceScale
            }
        }

        transformOrigin = TransformOrigin(0f, 0f)
        translationX = offset.x
        translationY = offset.y
        scaleX = scale
        scaleY = scale
    }

    override fun onAttach() = findSources()

    override fun onDetach() {
        sources = emptyList()
    }

    fun findSources() {
        sources = buildList {
            traverseAncestors(ShrinkSourceNode::class) {
                add(it as ShrinkSourceNode)
                true
            }
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)

        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0, layerBlock = shrink)
        }
    }

    private fun centerOf(source: ShrinkSourceNode): Offset {
        val coordinates = source.requireLayoutCoordinates()

        return requireLayoutCoordinates().localPositionOf(
            sourceCoordinates = coordinates,
            relativeToSource = coordinates.size.center.toOffset(),
        )
    }
}
