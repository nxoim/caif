package com.nxoim.sample.ui.common.sharedtransition

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Rect
import com.nxoim.caif.shared.SharedElementTransition
import com.nxoim.caif.shared.followBounds
import com.nxoim.sample.ui.theme.fastSmoothSpring
import com.nxoim.sample.ui.theme.fastSpring

val LocalSharedElementsEnabled = compositionLocalOf { true }

/**
 * The category's rows are in its card on the board, too.
 */
val CategoryTransition = SharedElementTransition(movesAsOne = true)

private val halfPixelRect = Rect(0.5f, 0.5f, 0.5f, 0.5f)

val FlowSharedElementTransition = SharedElementTransition(
    bounds = fastSpring(visibilityThreshold = halfPixelRect),
    layer = fastSmoothSpring(),
    content = followBounds(otherwise = fastSmoothSpring()),
    boundsFollowGestures = false,
)
