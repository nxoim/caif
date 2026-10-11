package com.nxoim.caif.prefabs.list

import androidx.compose.ui.Modifier
import com.nxoim.caif.core.ItemAnimation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CollectionSwipeAnimatorTest {
    /**
     * Gesture participants report their index distance from the chosen origin.
     * Restarting at another origin updates those distances without settling them again.
     */
    @Test
    fun gestureDistancesAreRelativeToTheOriginAndCanRestartFromANewOrigin() = runTest {
        val harness = createAnimator(listOf("a", "b", "c"), backgroundScope)
        try {
            harness.animator.onStart("b")
            assertEquals(mapOf("a" to 1, "b" to 0, "c" to 1), harness.distances())
            runCurrent()

            val settledTargets = harness.animations.mapValues { it.value.targets.size }
            harness.animator.onStart("c")

            assertEquals(mapOf("a" to 2, "b" to 1, "c" to 0), harness.distances())
            runCurrent()
            assertEquals(settledTargets, harness.animations.mapValues { it.value.targets.size })
        } finally {
            harness.animator.dispose()
        }
    }

    /**
     * Releasing one item stops its gesture tracking and settles it at its current
     * visible index, including when the visible order changed during the gesture.
     */
    @Test
    fun releasedItemLeavesGestureAndSettlesAtItsCurrentVisibleIndex() = runTest {
        val harness = createAnimator(listOf("a", "b", "c"), backgroundScope)
        try {
            harness.animator.onStart("b")
            runCurrent()
            harness.visibleKeys.reverse()

            harness.animator.releaseFromGesture("a")
            runCurrent()

            assertTrue("a" !in harness.animator.activeGestureCapabilities(GestureCapability::class))
            assertEquals(CollectionItemPosition(index = 2, previousIndex = null), harness.animations.getValue("a").targets.last())
        } finally {
            harness.animator.dispose()
        }
    }

    /**
     * Ending a gesture clears all tracking and settles the other participants
     * without requesting a new position for the item chosen to stay revealed.
     */
    @Test
    fun endingGesturePreservesChosenItemPositionAndClearsTracking() = runTest {
        val harness = createAnimator(listOf("a", "b", "c"), backgroundScope)
        try {
            harness.animator.onStart("b")
            runCurrent()
            val targetsBeforeEnd = harness.animations.mapValues { it.value.targets.size }

            harness.animator.onEnd(preservePositionForKey = "b")
            runCurrent()

            assertEquals(emptyMap(), harness.animator.activeGestureCapabilities(GestureCapability::class))
            assertEquals(targetsBeforeEnd.getValue("b"), harness.animations.getValue("b").targets.size)
            assertEquals(targetsBeforeEnd.getValue("a") + 1, harness.animations.getValue("a").targets.size)
            assertEquals(targetsBeforeEnd.getValue("c") + 1, harness.animations.getValue("c").targets.size)
        } finally {
            harness.animator.dispose()
        }
    }

    /**
     * A gesture requires unique visible keys and an origin among them.
     * Reject either violation immediately with a diagnostic explaining the requirement.
     */
    @Test
    fun startingGestureRejectsDuplicateVisibleKeysAndMissingOrigin() = runTest {
        val duplicateKeys = createAnimator(listOf("a", "b", "a"), backgroundScope)
        val missingKey = createAnimator(listOf("a", "b"), backgroundScope)
        try {
            val duplicateFailure = assertFailsWith<IllegalArgumentException> {
                duplicateKeys.animator.onStart("a")
            }
            assertTrue(duplicateFailure.message.orEmpty().contains("unique keys"))

            val missingFailure = assertFailsWith<IllegalArgumentException> {
                missingKey.animator.onStart("missing")
            }
            assertTrue(missingFailure.message.orEmpty().contains("visible key"))
        } finally {
            duplicateKeys.animator.dispose()
            missingKey.animator.dispose()
        }
    }
}

private interface GestureCapability {
    val key: String
}

private class GestureAnimation(override val key: String) :
    ItemAnimation<CollectionItemPosition>,
    GestureCapability {
    override val modifier = Modifier
    val targets = mutableListOf<CollectionItemPosition>()

    override fun reset(context: CollectionItemPosition) = Unit

    override suspend fun animateTo(target: CollectionItemPosition) {
        targets += target
    }

    override fun willBeVisible(context: CollectionItemPosition) = true

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        if (kClass.isInstance(this)) this as T else null
}

private data class CollectionSwipeHarness(
    val animator: CollectionSwipeAnimator<String, CollectionItemPosition>,
    val visibleKeys: MutableList<String>,
    val animations: MutableMap<String, GestureAnimation>,
) {
    fun distances(): Map<String, Int> =
        animator.activeGestureCapabilities(GestureCapability::class).mapValues { it.value.second }
}

private fun createAnimator(
    keys: List<String>,
    scope: kotlinx.coroutines.CoroutineScope,
): CollectionSwipeHarness {
    val visibleKeys = keys.toMutableList()
    val animations = mutableMapOf<String, GestureAnimation>()
    val animator = CollectionSwipeAnimator(
        settleableFactory = { key -> GestureAnimation(key).also { animations[key] = it } },
        contextFor = { it },
        scope = scope,
        visibleKeys = { visibleKeys },
    )
    return CollectionSwipeHarness(animator, visibleKeys, animations)
}
