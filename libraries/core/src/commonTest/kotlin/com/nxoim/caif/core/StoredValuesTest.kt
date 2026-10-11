package com.nxoim.caif.core

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.nxoim.caif.core.base.mutableColorStateOf
import com.nxoim.caif.core.base.mutableDpOffsetStateOf
import com.nxoim.caif.core.base.mutableDpSizeStateOf
import com.nxoim.caif.core.base.mutableDpStateOf
import com.nxoim.caif.core.base.mutableIntOffsetStateOf
import com.nxoim.caif.core.base.mutableIntSizeStateOf
import com.nxoim.caif.core.base.mutableOffsetStateOf
import com.nxoim.caif.core.base.mutableSizeStateOf
import com.nxoim.caif.core.base.mutableVelocityStateOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredValuesTest {
    /** Positions can be stored without rounding or losing a component, including signed, large, and zero values. */
    @Test
    fun offsetWritesPreserveBothComponents() {
        val state = mutableOffsetStateOf(Offset.Zero)
        listOf(Offset(0.125f, -9.75f), Offset(1e20f, -1e20f), Offset.Zero).forEach { value ->
            state.value = value
            assertEquals(value, state.value)
        }
    }

    /** Integer coordinates remain exact even when either coordinate reaches a signed boundary. */
    @Test
    fun integerOffsetWritesPreserveBothComponentsAtBoundaries() {
        val state = mutableIntOffsetStateOf(IntOffset.Zero)
        listOf(IntOffset(13, -21), IntOffset(Int.MIN_VALUE, Int.MAX_VALUE), IntOffset.Zero).forEach { value ->
            state.value = value
            assertEquals(value, state.value)
        }
    }

    /** Layout measurements retain fractional precision in both dimensions when stored as state. */
    @Test
    fun fractionalSizeWritesPreserveBothDimensions() {
        val state = mutableSizeStateOf(Size.Zero)
        val value = Size(1.25f, 9.875f)
        state.value = value
        assertEquals(value, state.value)
    }

    /** An integer measurement near the type limit remains independent of the other dimension. */
    @Test
    fun integerSizeWritesPreserveBothDimensions() {
        val state = mutableIntSizeStateOf(IntSize.Zero)
        val value = IntSize(Int.MAX_VALUE, 27)
        state.value = value
        assertEquals(value, state.value)
    }

    /** Storing a color retains its complete encoded value, including alpha for translucent colors. */
    @Test
    fun colorWritesPreserveTheCompletePackedValue() {
        val state = mutableColorStateOf(Color.Transparent)
        listOf(Color(13, 27, 59), Color(17, 35, 91, 103)).forEach { value ->
            state.value = value
            assertEquals(value.value, state.value.value)
        }
    }

    /** Motion state retains each signed velocity component with its fractional precision. */
    @Test
    fun velocityWritesPreserveBothSignedComponents() {
        val state = mutableVelocityStateOf(Velocity.Zero)
        val value = Velocity(-12.75f, 48.125f)
        state.value = value
        assertEquals(value, state.value)
    }

    /** A signed fractional distance stays in density-independent units without rounding or conversion. */
    @Test
    fun densityIndependentDistancePreservesItsValue() {
        val state = mutableDpStateOf(0.dp)
        state.value = (-7.125f).dp
        assertEquals((-7.125f).dp, state.value)
    }

    /** A density-independent position keeps both coordinates, including their different signs and magnitudes. */
    @Test
    fun densityIndependentOffsetPreservesBothComponents() {
        val state = mutableDpOffsetStateOf(DpOffset.Zero)
        val value = DpOffset((-7.125f).dp, 31.25f.dp)
        state.value = value
        assertEquals(value, state.value)
    }

    /** Density-independent dimensions can be stored without swapping them or dropping fractional precision. */
    @Test
    fun densityIndependentSizePreservesBothDimensions() {
        val state = mutableDpSizeStateOf(DpSize.Zero)
        val value = DpSize(13.25f.dp, 99.875f.dp)
        state.value = value
        assertEquals(value, state.value)
    }

    /** An active observer sees the initial position and each separately notified change in write order. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun offsetObserversReceiveInitialAndSubsequentValuesInOrder() = runTest {
        val state = mutableOffsetStateOf(Offset(1f, 2f))
        val observed = mutableListOf<Offset>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            snapshotFlow { state.value }.collect { observed.add(it) }
        }

        state.value = Offset(3f, 4f)
        Snapshot.sendApplyNotifications()
        state.value = Offset(-5f, 6f)
        Snapshot.sendApplyNotifications()

        assertEquals(listOf(Offset(1f, 2f), Offset(3f, 4f), Offset(-5f, 6f)), observed)
    }
}
