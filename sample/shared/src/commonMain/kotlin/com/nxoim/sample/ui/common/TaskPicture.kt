@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.nxoim.sample.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import com.nxoim.caif.shared.SharedElementEffect
import com.nxoim.caif.shared.SharedElementTransition
import com.nxoim.caif.shared.sharedElement
import com.nxoim.sample.ui.common.sharedtransition.PolygonShape

/**
 * Turns into [SpinningTaskPicture] with the same key.
 */
@Composable
internal fun SquareTaskPicture(
    modifier: Modifier = Modifier,
    sharedKey: Any? = null,
) = TaskPicture(
    size = 56.dp,
    shape = SquareShape,
    sharedKey = sharedKey,
    modifier = modifier,
)

@Composable
internal fun SpinningTaskPicture(
    modifier: Modifier = Modifier,
    sharedKey: Any? = null,
) {
    val degrees = rememberInfiniteTransition().animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 12000, easing = LinearEasing)),
    )
    val spinning = remember(degrees) {
        PolygonShape(MaterialShapes.Cookie9Sided) { degrees.value }
    }

    TaskPicture(
        size = 200.dp,
        shape = spinning,
        sharedKey = sharedKey,
        modifier = modifier,
    )
}

@Composable
private fun TaskPicture(
    size: Dp,
    shape: PolygonShape,
    sharedKey: Any?,
    modifier: Modifier,
) {
    Canvas(
        modifier
            .size(size)
            .sharedElement(sharedKey?.let { it to "picture" }, transition = SameContent) {
                this.shape = shape
                clip = true
            }
    ) {
        drawRect(Sky)
        drawCircle(
            color = Color(0xFFFFF3D6),
            radius = this.size.width * 0.13f,
            center = center + Offset(0f, this.size.height * 0.04f),
        )
        drawHill(Color(0xFF7A4A83), left = -0.35f, top = 0.55f)
        drawHill(Color(0xFF3F2C5F), left = 0.15f, top = 0.66f)
    }
}

private val Sky = Brush.verticalGradient(
    listOf(
        Color(0xFF5B4B9A),
        Color(0xFFF08A7B),
        Color(0xFFFFD79A),
    )
)

private val SameContent = SharedElementTransition(effect = SharedElementEffect.DestinationOnly)

private fun DrawScope.drawHill(color: Color, left: Float, top: Float) =
    drawOval(
        color = color,
        topLeft = Offset(size.width * left, size.height * top),
        size = Size(size.width * 1.2f, size.height),
    )

// the corners are 6 dp of the 56 dp this is shown at
private val SquareShape = PolygonShape(
    RoundedPolygon.rectangle(
        width = 1f,
        height = 1f,
        rounding = CornerRounding(radius = 6f / 56f),
        centerX = 0.5f,
        centerY = 0.5f,
    )
)
