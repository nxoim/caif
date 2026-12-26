package com.nxoim.caif.shared

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Rect
import com.nxoim.caif.springs.springA
import kotlin.time.Duration.Companion.milliseconds

/**
 * How an element gets to a place, as declared there.
 *
 * Whatever is null comes from the closest
 * [ProvideSharedElementTransition] or [SharedElementLayout]
 * that has it.
 *
 * Springs drive everything by default, and any finite spec is
 * accepted. Interrupted flights keep their velocity, for which
 * [bounds] falls back to a spring.
 *
 * @property bounds Moves and resizes the container.
 * @property layer Drives [SharedElementLayerScope.progress],
 * and so corners and shadows. Can also [followBounds].
 * @property content Drives [SharedElementContents.progress],
 * which the [effect] follows. Can also [followBounds].
 * @property inheritsVelocity Whether the element takes off
 * with the speed it was moving at, be it from a drag, a scroll
 * or an animation. On by default.
 * @property boundsFollowGestures Whether the container
 * travels during a gesture. By default it does if the gesture
 * only previews, like predictive back, and doesn't if it drags
 * the place the element comes from.
 * @property contentFollowsGestures Whether the content
 * changes during a gesture. By default it does if the container
 * travels. The layer always follows.
 * @property effect What happens to the content on the way,
 * [SharedElementEffect.Crossfade] by default.
 * @property layering What the element is above on the way,
 * [SharedElementLayering.Overlay] by default.
 * @property movesAsOne Whether shared elements within
 * stay a part of this one on the way here, like the rows of
 * a card that turns into a screen with the same rows. They
 * still fly to and from anywhere else. Off by default.
 */
@Immutable
data class SharedElementTransition(
    val bounds: SharedBoundsSpec? = null,
    val layer: FiniteAnimationSpec<Float>? = null,
    val content: FiniteAnimationSpec<Float>? = null,
    val inheritsVelocity: Boolean? = null,
    val boundsFollowGestures: Boolean? = null,
    val contentFollowsGestures: Boolean? = null,
    val effect: SharedElementEffect? = null,
    val layering: SharedElementLayering? = null,
    val movesAsOne: Boolean? = null,
) {
    /**
     * Moves and resizes the container the same way, no
     * matter how far it has to go.
     */
    constructor(
        bounds: FiniteAnimationSpec<Rect>,
        layer: FiniteAnimationSpec<Float>? = null,
        content: FiniteAnimationSpec<Float>? = null,
        inheritsVelocity: Boolean? = null,
        boundsFollowGestures: Boolean? = null,
        contentFollowsGestures: Boolean? = null,
        effect: SharedElementEffect? = null,
        layering: SharedElementLayering? = null,
        movesAsOne: Boolean? = null,
    ) : this(
        bounds = UniformBoundsSpec(bounds),
        layer = layer,
        content = content,
        inheritsVelocity = inheritsVelocity,
        boundsFollowGestures = boundsFollowGestures,
        contentFollowsGestures = contentFollowsGestures,
        effect = effect,
        layering = layering,
        movesAsOne = movesAsOne,
    )

    /**
     * This, with everything that is set in [other] replaced.
     */
    fun merge(other: SharedElementTransition) =
        if (other == Inherited) this
        else SharedElementTransition(
            bounds = other.bounds ?: bounds,
            layer = other.layer ?: layer,
            content = other.content ?: content,
            inheritsVelocity = other.inheritsVelocity ?: inheritsVelocity,
            boundsFollowGestures = other.boundsFollowGestures ?: boundsFollowGestures,
            contentFollowsGestures = other.contentFollowsGestures ?: contentFollowsGestures,
            effect = other.effect ?: effect,
            layering = layering.merge(other.layering),
            movesAsOne = other.movesAsOne ?: movesAsOne,
        )

    companion object {
        /**
         * Leaves everything up to the surroundings.
         */
        val Inherited = SharedElementTransition()
    }
}

/**
 * Changes what elements in [content] use unless they ask
 * for something else. What [transition] leaves out still comes
 * from the surroundings.
 *
 * Unlike with a nested [SharedElementLayout], elements fly
 * in and out as usual. Only affects flights that end here.
 *
 * ```kotlin
 * ProvideSharedElementTransition(
 *     SharedElementTransition(bounds = snappy())
 * ) { Settings() }
 * ```
 */
@Composable
fun ProvideSharedElementTransition(
    transition: SharedElementTransition,
    content: @Composable () -> Unit
) = CompositionLocalProvider(
    LocalSharedElementTransition provides LocalSharedElementTransition.current.merge(transition),
    content = content
)

internal val LocalSharedElementTransition =
    compositionLocalOf { SharedElementTransition.Inherited }

/**
 * A [SharedElementTransition] with nothing left to inherit.
 *
 * @property boundsFollowGestures Null if it depends on the gesture.
 * @property contentFollowsGestures Null if it depends on
 * the bounds.
 * @property overlay Null for elements drawn in place.
 */
internal data class ResolvedTransition(
    val bounds: SharedBoundsSpec,
    val layer: FiniteAnimationSpec<Float>,
    val content: FiniteAnimationSpec<Float>,
    val inheritsVelocity: Boolean,
    val boundsFollowGestures: Boolean?,
    val contentFollowsGestures: Boolean?,
    val effect: SharedElementEffect,
    val overlay: ResolvedOverlay?,
    val movesAsOne: Boolean,
)

internal data class ResolvedOverlay(
    val zIndex: Float,
    val isClippedToParent: Boolean,
    val fadesWhenLanding: Boolean,
)

internal fun SharedElementTransition.resolve() = ResolvedTransition(
    bounds = bounds ?: DefaultBoundsSpec,
    layer = layer ?: DefaultLayerSpec,
    content = content ?: DefaultContentSpec,
    inheritsVelocity = inheritsVelocity ?: true,
    boundsFollowGestures = boundsFollowGestures,
    contentFollowsGestures = contentFollowsGestures,
    effect = effect ?: SharedElementEffect.Crossfade,
    overlay = when (layering) {
        null -> DefaultOverlay
        is SharedElementLayering.InPlace -> null
        is SharedElementLayering.Overlay -> ResolvedOverlay(
            zIndex = layering.zIndex ?: DefaultOverlay.zIndex,
            isClippedToParent = layering.isClippedToParent ?: DefaultOverlay.isClippedToParent,
            fadesWhenLanding = layering.fadesWhenLanding ?: DefaultOverlay.fadesWhenLanding,
        )
    },
    movesAsOne = movesAsOne ?: false,
)

internal val DefaultContentSpec = springA<Float>(duration = 350.milliseconds)
private val DefaultBoundsSpec = UniformBoundsSpec(DefaultBoundsSpring)
private val DefaultLayerSpec = springA<Float>(duration = 500.milliseconds)
private val DefaultOverlay =
    ResolvedOverlay(zIndex = 0f, isClippedToParent = true, fadesWhenLanding = true)
