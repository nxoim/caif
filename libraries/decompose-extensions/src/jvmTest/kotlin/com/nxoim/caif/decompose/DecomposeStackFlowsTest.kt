package com.nxoim.caif.decompose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.arkivanov.decompose.Child
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.value.MutableValue
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.backhandler.BackEvent
import com.nxoim.caif.shared.LocalSharedElementScope
import com.nxoim.caif.shared.SharedElementLayout
import com.nxoim.caif.shared.SharedElementScope
import com.nxoim.caif.shared.sharedElement
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Going back in every way, from a note to the list.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class DecomposeStackFlowsTest {
    private class Screens(vararg names: String) {
        val stack = MutableValue(stackOf(names.toList()))
        val names get() = stack.value.items.map { it.configuration }

        fun pop() {
            stack.value = stackOf(names.dropLast(1))
        }

        private fun stackOf(names: List<String>) = names.map { Child.Created(it, it) }
            .let { ChildStack(active = it.last(), backStack = it.dropLast(1)) }
    }

    private class App(private val scene: ImageComposeScene) {
        val screens = Screens("list", "task")
        val taskScreens = Screens("details", "note")
        val back = BackDispatcher()
        lateinit var sharedElements: SharedElementScope
        lateinit var pixels: PixelMap
        var failure: Throwable? = null
        private var millis = 0L
        private var finger = Offset.Zero

        val task get() = sharedElements.flightOf("task")

        fun frames(count: Int = 1) = repeat(count) {
            millis += 16
            pixels = scene.render(millis * 1000000L).use {
                it.toComposeImageBitmap().toPixelMap()
            }

            failure?.let { throw it }
        }

        fun settle() {
            frames(3)
            repeat(400) { if (scene.hasInvalidations()) frames() }
            assertTrue(!scene.hasInvalidations(), "It never comes to rest")
            assertNull(task)
        }

        private fun send(type: PointerEventType) {
            scene.sendPointerEvent(type, finger, timeMillis = millis, type = PointerType.Touch)
            frames()
        }

        fun touch() {
            finger = Offset(20f, 200f)
            send(PointerEventType.Press)
        }

        fun move(x: Float, steps: Int) = repeat(steps) {
            finger += Offset(x, 0f)
            send(PointerEventType.Move)
        }

        fun letGo() = send(PointerEventType.Release)

        fun preview(progress: Float) =
            BackEvent(progress, BackEvent.SwipeEdge.LEFT, 100f * progress, 200f)

        fun press(type: KeyEventType) = scene.sendKeyEvent(KeyEvent(Key.Escape, type))

        @Composable
        fun Content() = SharedElementLayout {
            sharedElements = assertNotNull(LocalSharedElementScope.current)
            Stack(screens) {
                if (it == "list") Box(Modifier.fillMaxSize().background(Color.Blue)) {
                    Box(Modifier.offset(20.dp, 100.dp).size(160.dp, 40.dp).task(Color.Yellow))
                } else Box(Modifier.fillMaxSize().task(Color.Red)) {
                    Stack(taskScreens) { name ->
                        if (name == "note") Box(Modifier.fillMaxSize().background(Color.Green))
                    }
                }
            }
        }

        @Composable
        private fun Modifier.task(color: Color) = sharedElement("task").background(color)

        @Composable
        private fun Stack(screens: Screens, content: @Composable (String) -> Unit) = DecomposeStack(
            stack = screens.stack,
            onPop = screens::pop,
            backHandler = back,
            animationFactory = remember {
                decomposeStackAnimations(
                    swipe = { _, _ -> CupertinoStackAnimation() },
                    predictiveBack = { _, _ -> MaterialStackAnimation() }
                )
            }
        ) { content(it) }

        // how much the task or its note covers in the middle
        fun widthOfTask() = (0 until pixels.width).count { pixels[it, 300].blue < 0.5f }
    }

    private fun run(test: App.() -> Unit) {
        lateinit var app: App
        val failures = CoroutineExceptionHandler { _, failure -> app.failure = failure }
        ImageComposeScene(200, 400, Density(1f), Dispatchers.Unconfined + failures).use {
            app = App(it)
            it.setContent { app.Content() }
            app.settle()
            app.test()
        }
    }

    @Test
    fun swipingBack() = run {
        touch()
        move(12f, steps = 10)
        assertNull(task, "Only the note is swiped")
        letGo()
        settle()
        assertEquals(listOf("details"), taskScreens.names)
        assertEquals(listOf("list", "task"), screens.names)

        // nothing is left in the task, so the outer stack is next
        touch()
        move(5f, steps = 20)
        val dragged = assertNotNull(task)
        assertEquals(200f, dragged.bounds.width)
        assertTrue(dragged.bounds.left in 60f..100f, "It was dragged to ${dragged.bounds}")
        assertEquals(0f, dragged.contentProgress)
        move(-5f, steps = 14)
        frames(6)
        letGo()
        settle()
        assertEquals(200, widthOfTask())
        assertEquals(listOf("list", "task"), screens.names)

        touch()
        move(12f, steps = 10)
        letGo()
        assertNotNull(task)
        settle()
        assertEquals(listOf("list"), screens.names)
        assertEquals(0, widthOfTask())

        // the last screen stays
        touch()
        move(12f, steps = 10)
        letGo()
        settle()
        assertEquals(listOf("list"), screens.names)
    }

    @Test
    fun goingBackWithTheSystem() = run {
        back.startPredictiveBack(preview(0f))
        repeat(10) { back.progressPredictiveBack(preview(it / 10f)); frames() }
        back.back()
        settle()
        assertEquals(listOf("details"), taskScreens.names)

        back.startPredictiveBack(preview(0f))
        val progress = List(10) {
            back.progressPredictiveBack(preview(it / 12f))
            frames()
            task?.contentProgress ?: 0f
        }

        assertEquals(progress.sorted(), progress)
        assertTrue(progress.last() > 0.3f, "It follows the gesture: $progress")
        back.cancelPredictiveBack()
        settle()
        assertEquals(200, widthOfTask())

        back.startPredictiveBack(preview(0f))
        repeat(6) { back.progressPredictiveBack(preview(it / 10f)); frames() }
        back.back()
        settle()
        assertEquals(listOf("list"), screens.names)
        assertEquals(0, widthOfTask())
    }

    /**
     * The preview plays too fast for the task to go along.
     */
    @Test
    fun goingBackWithAKey() = run {
        taskScreens.pop()
        settle()
        press(KeyEventType.KeyDown)
        frames(10)
        assertNull(task)
        assertTrue(widthOfTask() < 200, "There is no preview")
        press(KeyEventType.KeyUp)
        settle()
        assertEquals(listOf("list"), screens.names)
    }
}
