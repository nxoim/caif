package com.nxoim.caif.selection

import androidx.compose.ui.Modifier
import com.nxoim.caif.core.AnimationDefinition
import com.nxoim.caif.core.AnimationDefinitions
import com.nxoim.caif.core.AnimationSelectionStrategy
import com.nxoim.caif.core.DeclaredItemAnimation
import com.nxoim.caif.core.ItemAnimation
import com.nxoim.caif.core.ItemAnimationFactory
import com.nxoim.caif.core.buildAnimationFactory
import com.nxoim.caif.core.fromItem
import com.nxoim.caif.core.getAndSelectCapability
import com.nxoim.caif.core.perItem
import com.nxoim.caif.prefabs.stack.ItemAnimationRegistry
import kotlinx.coroutines.test.runTest
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AnimationFactorySelectionTest {
    /**
     * An undeclared input uses the common source's default animation.
     * This fallback does not fabricate support for the missing input capability.
     */
    @Test
    fun givenUnmappedInput_whenSelectedFromCommonSource_thenUsesSourceDefaultWithoutInventingCapability() {
        val source = declared(standardFactory("source"), "source")
        val target = declared(standardFactory("target"), "target")
        val default = target.getAndSelectCapability<AnimationMarker>()

        target.select(source.definitions.forInput(UnknownInput::class), source.definitions)

        assertEquals("source:source:default", target.getAndSelectCapability<AnimationMarker>()?.id)
        assertNotSame(default, target.getAndSelectCapability<AnimationMarker>())
        assertNull(target.getAndSelectCapability<UnknownInput>())
    }

    /**
     * An input declaration must create an animation that supports that input;
     * a mismatched declaration is rejected with an actionable diagnostic.
     */
    @Test
    fun givenInputDeclarationWithoutItsCapability_whenSelected_thenFailsClearly() {
        val factory = buildAnimationFactory<String, String, String> { _, _ ->
            defaultAnimation { ProbeAnimation("default") }
            onInput<DragInput> { ProbeAnimation("missing drag capability") }
        }
        val animation = declared(factory, "item")

        val failure = assertFailsWith<IllegalArgumentException> {
            animation.select(animation.definitionFor(DragInput::class))
        }

        assertTrue(failure.message.orEmpty().contains("must provide that capability"))
    }

    /**
     * Reject ambiguous or incomplete catalogs: duplicate input declarations,
     * a missing default, and a default definition borrowed from another builder.
     */
    @Test
    fun givenInvalidDeclarations_whenFactoryCreatesItem_thenRejectsThem() {
        val duplicateInput = buildAnimationFactory<String, String, String> { _, _ ->
            defaultAnimation { ProbeAnimation("default") }
            onInput<DragInput> { DragProbe("first") }
            onInput<DragInput> { DragProbe("duplicate") }
        }
        val missingDefault = buildAnimationFactory<String, String, String> { _, _ ->
            onInput<DragInput> { DragProbe("only input") }
        }
        val foreignBuilder = com.nxoim.caif.core.AnimationDeclarations<String>()
        val foreignDefault = foreignBuilder.onInput<DragInput> { DragProbe("foreign") }
        val foreignDefinition = buildAnimationFactory<String, String, String> { _, _ ->
            defaultAnimation(foreignDefault)
        }

        assertFailsWith<IllegalArgumentException> { duplicateInput.create("item", "key") }
        assertFailsWith<IllegalArgumentException> { missingDefault.create("item", "key") }
        assertFailsWith<IllegalArgumentException> { foreignDefinition.create("item", "key") }
    }

    /**
     * Individual selection gives each item its own declared input animation
     * and its own instance, so another destination does not supply its behavior.
     */
    @Test
    fun perItemSelectionUsesEachItemsOwnDeclarations() {
        val first = declared(standardFactory("first"), "first")
        val second = declared(standardFactory("second"), "second")

        first.select(first.definitionFor(DragInput::class))
        second.select(second.definitionFor(DragInput::class))

        val firstDrag = first.getAndSelectCapability<AnimationMarker>()!!
        val secondDrag = second.getAndSelectCapability<AnimationMarker>()!!
        assertEquals("first:first:drag", firstDrag.id)
        assertEquals("second:second:drag", secondDrag.id)
        assertNotSame(firstDrag, secondDrag)
    }

    /**
     * Switching inputs within an item's own declarations preserves its earlier
     * variant for reuse when that input returns.
     */
    @Test
    fun returningToAnOwnedInputReusesTheItemsVariant() {
        val animation = declared(standardFactory("item"), "item")
        animation.select(animation.definitionFor(DragInput::class))
        val firstDrag = animation.getAndSelectCapability<AnimationMarker>()!!

        animation.select(animation.definitionFor(BackInput::class))
        animation.select(animation.definitionFor(DragInput::class))

        assertSame(firstDrag, animation.getAndSelectCapability<AnimationMarker>())
    }

    /**
     * Sharing selects the source's declarations for every participant while
     * creating separate instances, so participants do not share mutable animation state.
     */
    @Test
    fun commonSourceUsesItsDefinitionsButCreatesOneVariantPerParticipant() {
        val source = declared(standardFactory("source"), "source")
        val first = declared(standardFactory("first"), "first")
        val second = declared(standardFactory("second"), "second")
        val sourceDefinitions = source.definitions
        val sourceDrag = sourceDefinitions.forInput(DragInput::class)
        first.select(sourceDrag, sourceDefinitions)
        second.select(sourceDrag, sourceDefinitions)
        val firstSharedDrag = first.getAndSelectCapability<AnimationMarker>()!!
        val secondSharedDrag = second.getAndSelectCapability<AnimationMarker>()!!

        assertEquals("source:source:drag", firstSharedDrag.id)
        assertEquals(firstSharedDrag.id, secondSharedDrag.id)
        assertNotSame(firstSharedDrag, secondSharedDrag)
    }

    /**
     * Choosing the target top switches the participant to that destination's default.
     * Returning to the participant's own declarations restores its original instance.
     */
    @Test
    fun targetTopSourceChangesTheSharedVariantAndReturningToItReusesItsInstance() {
        val factory = standardFactory("top", selectionStrategy = fromItem { it.last() })
        val feed = declared(factory, "feed")
        val detail = declared(factory, "detail")
        val feedVariant = feed.getAndSelectCapability<AnimationMarker>()!!

        fun selectSourceFrom(targetStack: List<String>) {
            val sourceItem = requireNotNull(factory.sourceItem(null, listOf("feed"), targetStack))
            val source = when (sourceItem) {
                "feed" -> feed
                "detail" -> detail
                else -> error("Unexpected source: $sourceItem")
            }
            feed.select(source.definitions.forInput(null), source.definitions)
        }

        selectSourceFrom(listOf("feed", "detail"))
        assertEquals("top:detail:default", feed.getAndSelectCapability<AnimationMarker>()?.id)

        selectSourceFrom(listOf("feed"))

        assertSame(feedVariant, feed.getAndSelectCapability<AnimationMarker>())
    }

    /**
     * While the common source catalog stays the same, changing inputs uses its
     * declarations and returning to an earlier input reuses each participant's variant.
     */
    @Test
    fun returningToACommonSourceInputReusesEachParticipantsVariant() {
        val source = declared(standardFactory("source"), "source")
        val participants = listOf(
            declared(standardFactory("first"), "first"),
            declared(standardFactory("second"), "second"),
        )
        val sourceDefinitions = source.definitions
        val drag = sourceDefinitions.forInput(DragInput::class)
        val originals = participants.map { participant ->
            participant.select(drag, sourceDefinitions)
            participant.getAndSelectCapability<AnimationMarker>()!!
        }
        participants.forEach { participant ->
            participant.select(sourceDefinitions.forInput(BackInput::class), sourceDefinitions)
            assertEquals("source:source:back", participant.getAndSelectCapability<AnimationMarker>()?.id)
        }
        participants.forEachIndexed { index, participant ->
            participant.select(drag, sourceDefinitions)
            assertSame(originals[index], participant.getAndSelectCapability<AnimationMarker>())
        }
    }

    /**
     * Visibility comes from the selected source variant, so changing the input
     * can change whether the same participant is visible.
     */
    @Test
    fun selectedSourceDefinitionControlsVisibility() {
        val source = declared(standardFactory("source"), "source")
        val participant = declared(standardFactory("participant"), "participant")
        val sourceDefinitions = source.definitions

        participant.select(sourceDefinitions.forInput(DragInput::class), sourceDefinitions)
        assertTrue(participant.willBeVisible("context"))

        participant.select(sourceDefinitions.forInput(HiddenInput::class), sourceDefinitions)
        assertFalse(participant.willBeVisible("context"))
    }

    /**
     * Selecting a different variant exposes the new instance even when it compares
     * equal to the old one; value equality must not suppress an animation switch.
     */
    @Test
    fun givenEqualButDistinctVariants_whenSelectionChanges_thenExposesTheNewInstance() {
        val expected = EqualProbe("second")
        val firstDefinition = AnimationDefinition(create = { EqualProbe("first") })
        val secondDefinition = AnimationDefinition(create = { expected })
        val animation = DeclaredItemAnimation(
            AnimationDefinitions(inputs = emptyMap(), default = firstDefinition)
        )
        animation.select(secondDefinition)

        assertSame(expected, animation.getAndSelectCapability<EqualProbe>())
    }

    /**
     * Settling continues on the selected input instance, initialized from the
     * existing context and animated toward the requested settling context.
     */
    @Test
    fun givenSelectedInputVariant_whenItSettles_thenSelectionAndContextArePreserved() = runTest {
        val animation = declared(standardFactory("item"), "item")
        animation.reset("before input")
        animation.select(animation.definitionFor(DragInput::class))
        val drag = animation.getAndSelectCapability<DragProbe>()!!

        animation.animateTo("settled")

        assertEquals("before input", drag.resetContext)
        assertEquals("settled", drag.lastTarget)
        assertSame(drag, animation.getAndSelectCapability<DragProbe>())
    }

    /**
     * Delegating through a factory wrapper preserves input declarations for both
     * individual selection and selection borrowed from a common source.
     */
    @Test
    fun givenAnimationFactoryWrapper_whenResolvingItemAndSharedSource_thenPreservesDeclarations() {
        val built = standardFactory("wrapped")
        val wrapper = object : ItemAnimationFactory<String, String, String> by built {}
        val registry = ItemAnimationRegistry(wrapper)
        registry.beginCycle()
        val source = registry.getOrCreateDeclared("source", "source") { "initial" }
        val target = registry.getOrCreateDeclared("target", "target") { "initial" }

        target.select(target.definitionFor(DragInput::class))
        assertEquals("wrapped:target:drag", target.getAndSelectCapability<AnimationMarker>()?.id)

        target.select(source.definitionFor(DragInput::class), source.definitions)
        assertEquals("wrapped:source:drag", target.getAndSelectCapability<AnimationMarker>()?.id)
    }

    /**
     * Replacing a wrapped factory preserves the current cycle's input instance.
     * The next cycle uses the replacement declarations, with either selection strategy,
     * while retaining the participant's registered wrapper.
     */
    @Test
    fun wrappedFactoryReplacementKeepsCurrentInputAndUsesNewDeclarationsNextCycle() {
        for (shared in listOf(false, true)) {
            val strategy = if (shared) fromItem<String> { it.last() } else perItem()
            fun wrappedFactory(label: String): ItemAnimationFactory<String, String, String> {
                val built = standardFactory(label, strategy)
                return object : ItemAnimationFactory<String, String, String> by built {}
            }
            var factory = wrappedFactory("first")
            val registry = ItemAnimationRegistry.fromProvider { factory }
            val stack = listOf("item", "source")
            registry.beginCycle()
            val participant = registry.getOrCreateDeclared("item", "item") { "initial" }

            fun selectInput() {
                val sourceItem = registry.sourceItem(DragInput::class, stack, stack) ?: "item"
                val source = registry.getOrCreateDeclared(sourceItem, sourceItem) { "initial" }
                participant.select(source.definitionFor(DragInput::class), source.definitions)
            }

            selectInput()
            val firstCycleInput = participant.getAndSelectCapability<AnimationMarker>()!!
            val expectedSource = if (shared) "source" else "item"
            assertEquals("first:$expectedSource:drag", firstCycleInput.id)

            factory = wrappedFactory("second")
            registry.getOrCreateDeclared("item", "item") { "unused" }
            selectInput()
            assertSame(firstCycleInput, participant.getAndSelectCapability<AnimationMarker>())

            registry.beginCycle()
            assertSame(participant, registry.getOrCreateDeclared("item", "item") { "unused" })
            selectInput()
            val nextCycleInput = participant.getAndSelectCapability<AnimationMarker>()!!
            assertEquals("second:$expectedSource:drag", nextCycleInput.id)
            assertNotSame(firstCycleInput, nextCycleInput)
        }
    }

    /**
     * A cycle uses one captured factory even if source selection changes the provider.
     * The replacement becomes effective on the following cycle.
     */
    @Test
    fun givenPreviousItemSourceChangesFactoryProvider_whenCycleStarted_thenUsesCapturedFactory() {
        val replacement = standardFactory("replacement")
        lateinit var currentFactory: ItemAnimationFactory<String, String, String>
        val original = buildAnimationFactory<String, String, String>(
            selectionStrategy = { _, previous, _ ->
                currentFactory = replacement
                previous.lastOrNull()
            }
        ) { item, _ ->
            defaultAnimation { ProbeAnimation("captured:$item:default") }
        }
        currentFactory = original
        val registry = ItemAnimationRegistry.fromProvider { currentFactory }
        registry.beginCycle()

        val source = registry.sourceItem(null, previousStack = listOf("departing"), targetStack = listOf("target"))!!
        assertEquals("departing", source)
        val animation = registry.getOrCreateDeclared(source, source) { "context" }
        assertEquals("captured:departing:default", animation.getAndSelectCapability<AnimationMarker>()?.id)

        registry.beginCycle()
        registry.getOrCreateDeclared(source, source) { "context" }
        assertEquals("replacement:departing:default", animation.getAndSelectCapability<AnimationMarker>()?.id)
    }
}

private fun standardFactory(
    label: String,
    selectionStrategy: AnimationSelectionStrategy<String> = perItem(),
): ItemAnimationFactory<String, String, String> =
    buildAnimationFactory(selectionStrategy) { item, _ ->
        defaultAnimation { ProbeAnimation("$label:$item:default") }
        onInput<DragInput> { DragProbe("$label:$item:drag") }
        onInput<BackInput> { BackProbe("$label:$item:back") }
        onInput<HiddenInput> { HiddenProbe("$label:$item:hidden") }
    }

private fun declared(
    factory: ItemAnimationFactory<String, String, String>,
    item: String,
): DeclaredItemAnimation<String> = factory.create(item, item) as DeclaredItemAnimation<String>

private interface AnimationMarker {
    val id: String
}

private interface DragInput : AnimationMarker
private interface BackInput : AnimationMarker
private interface HiddenInput : AnimationMarker
private interface UnknownInput

private open class ProbeAnimation(
    final override val id: String,
    private val visible: Boolean = true,
) : ItemAnimation<String>, AnimationMarker {
    override val modifier = Modifier
    var resetContext: String? = null
        private set
    var lastTarget: String? = null
        private set

    override fun reset(context: String) {
        resetContext = context
    }

    override suspend fun animateTo(target: String) {
        lastTarget = target
    }

    override fun willBeVisible(context: String): Boolean = visible

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getAndSelectCapability(kClass: KClass<T>): T? =
        if (kClass.isInstance(this)) this as T else null
}

private class DragProbe(id: String) : ProbeAnimation(id), DragInput
private class BackProbe(id: String) : ProbeAnimation(id), BackInput
private class HiddenProbe(id: String) : ProbeAnimation(id, visible = false), HiddenInput

private class EqualProbe(id: String) : ProbeAnimation(id) {
    override fun equals(other: Any?): Boolean = other is EqualProbe
    override fun hashCode(): Int = 0
}
