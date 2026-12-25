package com.nxoim.caif.prefabs.stack

/**
 * For animations that can tell how close they are to a target,
 * so that whatever animates outside of them can go along.
 * Shared elements follow an item that way while a gesture
 * takes it off the stack.
 *
 * It takes choosing the value that shows best how far the
 * animation is, and what that is at a target:
 *
 * ```kotlin
 * override fun proximity(to: Context, from: Context?) =
 *     calculateProximity(scale.value, to, from ?: currentContext) {
 *         if (position is StackItemPosition.Removed) 0.6f else 1f
 *     }
 * ```
 */
interface TargetProximityCapability<in Target> {
    /**
     * From 0, at [from], to 1, at [to]. Must be backed by
     * snapshot state, which animated values are. May report
     * values beyond 0 and 1: below 0 when it went the other
     * way, and above 1 when it went past [to].
     *
     * @param from Null for the current target.
     */
    fun proximity(to: Target, from: Target? = null): Float

    /**
     * Whether a gesture moves the item itself, like a card. What
     * it shares with the one beneath then stays on it until let
     * go, and only its look follows.
     */
    val isDragged: Boolean get() = true
}

/**
 * Where [current] is between two targets, for
 * [TargetProximityCapability.proximity]. It is 0 if there is
 * no way to go, or no target yet.
 *
 * @param valueAt What [current] is at a target.
 */
inline fun <Target> calculateProximity(
    current: Float,
    to: Target,
    from: Target?,
    valueAt: Target.() -> Float
): Float {
    val start = (from ?: return 0f).valueAt()
    val way = to.valueAt() - start
    return if (way == 0f) 0f else (current - start) / way
}
