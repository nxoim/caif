@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.nxoim.sample.ui.common.sharedtransition

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.toPath
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Interpolatable
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon

/**
 * A [polygon] that turns into other ones when shared.
 *
 * @param polygon Has to fill a unit square, like all
 * [MaterialShapes].
 * @param degrees Turns it, and may read animated state.
 */
class PolygonShape(
    private val polygon: RoundedPolygon,
    private val degrees: () -> Float = { 0f },
) : Shape, Interpolatable {
    // morphing into itself gives a path anywhere
    private val still = Morph(polygon, polygon)

    // matching corners takes too long for every frame
    private var target: RoundedPolygon? = null
    private var morph = still

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ) = still.outlineAt(progress = 0f, degrees = degrees(), size = size)

    override fun lerp(other: Any?, t: Float): Any? {
        if (other !is PolygonShape) return null
        if (target != other.polygon) {
            morph = Morph(polygon, other.polygon)
            target = other.polygon
        }

        val morph = morph
        return object : Shape {
            override fun createOutline(
                size: Size,
                layoutDirection: LayoutDirection,
                density: Density
            ): Outline {
                val start = degrees()
                val turn = shortestTurn(start, other.degrees())
                return morph.outlineAt(t, degrees = start + turn * t, size = size)
            }
        }
    }
}

private fun Morph.outlineAt(progress: Float, degrees: Float, size: Size): Outline {
    val path = toPath(progress)
    path.transform(
        Matrix().apply {
            translate(size.width / 2f, size.height / 2f)
            rotateZ(degrees)
            scale(size.width, size.height)
            translate(-0.5f, -0.5f)
        }
    )

    return Outline.Generic(path)
}

private fun shortestTurn(from: Float, to: Float): Float {
    val turn = (to - from).mod(360f)
    return if (turn > 180f) turn - 360f else turn
}
