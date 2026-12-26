package com.nxoim.caif.shared

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.ExperimentalTransitionApi
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.zIndex
import com.nxoim.caif.prefabs.stack.heldItemsExit
import com.nxoim.caif.swipeable.SwipeConstraint
import com.nxoim.caif.swipeable.swipeable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The ways of getting from one screen to another.
 */
internal enum class Navigation {
    // swiping moves the screen
    Stack,

    // swiping only previews going back, like predictive back
    PreviewedStack,
    AnimatedContent,
    AnimatedVisibility,
    SeekableTransition,
    PlainComposition,
    EverythingStaysComposed;

    val hasGestures get() = this == Stack || this == PreviewedStack
}

/**
 * A list of tasks below a bar, a search that finds one of them,
 * and the task itself, which has a picture and a note.
 *
 * The channels of the task's colors add up to 1, also while
 * blended, unless something shines through. The rest is gray.
 */
internal class TaskApp(
    private val navigation: Navigation,
    start: List<String> = listOf("list"),
    isSharing: Boolean = true,
    private val transition: SharedElementTransition = SharedElementTransition.Inherited,
    card: Look = Look(),
    private val isEveryCardShared: Boolean = true,
    val isPresenceForgotten: Boolean = false
) {
    // how the card in the list is shared
    class Look(
        val sizing: SharedContentSizing = SharedContentSizing.Auto,
        val slot: SharedElementSlot = SharedElementSlot.Default,
        val transition: SharedElementTransition = SharedElementTransition.Inherited,
        val layer: SharedElementLayerScope.() -> Unit = {
            shape = RoundedCornerShape(8.dp)
            clip = true
        }
    )

    private val outer = StackUnderTest(start, isDragged = navigation == Navigation.Stack)
    private val inner = StackUnderTest(listOf("details"))
    val layers = CountedLayers()
    val list = LazyListState(firstVisibleItemIndex = TaskIndex - 1)
    var sharedElements: SharedElementScope? = null
        private set
    val warnings = mutableListOf<String>()

    var screens by outer.items
    var noteScreens by inner.items
    val screen get() = screens.last()
    var isSharing by mutableStateOf(isSharing)
    var isTaskShared by mutableStateOf(true)
    var card by mutableStateOf(card)
    var direction by mutableStateOf(LayoutDirection.Ltr)

    // a window of its own, which shows the task as well
    var isMenuOpen by mutableStateOf(false)

    val isScreenHeld get() = outer.animator.heldItemsExit != null

    // puts a screen back after it was swiped away
    var isClosingRefused = false

    // what there is, no matter whether it is visible
    val composed = mutableListOf<String>()
    val isEverythingComposed get() = navigation == Navigation.EverythingStaysComposed

    // whether screens stay while something leaves them
    val isLeavingAnimated get() = navigation != Navigation.PlainComposition && !isEverythingComposed

    // moves everything, like a window that is resized
    var inset by mutableStateOf(0)

    private lateinit var seekable: SeekableTransitionState<String>
    private lateinit var seekableScope: CoroutineScope

    fun open(screen: String) {
        if (screen in screens || screen in noteScreens) return
        if (screen == "note") noteScreens += screen else screens += screen
        if (navigation == Navigation.SeekableTransition && screen != "note") animateTo(screen)
    }

    fun back() {
        if (noteScreens.size > 1) {
            noteScreens = noteScreens.dropLast(1)
        } else {
            screens = screens.dropLast(1)
            if (navigation == Navigation.SeekableTransition) animateTo(screen)
        }
    }

    fun animateTo(screen: String) {
        seekableScope.launch { seekable.animateTo(screen) }
    }

    fun seekTo(screen: String, fraction: Float) {
        seekableScope.launch { seekable.seekTo(fraction, screen) }
    }

    @Composable
    fun Content() = Box(
        Modifier.fillMaxSize().background(Color.Black).offset { IntOffset(inset, inset) }
    ) {
        layers.Layout(isSharing) {
            sharedElements = LocalSharedElementScope.current
            (sharedElements as SharedElementScopeImpl?)?.warn = { warnings += it }
            ProvideSharedElementTransition(transition) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) { Screens() }
            }
            if (isMenuOpen) Popup {
                Box(Modifier.size(20.dp).sharedElement(TaskKey).background(MenuColor))
            }
        }
    }

    @OptIn(ExperimentalTransitionApi::class)
    @Composable
    private fun Screens() = when (navigation) {
        Navigation.Stack, Navigation.PreviewedStack -> SwipeableStack(outer) { Screen(it) }
        Navigation.PlainComposition -> key(screen) { Screen(screen) }
        Navigation.EverythingStaysComposed -> AllScreens.forEach {
            val isShown = it == screen
            // what is hidden would catch every touch otherwise
            Box(Modifier.zIndex(if (isShown) 1f else 0f).alpha(if (isShown) 1f else 0f)) {
                Screen(it, isShown)
            }
        }

        Navigation.AnimatedContent -> AnimatedContent(
            targetState = screen,
            transitionSpec = { noTransition() }
        ) { ProvideSharedElementPresence { Screen(it) } }

        Navigation.AnimatedVisibility -> AllScreens.forEach {
            AnimatedVisibility(
                visible = screen == it,
                enter = EnterTransition.None,
                exit = ExitTransition.None
            ) {
                ProvideSharedElementPresence { Screen(it) }
            }
        }

        Navigation.SeekableTransition -> {
            seekable = remember { SeekableTransitionState(screen) }
            seekableScope = rememberCoroutineScope()
            rememberTransition(seekable).AnimatedContent(
                transitionSpec = { noTransition() }
            ) { ProvideSharedElementPresence { Screen(it) } }
        }
    }

    @Composable
    private fun SwipeableStack(stack: StackUnderTest, content: @Composable (String) -> Unit) {
        val swipe = Modifier.swipeable(
            // a different one would end a swipe that is going on
            detectionConstraint = remember { SwipeConstraint.end(LayoutDirection.Ltr) },
            willProcess = { stack.items.value.size > 1 },
            onStart = { stack.gesture.start(); stack.distance = 0f },
            onProgress = { delta, _, _ ->
                stack.distance += delta.x
                stack.gesture.move(delta, stack.distance / ScreenWidth)
            },
            onConfirm = { _, _ ->
                val before = stack.items.value
                if (before.size > 1) stack.items.value = before.dropLast(1)
                stack.gesture.end()
                if (isClosingRefused) {
                    stack.items.value = before
                    isClosingRefused = false
                }
            },
            onCancel = { stack.gesture.end() }
        )

        Box(swipe.fillMaxSize()) { Stack(stack, content) }
    }

    @Composable
    private fun Screen(name: String, isShown: Boolean = true) = Box(Modifier.fillMaxSize()) {
        Count(name)
        when (name) {
            "list" -> List(isShown)
            "search" -> Box(
                Modifier
                    .offset(30.dp, 90.dp)
                    .size(80.dp, 70.dp)
                    .sharedElement(TaskKey, isShown) { shape = RoundedCornerShape(2.dp) }
                    .background(Color(0.6f, 0.4f, 0f))
            )

            "task" -> Box(
                Modifier
                    .sharedElement(TaskKey.takeIf { isTaskShared }, isShown)
                    .fillMaxSize()
                    .background(Color.Green)
            ) {
                val presence = rememberSharedElementPresence(isShown || isPresenceForgotten)
                ProvideSharedElementPresence(presence) { SwipeableStack(inner) { TaskContent(it) } }
            }
        }
    }

    @Composable
    private fun Count(name: String) = DisposableEffect(Unit) {
        composed += name
        onDispose { composed -= name }
    }

    @Composable
    private fun BoxScope.List(isShown: Boolean) {
        LazyColumn(Modifier.fillMaxSize(), list) {
            items(20) { index ->
                val isTask = index == TaskIndex
                Box(
                    Modifier
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .height(40.dp)
                        .sharedElement(
                            key = if (isTask) TaskKey else index.takeIf { isEveryCardShared },
                            visible = isShown,
                            sizing = card.sizing,
                            slot = card.slot,
                            transition = card.transition,
                            layer = card.layer
                        )
                        .clickable(null, indication = null) { open("task") }
                        .background(if (isTask) Color.Red else Color(0xFF202020))
                ) {
                    if (isTask) Picture(20.dp, Modifier.padding(4.dp), isShown)
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(30.dp)
                .background(Color.White)
        )
    }

    @Composable
    private fun TaskContent(name: String) = when (name) {
        "details" -> Box(Modifier.fillMaxSize()) {
            Count(name)
            Box(Modifier.offset(0.dp, 85.dp).fillMaxWidth().height(20.dp).slider())
            Picture(60.dp, Modifier.align(Alignment.TopCenter).padding(top = 20.dp))
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(10.dp)
                    .size(80.dp, 30.dp)
                    .sharedElement(NoteKey)
                    .clickable(null, indication = null) { open("note") }
                    .background(NoteColor)
            ) {
                Box(Modifier.keepNaturalSize().size(30.dp, 20.dp).background(Color(0.2f, 0.8f, 0f)))
            }
        }

        else -> Box(Modifier.sharedElement(NoteKey).fillMaxSize().background(NoteColor)) {
            Count(name)
        }
    }

    @Composable
    private fun Picture(size: Dp, modifier: Modifier, isShown: Boolean = true) =
        Box(modifier.size(size).sharedElement(PictureKey, isShown).background(Color.Blue))

    // how far the slider was moved, up to SliderLength
    var slider = 0f
        private set

    // only claims movement while there is a way to slide
    private fun Modifier.slider() = pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent().changes.forEach {
                val delta = it.position - it.previousPosition
                val isMoved = it.pressed && it.previousPressed && delta != Offset.Zero
                if (isMoved && slider < SliderLength) {
                    slider += delta.x
                    it.consume()
                }
            }
        }
    }

    companion object {
        const val TaskKey = "task"
        const val PictureKey = "picture"
        const val NoteKey = "note"

        // in pixels, with a density of 2
        const val ScreenWidth = 240
        const val ScreenHeight = 400

        const val BarTop = 340

        const val SliderLength = 50f

        const val TaskIndex = 3
        private val AllScreens = listOf("list", "search", "task")
        private val NoteColor = Color(0.5f, 0.5f, 0f)
        val MenuColor = Color(0xFF606060)
    }
}

private fun AnimatedContentTransitionScope<*>.noTransition() =
    EnterTransition.None togetherWith ExitTransition.None using null
