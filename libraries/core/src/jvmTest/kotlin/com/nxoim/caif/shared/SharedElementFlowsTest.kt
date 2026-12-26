package com.nxoim.caif.shared

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.nxoim.caif.shared.TaskApp.Companion.NoteKey
import com.nxoim.caif.shared.TaskApp.Companion.PictureKey
import com.nxoim.caif.shared.TaskApp.Companion.ScreenWidth
import kotlinx.coroutines.Dispatchers
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What people do with an app, from start to end. [TaskAppRun]
 * checks every frame, so flows only check what is special
 * about them.
 */
class SharedElementFlowsTest {
    private fun inEveryNavigation(flow: TaskAppRun.() -> Unit) = Navigation.entries.forEach {
        try {
            TaskApp(it).use(test = flow)
        } catch (failure: Throwable) {
            throw AssertionError("With $it: ${failure.message}", failure)
        }
    }

    @Test
    fun aTaskIsOpenedAndClosed() = inEveryNavigation {
        settle()
        val layersOfTheList = app.layers.size

        tap(100f, 140f)
        val progress = mutableListOf<Float>()
        awaitLanding {
            progress += it.contentProgress
            if (app.isLeavingAnimated && progress.size <= 10)
                assertTrue("list" in app.composed, "The list is gone after ${progress.size} frames")
        }

        assertTrue(progress.size > 10, "It was over after ${progress.size} frames")
        assertEquals(progress.sorted(), progress)
        settle()

        tap(120f, 360f)
        awaitLanding(NoteKey)
        settle()
        app.back()
        awaitLanding(NoteKey)
        settle()

        app.back()
        awaitLanding()
        settle()
        assertEquals(layersOfTheList, app.layers.size)
    }

    @Test
    fun somebodyKeepsChangingTheirMind() = inEveryNavigation {
        // given up before there was anything to see of them
        app.open("task")
        frames(3)
        app.back()
        app.open("search")
        frames(3)
        app.back()
        frames(3)

        app.open("task")
        frames(6)
        app.back()
        frames(5)
        app.open("task")
        frames(12)
        app.back()
        app.open("search")
        frames(7)
        app.open("task")
        frames(4)
        app.back()
        frames(3)
        app.back()
        settle()
    }

    @Test
    fun aTaskIsSwipedAway() = TaskApp(Navigation.Stack, start = listOf("list", "task")).use {
        settle()

        // held, and brought back
        touch(40f, 250f)
        move(5f, steps = 20)
        fumble()
        val held = assertNotNull(flight())
        assertEquals(ScreenWidth.toFloat(), held.bounds.width)
        assertEquals(0f, held.contentProgress)
        move(-5f, steps = 14)
        frames(6)
        letGo()
        awaitLanding()
        repeat(80) {
            frame()
            assertFalse(app.isScreenHeld, "It bounces into another gesture")
            assertNull(flight(), "It takes off again by itself")
        }

        settle()

        // it is up to the slider for as long as that can be moved
        touch(40f, 190f)
        move(5f, steps = 6)
        fumble()
        assertNull(flight())
        move(5f, steps = 20)
        assertEquals(TaskApp.SliderLength, app.slider)
        assertNotNull(flight())
        move(-5f, steps = 14)
        frames(6)
        letGo()
        settle()

        // the note is back, but its screen is still leaving
        app.open("note")
        settle()
        touch(40f, 250f)
        move(12f, steps = 12)
        letGo()
        frames(4)
        touch(40f, 250f)
        move(3f, steps = 24)
        move(-3f, steps = 24)
        letGo()
        settle()

        // caught before it has arrived
        app.back()
        frames(9)
        app.open("task")
        frames(6)
        touch(40f, 250f)
        move(5f, steps = 16)
        letGo()
        settle()
        if (app.screen == "list") app.open("task")
        settle()

        // thrown away, and it keeps its speed
        touch(40f, 250f)
        move(12f, steps = 8)
        val before = task!!.left
        letGo()
        frame()
        assertTrue(task!!.left > before + 6f, "It went from $before to ${task!!.left}")
        assertFalse(app.isScreenHeld, "It isn't up to the finger anymore")
        frames(6)
        val width = assertNotNull(flight()).bounds.width
        assertTrue(width < ScreenWidth - 5f, "It still sticks to the screen, being $width wide")
        settle()
        assertEquals("list", app.screen)
    }

    @Test
    fun theAppGoesSomewhereElseWhileAScreenIsHeld() =
        TaskApp(Navigation.Stack, start = listOf("list", "search", "task")).use {
            settle()
            touch(40f, 250f)
            move(5f, steps = 14)
            app.back()
            move(5f, steps = 2)
            app.back()
            letGo()
            settle()
            assertEquals(listOf("list"), app.screens)

            app.open("search")
            settle()
            touch(40f, 250f)
            move(5f, steps = 14)
            app.open("task")
            letGo()
            settle()

            touch(40f, 250f)
            move(12f, steps = 12)
            app.isClosingRefused = true
            letGo()
            assertFalse(app.isClosingRefused, "It wasn't swiped far enough")
            settle()
            assertEquals("task", app.screen)
        }

    @Test
    fun goingBackIsPreviewed() {
        TaskApp(Navigation.PreviewedStack, start = listOf("list", "task")).use {
            settle()
            touch(40f, 250f)
            move(5f, steps = 20)
            val preview = assertNotNull(flight())
            assertTrue(preview.contentProgress in 0.1f..0.9f)
            assertTrue(preview.bounds.width < ScreenWidth)
            move(-5f, steps = 18)
            frames(6)
            letGo()
            settle()

            // further than it takes for the task to be gone
            touch(40f, 250f)
            move(12f, steps = 24)
            frames(2)
            assertEquals(Rect(20f, 104f, 220f, 184f), assertNotNull(flight()).bounds)
            letGo()
            settle()
            assertEquals("list", app.screen)
        }

        TaskApp(Navigation.SeekableTransition).use {
            settle()
            // not known yet if it is played or seeked
            app.seekTo("task", 0f)
            frames(6)
            assertEquals(Rect(20f, 104f, 220f, 184f), assertNotNull(flight()).bounds)
            for (step in 0..20) {
                app.seekTo("task", step / 25f)
                frame()
            }

            val halfway = assertNotNull(flight()).contentProgress
            assertTrue(halfway in 0.2f..0.99f)
            for (step in 19 downTo 5) {
                app.seekTo("task", step / 25f)
                frame()
            }

            app.open("task")
            settle()
        }
    }

    @Test
    fun theListIsScrolledWhileTheTaskIsLanding() = TaskApp(Navigation.PlainComposition).use {
        app.open("task")
        settle()
        val before = cardPlace
        app.back()
        frames(12)
        touch(200f, 200f)
        move(0f, 13f, steps = 3)
        // as if the list wasn't moving at all
        var distance = Float.MAX_VALUE
        while (flight() != null) {
            move(0f, 3f)
            val now = abs(task!!.top - cardPlace.top)
            assertTrue(now <= distance + 1f, "It is left behind, by $now after $distance")
            distance = now
        }

        assertTrue(cardPlace.top > before.top + 20f, "The list wasn't scrolled")
        assertTrue(app.list.canScrollBackward, "It only lands once the list stands still")
        letGo()
        settle()

        // down to where the bar covers a part of it
        touch(200f, 100f)
        move(0f, 10f, steps = 22)
        letGo()
        settle()
        assertTrue(cardPlace.bottom > TaskApp.BarTop + 30f, "It is at $cardPlace")
        app.open("task")
        settle()
        app.back()
        val bar = mutableListOf<Float>()
        awaitLanding { bar += pixels[120, 360].run { minOf(red, green, blue) } }
        val fading = bar.filter { it in 0.05f..0.95f }
        assertTrue(fading.size >= 4, "The bar was back all at once: $bar")
        assertEquals(fading.sorted(), fading)
        settle()

        // it never covers the bar
        isPlain = false
        app.card = TaskApp.Look(
            transition = SharedElementTransition(layering = SharedElementLayering.InPlace)
        )

        app.open("task")
        settle()
        app.back()
        frames(2)
        awaitLanding { assertEquals(Color.White, pixels[120, 360]) }
        settle()
    }

    /**
     * Everything there is to customize, in one place.
     */
    @Test
    fun aTaskWithALookOfItsOwn() {
        val seen = mutableListOf<SharedElementLayerScope>()
        val drawn = mutableListOf<SharedElementContents>()
        val effect = SharedElementEffect { contents ->
            drawn += contents
            contents.origin?.draw()
            clipRect(right = size.width * contents.progress) { contents.destination.draw() }
        }

        val card = TaskApp.Look(
            sizing = SharedContentSizing.Scale(ContentScale.Crop),
            slot = SharedElementSlot(followsFlightSize = true, isVisibleWhileAway = true),
            transition = SharedElementTransition(
                effect = SharedElementEffect.duplicate(SharedElementSide.Origin),
                layering = SharedElementLayering.Overlay(zIndex = 2f)
            )
        ) {
            seen += this
            assertEquals(2f, density)
            if (!isInFlight) assertEquals(1f to destination, progress to origin)
            shape = CutCornerShape(6.dp)
            clip = true
            shadowElevation = 4.dp.toPx()
            ambientShadowColor = Color.Red
            rotationZ = (velocity.y / 200f).coerceIn(-8f, 8f)
            if (isInFlight) renderEffect = BlurEffect(2f, 2f)
        }

        val transition = SharedElementTransition(
            bounds = { from, to ->
                if (from.width < to.width) tween(320, easing = LinearEasing) else spring()
            },
            layer = tween(320, easing = LinearEasing),
            content = followBounds(LinearEasing),
            effect = effect,
            layering = SharedElementLayering.Overlay(zIndex = 1f, fadesWhenLanding = false),
            movesAsOne = true
        )

        TaskApp(Navigation.Stack, transition = transition, card = card).use {
            isPlain = false
            settle()
            assertTrue(seen.none { it.isInFlight })
            seen.clear()

            app.open("task")
            var frames = 0
            awaitLanding {
                frames++
                assertNull(flight(PictureKey), "It should have stayed in its container")
            }

            assertEquals(20f, frames.toFloat(), 2f)
            val inFlight = seen.filter { it.isInFlight }
            assertEquals(inFlight.map { it.progress }.sorted(), inFlight.map { it.progress })
            assertTrue(inFlight.any { it.velocity.y != 0f })
            assertEquals(Rect(20f, 104f, 220f, 184f), inFlight.first().origin)
            assertEquals(Rect(0f, 0f, 240f, 400f), inFlight.first().destination)
            // one by its timing, the other by following the way
            for ((contents, layer) in drawn zip inFlight)
                assertEquals(layer.progress, contents.progress, 0.02f)

            settle()

            app.back()
            awaitLanding { assertTrue(app.sharedElements!!.isTransitionActive) }
            settle()
            app.open("task")
            frames(8)
            app.back()
            settle()
        }
    }

    @Test
    fun nothingIsAnimatedIfTheSystemSaysSo() {
        val noMotion = object : MotionDurationScale {
            override val scaleFactor = 0f
        }

        TaskApp(Navigation.AnimatedContent).use(Dispatchers.Unconfined + noMotion) {
            isPlain = false
            app.open("task")
            frames(4)
            assertNull(flight())
            settle()
            app.back()
            settle()
        }
    }

    /**
     * Menus are windows, which nothing flies between.
     */
    @Test
    fun aMenuShowsTheSameTask() = TaskApp(Navigation.Stack).use {
        isPlain = false
        app.isMenuOpen = true
        frames(3)
        assertNull(flight())
        settle()
        app.open("task")
        frames(5)
        assertTrue(assertNotNull(flight()).bounds.width > 200f)
        app.isMenuOpen = false
        settle()
        app.back()
        settle()
    }

    /**
     * Failures name the seed to repeat them with. `FLOW_SEED`
     * runs only that one, `FLOW_SEEDS` more of them than usual.
     */
    @Test
    fun anythingAtAnyTime() {
        val only = System.getenv("FLOW_SEED")?.toInt()
        val seeds = if (only != null) only..only
        else 0 until (System.getenv("FLOW_SEEDS")?.toInt() ?: 4)

        for (navigation in Navigation.entries) for (seed in seeds)
            RandomUse(Random(seed), navigation).start(seed)
    }

    /**
     * The picture is on two screens at once, so it can't fly.
     */
    @Test
    fun hiddenContentIsNotToldThatItIs() =
        TaskApp(Navigation.EverythingStaysComposed, isPresenceForgotten = true).use {
            isPlain = false
            app.open("task")
            settle()
            app.back()
            settle()
            assertTrue(app.warnings.single().contains("'picture'"))
        }

    /**
     * The picture and the note aren't cut off then, so they show
     * whether they are in the way.
     */
    @Test
    fun whatBelongsToATaskIsNotClippedToIt() = Navigation.entries.forEach { navigation ->
        val layering = SharedElementLayering.Overlay(isClippedToParent = false)
        TaskApp(navigation, transition = SharedElementTransition(layering = layering)).use {
            isPlain = false
            settle()
            app.open("task")
            awaitLanding(PictureKey) { assertNotNull(picture, "It is below its task") }
            settle()
            app.open("note")
            settle()

            // the note never gets back, and leaves with its task
            app.back()
            frames(3)
            app.back()
            frames(14)
            assertNotNull(flight())
            assertEquals(0, leftoversOfNote)
            settle()
        }
    }

    @Test
    fun everythingIsLeftBehindAtOnce() = inEveryNavigation {
        // a note that never gets back to its task
        app.open("task")
        settle()
        app.open("note")
        settle()
        app.back()
        frames(3)
        app.back()
        settle()

        // nothing is shared from one moment to the next
        isPlain = false
        app.open("task")
        frames(6)
        app.isTaskShared = false
        frame()
        assertEquals(Rect(0f, 0f, 240f, 400f), task)
        settle()
        app.isTaskShared = true
        settle()
        app.back()
        frames(6)
        app.isSharing = false
        settle()
        app.isSharing = true
        settle()

        // there is no card to go back to
        isTaskExpected = false
        app.open("task")
        settle()
        app.list.requestScrollToItem(10)
        settle()
        app.back()
        // time is up before there was a chance to look for one
        repeat(4) { frame(millis = 200) }
        settle()

        // nor one to come from, and then the app is closed
        app.open("task")
        frames(5)
        app.back()
        frames(3)
    }
}
