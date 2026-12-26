package com.nxoim.caif.prefabs.stack

/**
 *  Identifies which end of a logical stack snapshot contains
 *  its topmost item.
 */
enum class StackOrder {
    TopmostFirst,
    TopmostLast;

    internal fun <Item> topmostItem(stack: List<Item>): Item? = when (this) {
        TopmostFirst -> stack.firstOrNull()
        TopmostLast -> stack.lastOrNull()
    }

    internal fun <Item> itemAtDepth(stack: List<Item>, depth: Int): Item? =
        stack.getOrNull(depthFromTop(depth, stack.lastIndex))

    // works both ways, so this is also the index at a depth
    internal fun depthFromTop(index: Int, lastIndex: Int): Int = when (this) {
        TopmostFirst -> index
        TopmostLast -> lastIndex - index
    }
}
