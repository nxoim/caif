package com.nxoim.sample.ui

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.backhandler.BackDispatcher
import com.arkivanov.essenty.backhandler.BackEvent
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.lifecycle.resume
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Runnable
import java.util.concurrent.LinkedBlockingQueue
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SampleFlowTest {
    private class RunningApp : AutoCloseable {
        val back = BackDispatcher()
        val component = FlowComponent(
            DefaultComponentContext(LifecycleRegistry().also { it.resume() }, backHandler = back),
            FakeFlowDependencies()
        )
        val screens get() = component.stack.value.items.size
        private var failure: Throwable? = null
        private val failures = CoroutineExceptionHandler { _, e -> failure = e }

        // loads in the background, but shows on one thread
        private val tasks = LinkedBlockingQueue<Runnable>()
        private val mainThread = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = tasks.put(block)
        }
        private val scene = ImageComposeScene(
            width = 700,
            height = 1100,
            density = Density(1.5f),
            coroutineContext = mainThread + failures
        )
        private var millis = 0L
        private var finger = Offset.Zero

        init {
            scene.setContent { App(component) }
        }

        fun frame(): PixelMap {
            millis += 16
            generateSequence(tasks::poll).forEach(Runnable::run)
            val image = scene.render(millis * 1000000L)
            failure?.let { throw it }
            return image.toComposeImageBitmap().toPixelMap().also { image.close() }
        }

        fun frames(count: Int) = repeat(count) { frame() }

        private fun send(type: PointerEventType, position: Offset) {
            finger = position
            scene.sendPointerEvent(type, position, timeMillis = millis, type = PointerType.Touch)
            frame()
        }

        fun touch() = send(PointerEventType.Press, Offset(60f, 500f))

        fun move(by: Offset, steps: Int) =
            repeat(steps) { send(PointerEventType.Move, finger + by / steps.toFloat()) }

        fun letGo() = send(PointerEventType.Release, finger)

        fun preview(progress: Float) =
            BackEvent(progress, BackEvent.SwipeEdge.LEFT, 20f + 300f * progress, 500f)

        override fun close() = scene.close()
    }

    /**
     * After a tour, the app has to look like a fresh one.
     */
    @Test
    fun aTourOfTheApp() = RunningApp().use { app ->
        val navigation = app.component.navigation
        app.frames(60)
        navigation.openCategory("inbox")
        app.frames(100)

        // neither far nor fast enough
        app.touch()
        app.move(by = Offset(100f, 0f), steps = 20)
        app.move(by = Offset(-60f, 0f), steps = 12)
        app.frames(6)
        var last = app.frame()
        app.letGo()
        val steps = List(40) {
            val frame = app.frame()
            frame.shiftFrom(last).also { last = frame }
        }

        assertTrue(steps.sum() < -15, "It wasn't moved in the first place: $steps")
        assertTrue(steps.min() >= -8, "It jumps back: $steps")
        assertEquals(2, app.screens)

        app.touch()
        app.move(by = Offset(320f, 90f), steps = 16)
        app.letGo()
        assertEquals(1, app.screens)
        app.frames(100)

        navigation.openTask("task-3")
        app.frames(100)
        app.back.startPredictiveBack(app.preview(0f))
        repeat(12) { step ->
            app.back.progressPredictiveBack(app.preview(step / 14f))
            app.frame()
        }

        app.back.cancelPredictiveBack()
        app.frames(100)
        assertEquals(2, app.screens)
        app.back.startPredictiveBack(app.preview(0.5f))
        app.frame()
        app.back.back()
        app.frames(5)
        assertEquals(1, app.screens)

        // before it is back
        navigation.openTask("task-3")
        app.frames(5)
        navigation.navigateBack()

        RunningApp().use { fresh ->
            // loading takes real time
            val isSame = (0 until 100).any {
                Thread.sleep(50)
                app.frames(5)
                fresh.frames(5)
                app.frame().isSameAs(fresh.frame())
            }

            assertTrue(isSame, "The board looks different from a new one")
        }
    }

    // how far the screen moved right
    private fun PixelMap.shiftFrom(other: PixelMap) = (-40..40).minBy { shift ->
        var difference = 0f
        for (y in 200 until height step 7) for (x in 100 until width - 100 step 3)
            difference += abs(this[x + shift, y].green - other[x, y].green)

        difference
    }

    private fun PixelMap.isSameAs(other: PixelMap) = (0 until height).all { y ->
        (0 until width).all { x -> this[x, y] == other[x, y] }
    }
}
