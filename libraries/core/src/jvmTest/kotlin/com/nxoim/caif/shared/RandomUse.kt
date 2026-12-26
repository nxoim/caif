package com.nxoim.caif.shared

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/**
 * Uses a [TaskApp] with a random look, in a random way.
 */
internal class RandomUse(private val random: Random, private val navigation: Navigation) {
    // only then it is known what every frame has to look like
    private val isPlain = random.nextBoolean()
    private val log = mutableListOf<String>()

    fun start(seed: Int) {
        val app = if (isPlain)
            TaskApp(navigation, transition = randomLayering(), isEveryCardShared = false)
        else
            TaskApp(navigation, transition = randomTransition(), card = randomCard())

        try {
            app.use {
                isPlain = this@RandomUse.isPlain && navigation != Navigation.SeekableTransition

                repeat(5) {
                    repeat(random.nextInt(2, 12)) { doAnything() }
                    if (isHeld) release()
                    if (!app.isSharing) app.isSharing = true
                    log += "settle"
                    settle()
                }
            }
        } catch (failure: Throwable) {
            val history = log.takeLast(25).joinToString()
            throw AssertionError("Seed $seed after $history: ${failure.message}", failure)
        }
    }

    private var isHeld = false

    private fun TaskAppRun.doAnything() {
        when (random.nextInt(11)) {
            in 0..3 -> navigate()
            in 4..6 -> if (navigation.hasGestures) gesture() else navigate()
            7 -> moveLayout("scroll") {
                app.list.dispatchRawDelta(random.nextInt(-40, 40).toFloat())
            }

            8 -> moveLayout("move everything") { app.inset = random.nextInt(12) }
            9 -> if (!isPlain) act("restyle") { app.card = randomCard() }
            else moveLayout("mirror") {
                app.direction = LayoutDirection.entries.first { it != app.direction }
            }

            else -> if (!isPlain) act("toggle sharing") { app.isSharing = !app.isSharing }
        }

        val millis = if (isPlain) 16 else FrameTimes.random(random)
        // two things at once can't be told from a jump
        val least = if (isPlain) 1 else 0
        val count = random.nextInt(least, if (random.nextInt(4) == 0) 30 else 6)
        log += "$count x $millis ms"
        repeat(count) { frame(millis) }
    }

    private fun TaskAppRun.moveLayout(how: String, action: () -> Unit) {
        hasLayoutMoved = true
        act(how, action)
    }

    private fun act(name: String, action: () -> Unit) {
        log += name
        action()
    }

    private fun TaskAppRun.navigate() {
        val canGoBack = app.screens.size > 1 || app.noteScreens.size > 1
        when {
            canGoBack && random.nextInt(5) < 2 -> act("back") { app.back() }
            app.screen == "task" -> if (app.noteScreens.size == 1) act("note") { app.open("note") }
            random.nextInt(3) == 0 && app.screen == "list" -> act("search") { app.open("search") }
            else -> act("task") { app.open("task") }
        }
    }

    private fun TaskAppRun.gesture() = when {
        !isHeld -> act("touch") {
            touch(30f, 250f)
            isHeld = true
        }

        random.nextInt(3) == 0 -> release()
        else -> act("drag") {
            val steps = random.nextInt(1, 8)
            move(random.nextInt(-6, 16).toFloat(), steps = steps)
        }
    }

    private fun TaskAppRun.release() = act("let go") {
        letGo()
        isHeld = false
    }

    private fun <T> pick(vararg options: T) = options[random.nextInt(options.size)]

    private fun randomLayering() = SharedElementTransition(
        layering = SharedElementLayering.Overlay(fadesWhenLanding = random.nextBoolean()),
        movesAsOne = random.nextBoolean()
    )

    private fun randomTransition() = pick(
        SharedElementTransition.Inherited,
        SharedElementTransition(bounds = tween(300), content = tween(100, delayMillis = 50)),
        SharedElementTransition(bounds = snap(), layer = snap(), content = snap()),
        SharedElementTransition(bounds = tween(0), layer = snap(80), inheritsVelocity = false),
        SharedElementTransition(content = followBounds()),
        SharedElementTransition(tween(300), layer = followBounds(LinearEasing)),
    ).copy(
        boundsFollowGestures = pick(null, true, false),
        contentFollowsGestures = pick(null, true, false),
        effect = pick(
            null, SharedElementEffect.DestinationOnly, SharedElementEffect.duplicate()
        ),
        layering = pick(
            null,
            SharedElementLayering.InPlace,
            SharedElementLayering.Overlay(isClippedToParent = false, fadesWhenLanding = false)
        ),
        movesAsOne = random.nextBoolean()
    )

    private fun randomCard(): TaskApp.Look {
        val randomShape = pick(
            RectangleShape, CircleShape, RoundedCornerShape(50), CutCornerShape(6.dp)
        )
        return TaskApp.Look(
            sizing = pick(
                SharedContentSizing.Auto,
                SharedContentSizing.Remeasure,
                SharedContentSizing.Scale(ContentScale.Fit),
                SharedContentSizing.Scale(ContentScale.None)
            ),
            slot = SharedElementSlot(random.nextBoolean(), random.nextBoolean()),
            transition = SharedElementTransition(movesAsOne = pick(null, true, false))
        ) {
            shape = randomShape
            clip = isInFlight
            if (isInFlight) alpha = 0.5f
        }
    }

    private companion object {
        val FrameTimes = listOf(0, 1, 8, 16, 16, 33, 200)
    }
}
