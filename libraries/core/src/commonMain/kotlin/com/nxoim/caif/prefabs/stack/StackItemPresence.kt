package com.nxoim.caif.prefabs.stack

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.util.fastFirstOrNull
import com.nxoim.caif.core.getAndSelectCapability
import com.nxoim.caif.shared.SharedElementPresence

/**
 * Whether a stack item is where its stack is heading: the
 * topmost one, or the one beneath while a gesture dismisses
 * that. See [TargetProximityCapability].
 *
 * Follows the stack itself, not a Compose transition.
 */
internal class StackItemPresence<Key : Any, Context>(
    private val animator: StackAnimatorState<*, Key, Context>,
    private val key: Key,
) : SharedElementPresence {
    // proximities change every frame, but not what they mean
    private val state by derivedStateOf {
        val keys = animator.targetStackKeys
        val topmost = animator.stackOrder.itemAtDepth(keys, 0)
        val beneath = animator.stackOrder.itemAtDepth(keys, 1)
        // there has to be something to uncover
        val isBeneathRendered = beneath?.findAnimation() != null
        val exit = if (isBeneathRendered) topmost?.findExit() else null

        when (key) {
            topmost -> if (exit == null) State.Destination else State.Other
            beneath -> if (exit == null) State.Other else State.Uncovered(exit)
            else -> State.Other
        }
    }

    private val exitAbove get() = (state as? State.Uncovered)?.by

    override val isDestination get() = state != State.Other
    override val seekFraction get() = exitAbove?.proximity
    override val isOriginDragged get() = exitAbove?.isDragged == true

    override fun retainWhile(isRunning: () -> Boolean): AutoCloseable =
        AutoCloseable(animator.registerExternalAnimation(key, isRunning)::unregister)

    private fun Key.findAnimation() = animator.itemsToRender
        .fastFirstOrNull { (keyAndItem, _) -> keyAndItem.first == this }
        ?.second

    private fun Key.findExit(): Exit<*>? {
        val target = animator.heldItemsExit ?: return null
        return findAnimation()
            ?.getAndSelectCapability<TargetProximityCapability<Context>>()
            ?.let { Exit(it, target) }
            ?.takeIf { it.proximity > 0f }
    }

    private data class Exit<Context>(
        private val capability: TargetProximityCapability<Context>,
        private val target: Context
    ) {
        // springs and fingers can go past it, but there is nothing
        // to uncover beyond that
        val proximity get() = capability.proximity(to = target).coerceIn(0f, 1f)
        val isDragged get() = capability.isDragged
    }

    private sealed interface State {
        data object Destination : State
        data class Uncovered(val by: Exit<*>) : State
        data object Other : State
    }
}
