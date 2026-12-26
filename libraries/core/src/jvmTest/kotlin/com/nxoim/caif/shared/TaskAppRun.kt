package com.nxoim.caif.shared

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.nxoim.caif.shared.TaskApp.Companion.BarTop
import com.nxoim.caif.shared.TaskApp.Companion.NoteKey
import com.nxoim.caif.shared.TaskApp.Companion.PictureKey
import com.nxoim.caif.shared.TaskApp.Companion.ScreenHeight
import com.nxoim.caif.shared.TaskApp.Companion.ScreenWidth
import com.nxoim.caif.shared.TaskApp.Companion.TaskIndex
import com.nxoim.caif.shared.TaskApp.Companion.TaskKey
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Uses a [TaskApp] like somebody would, and checks every frame.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
internal class TaskAppRun(val app: TaskApp, private val scene: ImageComposeScene) {
    lateinit var pixels: PixelMap
        private set
    private var nanos = 0L

    // effects fail silently otherwise
    var failure: Throwable? = null

    // whether the task is on some screen all the time
    var isTaskExpected = true

    // false for looks that are translucent or transformed
    var isPlain = true
    var task: Rect? = null
        private set
    private var wasFlying = false
    private var isTouched = false

    // whether everything moved, not just the task
    var hasLayoutMoved = false

    fun flight(key: Any = TaskKey) = app.sharedElements?.flightOf(key)

    fun frame(millis: Int = 16) {
        nanos += millis * 1000000L
        val previous = if (::pixels.isInitialized) pixels else null
        pixels = scene.render(nanos).use { it.toComposeImageBitmap().toPixelMap() }
        failure?.let { throw it }
        check(previous)
    }

    fun frames(count: Int) = repeat(count) { frame() }

    // calls onFrame for every frame in flight
    fun awaitLanding(key: Any = TaskKey, onFrame: (SharedElementFlight) -> Unit = {}) {
        repeat(200) { frame ->
            frame()
            val flight = flight(key)
            if (flight != null)
                onFrame(flight)
            else if (frame > 4)
                return
        }

        error("The flight never ended")
    }

    // at rest, it has to look like nothing was ever shared
    fun settle() {
        // changes are only noticed by the next frame
        frames(3)
        var frames = 0
        while (scene.hasInvalidations()) {
            frame()
            check(frames++ < 400) { "It never comes to rest" }
        }

        frame()
        assertOnlyVisibleScreensAreLeft()

        val fresh = TaskApp(
            Navigation.PlainComposition, app.screens, isSharing = false, card = app.card
        )
        fresh.noteScreens = app.noteScreens
        fresh.inset = app.inset
        fresh.direction = app.direction
        fresh.isMenuOpen = app.isMenuOpen
        fresh.list.requestScrollToItem(
            app.list.firstVisibleItemIndex, app.list.firstVisibleItemScrollOffset
        )
        fresh.use {
            frames(3)
            val differing = pixels.countDifferences(this@TaskAppRun.pixels, tolerance = 5)
            assertEquals(0, differing, "It looks different at rest")
        }
    }

    private fun assertOnlyVisibleScreensAreLeft() {
        if (app.isEverythingComposed) return
        val inTask = app.noteScreens.takeLast(if (app.screen == "task") 1 else 0)
        val visible = listOf(app.screen) + inTask
        assertEquals(visible.sorted(), app.composed.sorted(), "Something else is still composed")
    }

    private var finger = Offset.Zero
    private val time get() = nanos / 1000000L

    private fun send(
        type: PointerEventType,
        isPressed: Boolean = true,
        scroll: Offset = Offset.Zero,
        others: List<ComposeScenePointer> = emptyList()
    ) {
        val pointer = ComposeScenePointer(PointerId(0), finger, isPressed, PointerType.Touch)
        scene.sendPointerEvent(
            eventType = type,
            pointers = listOf(pointer) + others,
            buttons = PointerButtons(isPrimaryPressed = isPressed),
            scrollDelta = scroll,
            timeMillis = time
        )

        frame()
    }

    fun touch(x: Float, y: Float) {
        finger = Offset(x, y)
        isTouched = true
        send(PointerEventType.Press)
    }

    fun move(x: Float, y: Float = 0f, steps: Int = 1) = repeat(steps) {
        finger += Offset(x, y)
        send(PointerEventType.Move)
    }

    fun letGo() {
        send(PointerEventType.Release, isPressed = false)
        isTouched = false
    }

    fun tap(x: Float, y: Float) {
        touch(x, y)
        letGo()
    }

    // what trackpads send during a drag
    fun fumble() {
        send(PointerEventType.Scroll, scroll = Offset(0f, 0.05f))
        val other = Offset(150f, 150f)
        for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
            val isPressed = type == PointerEventType.Press
            send(
                type = type,
                others = listOf(
                    ComposeScenePointer(PointerId(1), other, isPressed, PointerType.Touch)
                )
            )
        }
    }

    private fun check(previous: PixelMap?) {
        val last = task
        val task = boundsOfTask()
        val flight = flight()
        val hasChanged = wasFlying != (flight != null)
        this.task = task
        wasFlying = flight != null
        if (!isTaskExpected || !app.isSharing || !isPlain) return

        // elements take off above whatever covers them
        val isCovered = app.noteScreens.size > 1 || flight(NoteKey) != null
        val isComparable = !isTouched && !isCovered && !hasLayoutMoved
        hasLayoutMoved = false
        if (hasChanged && isComparable && previous != null && last != null) {
            val differing = pixels.countDifferences(previous, tolerance = 76, within = last)
            val what = if (wasFlying) "Taking off" else "Landing"
            // edges may be off by less than a pixel
            val outlines = 4 * (last.width + last.height)
            assertTrue(differing <= outlines, "$what changes $differing pixels at once")
        }

        // it fades with the contents, unless it flies on its own
        val isPictureAlone = flight == null || flight(PictureKey) != null
        if (!isCovered && isPictureAlone && !hasOldRemains()) assertSinglePicture()

        assertNotNull(task, "The task has vanished")
        val step = if (last == null) 0f else task.farthestEdgeFrom(last)
        assertTrue(step <= LargestStep, "The task has jumped by $step from $last to $task")

        if (flight != null) {
            val seen = if (task.bottom.toInt() == BarTop) WindowAboveBar else Window
            val inset = Offset(app.inset.toFloat(), app.inset.toFloat())
            val expected = flight.bounds.translate(inset).intersect(seen)
            if (expected.width > 0f && expected.height > 0f) {
                val distance = task.farthestEdgeFrom(expected)
                // fingers and scrolling are a frame ahead of it
                assertTrue(distance <= 2 * step + 2f, "The task is at $task instead of $expected")
            }
        }

        assertOpaque(task)

        val color = averageColorOf(task)
        val lastColor = this.color.takeIf { last != null && !isCovered && !hasChanged }
        this.color = color.takeUnless { isCovered }
        val change = lastColor?.zip(color) { one, another -> abs(one - another) }?.max() ?: 0f
        // interruptions only leave what was visible the most,
        // so half of the look may go at once
        val outgoing = (flight as Flight?)?.outgoing
        val isSimplified = lastOutgoing is Outgoing.Interrupted && outgoing !== lastOutgoing
        lastOutgoing = outgoing
        val limit = if (isSimplified) 0.55f else LargestFlash
        assertTrue(change <= limit, "The color flashes, from $lastColor to $color")
    }

    private var color: List<Float>? = null
    private var lastOutgoing: Outgoing? = null

    private fun averageColorOf(task: Rect): List<Float> {
        val sums = FloatArray(3)
        var count = 0
        // the bar is supposed to shine through at some point
        for (y in task.top.toInt() until minOf(task.bottom.toInt(), BarTop) step 4)
            for (x in task.left.toInt() until task.right.toInt() step 4) {
                pixels.at(x, y) { red, green, blue ->
                    if (!isColored(red, green, blue)) return@at
                    sums[0] += red / 255f
                    sums[1] += green / 255f
                    sums[2] += blue / 255f
                    count++
                }
            }

        return sums.map { it / maxOf(count, 1) }
    }

    /**
     * Whether an interruption left content that is gone, and
     * doesn't know that something in it moved on.
     */
    private fun hasOldRemains(): Boolean {
        val outgoing = (flight() as Flight?)?.outgoing as? Outgoing.Interrupted ?: return false
        return !outgoing.outgoing.participant.isAttached
    }

    // everything but the corners, which may be round
    private fun assertOpaque(task: Rect) {
        for (y in task.top.toInt() + 2 until task.bottom.toInt() - 2)
            for (x in task.left.toInt() + 2 until task.right.toInt() - 2) {
                val isInCorner = minOf(x - task.left, task.right - x) < Corner &&
                        minOf(y - task.top, task.bottom - y) < Corner
                if (isInCorner) continue
                val sum = pixels.at(x, y) { red, green, blue -> red + green + blue }
                if (sum < 240) error("Something shines through at $x, $y: $sum of 255 in $task")
            }
    }

    private fun assertSinglePicture() {
        val bounds = picture ?: return
        var count = 0
        for (y in bounds.top.toInt() until bounds.bottom.toInt())
            for (x in bounds.left.toInt() until bounds.right.toInt())
                if (pixels.at(x, y, isPicture)) count++

        val missing = bounds.width * bounds.height - count
        assertTrue(missing <= 200f, "There is more than one picture within $bounds")
    }

    val picture get() = pixels.boundsOf(isPicture)

    // how much of the note is somewhere else than its task
    val leftoversOfNote: Int
        get() {
            val task = flight()?.bounds ?: return 0
            return (0 until ScreenHeight).sumOf { y ->
                (0 until ScreenWidth).count { x ->
                    val isNote = pixels.at(x, y) { red, green, blue ->
                        red in 100..150 && green in 100..150 && blue < 20
                    }
                    isNote && Offset(x.toFloat(), y.toFloat()) !in task.inflate(2f)
                }
            }
        }

    private fun boundsOfTask() = pixels.boundsOf(isColored)

    // where the card belongs in the list
    val cardPlace: Rect
        get() {
            val item = app.list.layoutInfo.visibleItemsInfo.first { it.index == TaskIndex }
            return Rect(20f, item.offset + 8f, 220f, item.offset + 88f)
        }

    private companion object {
        const val LargestStep = 70f
        const val LargestFlash = 0.3f

        const val Corner = 20f
        val Window = Rect(0f, 0f, ScreenWidth.toFloat(), ScreenHeight.toFloat())
        val WindowAboveBar = Rect(0f, 0f, ScreenWidth.toFloat(), BarTop.toFloat())

        // everything else is gray
        val isColored = { red: Int, green: Int, blue: Int ->
            val isGray = maxOf(red, green, blue) - minOf(red, green, blue) < 4
            red + green + blue >= 128 && !isGray
        }
        val isPicture = { red: Int, green: Int, blue: Int ->
            blue > 200 && red < 50 && green < 50
        }
    }
}

internal fun TaskApp.use(
    context: CoroutineContext = Dispatchers.Unconfined,
    test: TaskAppRun.() -> Unit
) {
    lateinit var run: TaskAppRun
    val failures = CoroutineExceptionHandler { _, failure -> run.failure = failure }
    ImageComposeScene(ScreenWidth, ScreenHeight, Density(2f), context + failures)
        .use { scene ->
            run = TaskAppRun(this, scene)
            run.isTaskExpected = false
            scene.setContent { Content() }
            run.frames(3)
            run.isTaskExpected = true
            run.test()
        }

    assertEquals(0, layers.size, "Some layers were never released")
    assertEquals(if (isPresenceForgotten) 1 else 0, warnings.size, "$warnings")
}

internal fun Rect.farthestEdgeFrom(other: Rect) = maxOf(
    maxOf(abs(left - other.left), abs(top - other.top)),
    maxOf(abs(right - other.right), abs(bottom - other.bottom))
)

private inline fun PixelMap.boundsOf(
    predicate: (red: Int, green: Int, blue: Int) -> Boolean
): Rect? {
    var left = Int.MAX_VALUE
    var top = Int.MAX_VALUE
    var right = -1
    var bottom = -1
    for (y in 0 until height) for (x in 0 until width) {
        if (!at(x, y, predicate)) continue
        left = minOf(left, x)
        top = minOf(top, y)
        right = maxOf(right, x)
        bottom = maxOf(bottom, y)
    }

    if (right < 0) return null
    return Rect(left.toFloat(), top.toFloat(), right + 1f, bottom + 1f)
}

// much faster than by Color, and there are many of them
private inline fun <T> PixelMap.at(
    x: Int,
    y: Int,
    use: (red: Int, green: Int, blue: Int) -> T
): T {
    val argb = buffer[bufferOffset + y * stride + x]
    return use(argb shr 16 and 0xff, argb shr 8 and 0xff, argb and 0xff)
}

private fun PixelMap.countDifferences(
    other: PixelMap,
    tolerance: Int,
    within: Rect = Rect(0f, 0f, width.toFloat(), height.toFloat())
): Int {
    var count = 0
    for (y in within.top.toInt() until within.bottom.toInt())
        for (x in within.left.toInt() until within.right.toInt()) {
            val difference = at(x, y) { red, green, blue ->
                other.at(x, y) { otherRed, otherGreen, otherBlue ->
                    maxOf(abs(red - otherRed), abs(green - otherGreen), abs(blue - otherBlue))
                }
            }
            if (difference > tolerance) count++
        }

    return count
}
