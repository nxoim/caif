package com.nxoim.caif.decompose

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.arkivanov.decompose.Child.Created
import com.arkivanov.essenty.backhandler.BackEvent
import com.nxoim.caif.prefabs.stack.getOrCreateDispatcher
import com.nxoim.caif.prefabs.stack.rememberStackAnimatorState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DecomposeAnimationCallbacksTest {
    /**
     * The swipe/default and predictive-back callbacks receive the configuration
     * and child of the destination whose animations are being declared.
     */
    @Test
    fun callbackOverloadForwardsConfigurationAndChildToDefaultAndInputDefinitions() = runTest {
        val screen = Created("feed", "child")
        val expected = screen.configuration to screen.instance
        var defaultArguments: Pair<String, String>? = null
        var inputArguments: Pair<String, String>? = null
        val factory = decomposeStackAnimations<String, String>(
            swipe = { configuration, child ->
                defaultArguments = configuration to child
                CapabilityProbeAnimation()
            },
            predictiveBack = { configuration, child ->
                inputArguments = configuration to child
                CapabilityProbeAnimation()
            },
        )
        val stack = mutableStateOf(listOf(screen))
        val environment = StackAnimationEnvironment(
            viewportSize = Size(10f, 10f),
            layoutDirection = LayoutDirection.Ltr,
            density = Density(1f),
        )
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(backgroundScope.coroutineContext + clock)
        val composition = Composition(UnitApplier(), recomposer)
        val recomposerJob = backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        lateinit var dispatcher: PredictiveBackCapabilityDispatcher
        try {
            composition.setContent {
                val animator = rememberStackAnimatorState(
                    scope = backgroundScope,
                    stack = stack,
                    factory = factory,
                    contextFactory = stackAnimationContextFactory { environment },
                    keyFor = { it.configuration },
                )
                dispatcher = animator.getOrCreateDispatcher(::PredictiveBackCapabilityDispatcher)
            }
            runCurrent()
            assertEquals(expected, defaultArguments)

            dispatcher.onStart(0f, Offset.Zero, BackEvent.SwipeEdge.LEFT)
            assertEquals(expected, inputArguments)
        } finally {
            composition.dispose()
            recomposer.close()
            recomposerJob.cancel()
        }
    }
}

private class UnitApplier : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}
