package com.nxoim.caif.stack

import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import com.nxoim.caif.core.ItemAnimation
import com.nxoim.caif.prefabs.stack.AffectedItemsPolicy
import com.nxoim.caif.prefabs.stack.ContextResolver
import com.nxoim.caif.prefabs.stack.ItemAnimationRegistry
import com.nxoim.caif.prefabs.stack.RenderOrderStrategy
import com.nxoim.caif.prefabs.stack.StackOrchestrator
import com.nxoim.caif.prefabs.stack.StackOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlin.reflect.KClass

internal sealed interface StackTestContext {
    data class Visible(val item: String) : StackTestContext
    data object Removed : StackTestContext
}

internal class RecordingStackAnimation(
    private val removalGate: CompletableDeferred<Unit>? = null,
    private val removalFailure: Throwable? = null,
    private val removalCancelled: CompletableDeferred<Unit>? = null,
    private val isShown: (String) -> Boolean = { true },
) : ItemAnimation<StackTestContext> {
    override val modifier = Modifier
    val targets = mutableListOf<StackTestContext>()

    override fun reset(context: StackTestContext) = Unit

    override suspend fun animateTo(target: StackTestContext) {
        targets += target
        if (target != StackTestContext.Removed) return

        removalFailure?.let { throw it }
        removalGate?.let { gate ->
            try {
                gate.await()
            } catch (cancellation: CancellationException) {
                removalCancelled?.complete(Unit)
                throw cancellation
            }
        }
    }

    override fun willBeVisible(context: StackTestContext) =
        context is StackTestContext.Visible && isShown(context.item)

    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? = null
}

internal data class StackOrchestratorHarness(
    val orchestrator: StackOrchestrator<String, String, StackTestContext, Unit>,
    val animations: MutableMap<String, RecordingStackAnimation>,
    val registry: ItemAnimationRegistry<String, String, StackTestContext>,
)

internal fun createStackOrchestratorHarness(
    scope: CoroutineScope,
    stack: State<List<String>>,
    animationFor: (String) -> RecordingStackAnimation = { RecordingStackAnimation() },
    maxAffected: Int = Int.MAX_VALUE,
    stackOrder: StackOrder = StackOrder.TopmostLast,
    affectedItemsPolicy: AffectedItemsPolicy<String, String, StackTestContext>? = null,
    renderOrder: RenderOrderStrategy<String>? = null,
): StackOrchestratorHarness {
    val animations = linkedMapOf<String, RecordingStackAnimation>()
    val registry = ItemAnimationRegistry<String, String, StackTestContext> { _, key ->
        animationFor(key).also { animations[key] = it }
    }
    val resolver = object : ContextResolver<String, String, StackTestContext, Unit> {
        override fun keyFor(itemType: String) = itemType

        override fun buildContexts(
            stack: List<String>,
            previousStack: List<String>?,
            treatNewEnteringAsPreparing: Boolean,
            recalculateEnteringToMoving: Boolean,
            previousContexts: Map<String, StackTestContext>?
        ): Map<String, Pair<StackTestContext, Unit>> {
            val items = LinkedHashSet<String>().apply {
                previousStack?.forEach(::add)
                stack.forEach(::add)
            }
            return items.associateWith { item ->
                (if (item in stack) StackTestContext.Visible(item) else StackTestContext.Removed) to Unit
            }
        }
    }
    val orchestrator = StackOrchestrator(
        scope = scope,
        stack = stack,
        stackOrder = stackOrder,
        registry = registry,
        resolver = resolver,
        affectedItemsPolicy = affectedItemsPolicy ?: AffectedItemsPolicy.fromTop(stackOrder),
        maxAffected = maxAffected,
        renderOrder = renderOrder ?: RenderOrderStrategy.byStackIndex(stackOrder),
    )
    return StackOrchestratorHarness(orchestrator, animations, registry)
}

internal fun updateStack(stack: androidx.compose.runtime.MutableState<List<String>>, items: List<String>) {
    Snapshot.withMutableSnapshot { stack.value = items }
}
