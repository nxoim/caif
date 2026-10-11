package com.nxoim.caif.decompose

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import com.arkivanov.decompose.Child.Created
import com.arkivanov.essenty.backhandler.BackEvent
import com.nxoim.caif.core.ItemAnimation
import com.nxoim.caif.core.getAndSelectCapability
import com.nxoim.caif.prefabs.stack.ItemAnimationRegistry
import com.nxoim.caif.prefabs.stack.RenderOrderStrategy
import com.nxoim.caif.prefabs.stack.StackOrchestrator
import com.nxoim.caif.prefabs.stack.defaultStackContextResolver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
class DecomposeAnimationSelectionTest {
    /**
     * Both declaration styles select the arriving top on push and the departing
     * top on a strict-prefix pop, including a pop to empty. Replacement and other
     * shrinks use the target top; an unchanged stack keeps its current top.
     */
    @Test
    fun defaultSelectionUsesDepartingTopOnlyForStrictPrefixPopsInBothOverloads() {
        val feed = entry("feed")
        val detail = entry("detail")
        val profile = entry("profile")
        val factories = listOf(
            decomposeStackAnimations<TestConfiguration, TestChild>(),
            decomposeStackAnimations<TestConfiguration, TestChild> { _, _ -> },
        )

        factories.forEach { factory ->
            assertSame(detail, factory.sourceItem(null, listOf(feed), listOf(feed, detail)))
            assertSame(detail, factory.sourceItem(null, listOf(feed, detail), listOf(feed)))
            assertSame(profile, factory.sourceItem(null, listOf(feed, detail), listOf(feed, profile)))
            assertSame(profile, factory.sourceItem(null, listOf(feed, detail), listOf(profile)))
            assertSame(detail, factory.sourceItem(null, listOf(feed, detail), listOf(feed, detail)))
            assertSame(detail, factory.sourceItem(null, listOf(feed, detail), emptyList()))
        }
    }

    /**
     * Consumers can explicitly choose the target top as the animation source
     * on pop, overriding the default departing-destination selection.
     */
    @Test
    fun explicitTopmostStrategyRemainsAvailableForPopSelection() {
        val feed = entry("feed")
        val detail = entry("detail")
        val factory = decomposeStackAnimations<TestConfiguration, TestChild>(
            selectionStrategy = fromTopmost(),
        ) { _, _ -> }

        assertSame(feed, factory.sourceItem(null, listOf(feed, detail), listOf(feed)))
    }

    /**
     * The swipe/default and predictive-back callbacks receive the configuration
     * and child of the destination whose animations are being declared.
     */
    @Test
    fun callbackOverloadForwardsConfigurationAndChildToDefaultAndInputDefinitions() = runTest {
        val screen = entry("feed")
        val expected = screen.configuration to screen.instance
        var defaultArguments: Pair<TestConfiguration, TestChild>? = null
        var inputArguments: Pair<TestConfiguration, TestChild>? = null
        val factory = decomposeStackAnimations<TestConfiguration, TestChild>(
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
        val orchestrator = StackOrchestrator(
            scope = backgroundScope,
            stack = stack,
            registry = ItemAnimationRegistry(factory),
            resolver = defaultStackContextResolver(
                contextFactory = stackAnimationContextFactory<Created<TestConfiguration, TestChild>> { environment },
                keyFor = { it.configuration },
            ),
            maxAffected = Int.MAX_VALUE,
            renderOrder = RenderOrderStrategy.insertionOrder(),
        )

        runCurrent()
        assertEquals(expected, defaultArguments)

        orchestrator.startCycle(PredictiveBackCapability::class)
        assertEquals(expected, inputArguments)
    }

    /**
     * The declaration block receives each destination's own configuration and
     * child, allowing its animation catalog to depend on that destination.
     */
    @Test
    fun declarationOverloadDelegatesEachCreatedConfigurationAndChild() {
        val entries = listOf("feed", "detail", "profile").map(::entry)
        val declarations = mutableSetOf<Pair<TestConfiguration, TestChild>>()
        val factory = decomposeStackAnimations<TestConfiguration, TestChild> { configuration, child ->
            declarations += configuration to child
            defaultAnimation { CapabilityProbeAnimation() }
        }

        entries.forEach { factory.create(it, it.configuration) }

        assertEquals(entries.map { it.configuration to it.instance }.toSet(), declarations)
    }

    /**
     * A child's declared default takes precedence; a child without a default
     * inherits the supplied fallback animation.
     */
    @Test
    fun childDefaultOverridesFallbackAndUndeclaredChildUsesFallback() {
        val feed = entry("feed")
        val detail = entry("detail")
        val factory = decomposeStackAnimations<TestConfiguration, TestChild>(
            fallback = {
                defaultAnimation {
                    TaggedProbeAnimation("fallback")
                }
            },
        ) { _, child ->
            if (child == TestChild("feed")) {
                defaultAnimation {
                    TaggedProbeAnimation("feed")
                }
            }
        }

        val feedAnimation = factory.create(feed, feed.configuration)
        val detailAnimation = factory.create(detail, detail.configuration)

        assertEquals("feed", feedAnimation.getAndSelectCapability<TaggedProbeAnimation>()?.tag)
        assertEquals("fallback", detailAnimation.getAndSelectCapability<TaggedProbeAnimation>()?.tag)
    }
}

private class TaggedProbeAnimation(val tag: String) : ItemAnimation<StackAnimationContext> {
    override val modifier = Modifier
    override fun reset(context: StackAnimationContext) = Unit
    override suspend fun animateTo(target: StackAnimationContext) = Unit
    override fun willBeVisible(context: StackAnimationContext) = true

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        if (kClass.isInstance(this)) this as T else null
}

private fun entry(name: String) = Created(TestConfiguration(name), TestChild(name))

private data class TestConfiguration(val name: String)
private data class TestChild(val name: String)

private class CapabilityProbeAnimation :
    ItemAnimation<StackAnimationContext>,
    SwipeCapability,
    PredictiveBackCapability {

    override val modifier = Modifier
    override fun reset(context: StackAnimationContext) = Unit
    override suspend fun animateTo(target: StackAnimationContext) = Unit
    override fun willBeVisible(context: StackAnimationContext) = true

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        when (kClass) {
            SwipeCapability::class, PredictiveBackCapability::class -> this as T
            else -> null
        }

    context(density: Density)
    override fun onSwipeUpdate(delta: Offset) = Unit

    context(density: Density)
    override fun onSwipeEnd(velocity: Velocity) = Unit

    override fun onStart(progress: Float, touchPosition: Offset, swipeEdge: BackEvent.SwipeEdge) = Unit
    override fun onProgress(progress: Float, touchPosition: Offset, swipeEdge: BackEvent.SwipeEdge) = Unit
    override fun onEnd() = Unit
}
