@file:OptIn(ExperimentalAnimationApi::class)

package com.nxoim.sample.ui.task

import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.nxoim.caif.decompose.CupertinoStackAnimation
import com.nxoim.caif.decompose.DecomposeStack
import com.nxoim.caif.decompose.decomposeStackAnimations
import com.nxoim.caif.shared.sharedElement
import com.nxoim.evolpagink.compose.toState
import com.nxoim.evolpagink.core.Pageable
import com.nxoim.sample.model.KanbanNote
import com.nxoim.sample.model.KanbanTask
import com.nxoim.sample.ui.common.ErrorState
import com.nxoim.sample.ui.common.ExpansionSwipeStackAnimation
import com.nxoim.sample.ui.common.LoadState
import com.nxoim.sample.ui.common.LoadingState
import com.nxoim.sample.ui.common.NotFoundState
import com.nxoim.sample.ui.common.SharedElementKeyFactory
import com.nxoim.sample.ui.common.sharedtransition.LocalSharedElementsEnabled
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun TaskDetailsStackHost(
    sharedElementKeys: SharedElementKeyFactory,
    component: TaskDetailsComponent,
    controller: TaskDetailsController,
) {
    val taskState by controller.task.collectAsState()
    val noteListState = rememberLazyListState()
    val notes = controller.notes.toState(noteListState)
    val useSharedElements = LocalSharedElementsEnabled.current
    val sharedElementKey = sharedElementKeys.task(component.model.taskId)

    updateTransition(taskState, label = "TaskStateTransition").Crossfade(
        contentKey = { it::class },
        modifier = Modifier
            .sharedElement(sharedElementKey)
            .background(MaterialTheme.colorScheme.background)
    ) { state ->
        when (state) {
            is LoadState.Loading -> LoadingState()
            is LoadState.NotFound -> NotFoundState(entity = "Task")
            is LoadState.Error -> ErrorState(entity = "task", cause = state.cause)
            is LoadState.Content -> {
                val task = state.value
                DecomposeStack(
                    stack = component.stack,
                    backHandler = component.backHandler,
                    onPop = component.navigation::navigateBack,
                    animationFactory = remember(useSharedElements) {
                        decomposeStackAnimations(
                            swipe = { _, child ->
                                when (child) {
                                    TaskChild.Details -> CupertinoStackAnimation()
                                    is TaskChild.Note -> if (useSharedElements)
                                        ExpansionSwipeStackAnimation()
                                    else
                                        CupertinoStackAnimation()
                                }
                            }
                        )
                    },
                ) { child ->
                    when (child) {
                        TaskChild.Details -> TaskDetailContent(
                            task = task,
                            notes = notes,
                            noteListState = noteListState,
                            sharedKey = sharedElementKey,
                            provideNoteSharedKey = { note ->
                                sharedElementKeys.note(
                                    task.id,
                                    note.id,
                                )
                            },
                            onBack = component.navigation::navigateBack,
                            onNote = { noteId ->
                                component.navigation.openNote(noteId)
                            },
                        )

                        is TaskChild.Note -> NoteViewerScreen(
                            controller = child.component.model,
                            sharedElementKey = sharedElementKeys.note(
                                task.id,
                                child.component.model.note.value.id
                            ),
                            onBack = component.navigation::navigateBack,
                        )
                    }
                }
            }
        }
    }
}

internal interface TaskDetailsController {
    val task: StateFlow<LoadState<KanbanTask, String>>
    val notes: Pageable<Int, KanbanNote>
}
