package com.nxoim.caif.core

import kotlin.reflect.KClass

/**
 * Returns a common source from either snapshot, or null for
 * independent item selection. Input cycles without a stack
 * change receive the same stack as both snapshots. The source
 * must have a cycle context, including a removal context when
 * departing.
 */
fun interface AnimationSelectionStrategy<Item : Any> {
    fun sourceItem(
        inputCapability: KClass<*>?,
        previousStack: List<Item>,
        targetStack: List<Item>
    ): Item?
}

private val PerItemSelection = AnimationSelectionStrategy<Any> { _, _, _ -> null }

@Suppress("UNCHECKED_CAST")
fun <Item : Any> perItem(): AnimationSelectionStrategy<Item> =
    PerItemSelection as AnimationSelectionStrategy<Item>

/**
 * Selects from the target stack. Empty target stacks have no
 * common source.
 */
fun <Item : Any> fromItem(select: (List<Item>) -> Item): AnimationSelectionStrategy<Item> =
    AnimationSelectionStrategy { _, _, snapshot ->
        if (snapshot.isEmpty()) null else select(snapshot)
    }

/**
 * Chooses and delegates once at each cycle's existing selection point.
 */
fun <Item : Any> chooseStrategy(
    choose: (KClass<*>?, List<Item>, List<Item>) -> AnimationSelectionStrategy<Item>,
): AnimationSelectionStrategy<Item> = AnimationSelectionStrategy { input, previous, target ->
    choose(input, previous, target).sourceItem(input, previous, target)
}
