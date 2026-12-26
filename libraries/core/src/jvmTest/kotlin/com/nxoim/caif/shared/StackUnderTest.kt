package com.nxoim.caif.shared

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.round
import com.nxoim.caif.core.BaseItemAnimation
import com.nxoim.caif.core.ItemAnimationFactory
import com.nxoim.caif.core.animateFloat
import com.nxoim.caif.core.animateOffset
import com.nxoim.caif.prefabs.stack.BaseCapabilityDispatcher
import com.nxoim.caif.prefabs.stack.StackAnimatorLayout
import com.nxoim.caif.prefabs.stack.StackAnimatorState
import com.nxoim.caif.prefabs.stack.StackCycleController
import com.nxoim.caif.prefabs.stack.StackItemPosition
import com.nxoim.caif.prefabs.stack.TargetProximityCapability
import com.nxoim.caif.prefabs.stack.calculateProximity
import com.nxoim.caif.prefabs.stack.getOrCreateDispatcher
import com.nxoim.caif.prefabs.stack.isTopmost
import com.nxoim.caif.prefabs.stack.rememberStackAnimatorState
import com.nxoim.caif.springs.smooth

internal interface GestureCapability {
    fun onGesture(delta: Offset, fraction: Float)
}

internal class Gesture(
    controller: StackCycleController
) : BaseCapabilityDispatcher<GestureCapability>(GestureCapability::class, controller) {
    fun start() { startCycle() }
    fun move(delta: Offset, fraction: Float) =
        forEachAffectedItemsCapability { onGesture(delta, fraction) }
    fun end() = progressCycle()
}

internal class ScreenAnimation(
    override val isDragged: Boolean
) : BaseItemAnimation<StackItemPosition>(),
    GestureCapability,
    TargetProximityCapability<StackItemPosition> {
    private val StackItemPosition.restingPull get() = if (this is StackItemPosition.Inside) 0f else 1f
    private val offset = animateOffset(spec = { smooth() }, value = { Offset.Zero })

    // bounces for longer than the screen takes to get back
    private val pull = animateFloat(
        spec = { spring(0.3f, Spring.StiffnessVeryLow) },
        value = { restingPull }
    )

    override fun proximity(
        to: StackItemPosition,
        from: StackItemPosition?
    ) = calculateProximity(pull.value, to, from ?: currentContext) { restingPull }

    override val modifier = Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            withMotionFrameOfReferencePlacement { placeable.place(offset.value.round()) }
        }
    }

    override fun onGesture(delta: Offset, fraction: Float) {
        if (currentContext?.isTopmost != true) return
        offset.value += delta
        pull.value = fraction
    }

    override fun StackItemPosition.isVisibleWhen() = isTopmost
}

internal class StackUnderTest(
    items: List<String>,
    isDragged: Boolean = true
) {
    val items = mutableStateOf(items)
    lateinit var gesture: Gesture
    lateinit var animator: StackAnimatorState<String, String, StackItemPosition>

    // of the current gesture
    var distance = 0f
    val animations = ItemAnimationFactory<String, String, StackItemPosition> { _, _ ->
        ScreenAnimation(isDragged)
    }
}

@Composable
internal fun Stack(stack: StackUnderTest, content: @Composable (String) -> Unit) {
    val animator = rememberStackAnimatorState(
        stack = stack.items as State<List<String>>,
        keyFor = { it },
        factory = stack.animations
    )

    stack.animator = animator
    stack.gesture = animator.getOrCreateDispatcher(::Gesture)
    StackAnimatorLayout(animator) { _, item -> content(item) }
}
