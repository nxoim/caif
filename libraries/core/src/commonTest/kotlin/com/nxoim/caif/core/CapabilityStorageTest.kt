package com.nxoim.caif.core

import androidx.compose.ui.Modifier
import com.nxoim.caif.utils.typeMap
import com.nxoim.caif.utils.typeSetMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CapabilityStorageTest {
    /** Consumers can retrieve several capabilities of one type without mixing in other types; absent types are empty. */
    @Test
    fun multipleCapabilitiesAreRetrievedUnderTheirOwnTypes() {
        val store = typeSetMap()
        val first = Capability(1)
        val second = Capability(2)
        val other = OtherCapability()
        store.put(first)
        store.put(second)
        store.put(other)

        assertEquals(setOf(first, second), store.get<Capability>().toSet())
        assertSame(other, store.get<OtherCapability>().single())
        assertTrue(store.get<UnsupportedCapability>().isEmpty())
    }

    /** Removing one capability preserves its peers, and the result distinguishes removal from an already absent entry. */
    @Test
    fun removalAffectsOnlyTheSpecifiedCapability() {
        val store = typeSetMap()
        val removed = Capability(1)
        val retained = Capability(2)
        store.put(removed)
        store.put(retained)

        assertTrue(store.remove(removed))
        assertFalse(store.remove(removed))
        assertEquals(setOf(retained), store.get<Capability>().toSet())
    }

    /** Consumers visiting the store receive every type-and-instance pair exactly once, without an ordering requirement. */
    @Test
    fun iterationVisitsEveryStoredTypeAndInstancePair() {
        val store = typeSetMap()
        val first = Capability(1)
        val second = Capability(2)
        val other = OtherCapability()
        store.put(first)
        store.put(second)
        store.put(other)
        val visited = mutableListOf<Pair<Any, Any>>()

        store.forEachEntry { type, instance -> visited.add(type to instance) }

        assertEquals(
            setOf(Capability::class to first, Capability::class to second, OtherCapability::class to other),
            visited.toSet()
        )
        assertEquals(3, visited.size)
    }

    /** Repeated registration of the same or an equal capability does not produce duplicate entries. */
    @Test
    fun repeatedAndEqualCapabilitiesProduceOneEntry() {
        val store = typeSetMap()
        val capability = Capability(1)
        store.put(capability)
        store.put(capability)
        store.put(Capability(1))

        assertEquals(listOf(capability), store.get<Capability>().toList())
    }

    /** Type-based lookup preserves registered instance identity and returns null for an unsupported type. */
    @Test
    fun typeLookupReturnsTheOriginalInstance() {
        val store = typeMap()
        val first = Capability(1)
        val other = OtherCapability()
        store.put(first)
        store.put(other)

        assertSame(first, store.get<Capability>())
        assertSame(other, store.get<OtherCapability>())
        assertNull(store.get<UnsupportedCapability>())
    }

    /** Membership, entry count, and empty-state reporting stay consistent as registered types are removed and cleared. */
    @Test
    fun membershipAndSizeFollowAddingRemovingAndClearingTypes() {
        val store = typeMap()
        store.put(Capability(1))
        store.put(OtherCapability())
        assertTrue(store.contains<Capability>())
        assertEquals(2, store.size)
        assertTrue(store.isNotEmpty())

        store.remove<Capability>()
        assertFalse(store.contains<Capability>())
        assertEquals(1, store.size)

        store.clear()
        assertFalse(store.contains<OtherCapability>())
        assertEquals(0, store.size)
        assertTrue(store.isEmpty())
    }

    /** Lazy registration creates a capability once and reuses it without evaluating later replacement suppliers. */
    @Test
    fun getOrPutRetainsTheFirstInstanceAndCallsTheSupplierOnce() {
        val store = typeMap()
        var calls = 0
        val first = store.getOrPut { calls++; Capability(1) }
        val second = store.getOrPut { calls++; Capability(2) }

        assertSame(first, second)
        assertEquals(1, calls)
    }

    /** An animation is its own capability provider for each interface it implements, with no match for unsupported types. */
    @Test
    fun animationExposesItsDirectCapabilitiesAndNoUnsupportedCapability() {
        val animation = CapableAnimation()

        assertSame(animation, animation.getAndSelectCapability<AnimationCapability>())
        assertSame(animation, animation.getAndSelectCapability<OtherAnimationCapability>())
        assertNull(animation.getAndSelectCapability<UnsupportedCapability>())
    }

    /** A parent that lacks a requested capability makes its registered child's original implementation available. */
    @Test
    fun compositeAnimationForwardsAChildCapability() {
        val child = CapableAnimation()
        val parent = ParentAnimation(child)

        assertSame(child, parent.getAndSelectCapability<AnimationCapability>())
    }

    private data class Capability(val id: Int)
    private class OtherCapability
    private class UnsupportedCapability
    private interface AnimationCapability
    private interface OtherAnimationCapability

    private class CapableAnimation : BaseItemAnimation<Unit>(), AnimationCapability, OtherAnimationCapability {
        override val modifier = Modifier
    }

    private class ParentAnimation(child: ItemAnimation<Unit>) : BaseItemAnimation<Unit>() {
        override val modifier = Modifier
        init { registerChild(child) }
    }
}
