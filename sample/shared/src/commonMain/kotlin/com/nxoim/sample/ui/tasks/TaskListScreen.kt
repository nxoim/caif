package com.nxoim.sample.ui.tasks

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.nxoim.caif.prefabs.list.rememberCollectionSwipeAnimator
import com.nxoim.caif.swipeable.SwipeConstraint
import com.nxoim.caif.swipeable.SwipeThresholds
import com.nxoim.caif.swipeable.swipeable
import com.nxoim.evolpagink.compose.itemsIndexed
import com.nxoim.evolpagink.compose.toState
import com.nxoim.evolpagink.core.Pageable
import com.nxoim.sample.model.KanbanCategory
import com.nxoim.sample.model.KanbanTask
import com.nxoim.sample.ui.common.EmptyState
import com.nxoim.sample.ui.common.KanbanDefaults
import com.nxoim.sample.ui.common.ListItemShape
import com.nxoim.sample.ui.common.SharedElementKeyFactory
import com.nxoim.sample.ui.common.TaskRow
import com.nxoim.sample.ui.common.shrinkInBackground
import com.nxoim.sample.ui.tasks.components.CategoryHeader
import com.nxoim.sample.ui.tasks.components.MagneticListAnimationContext
import com.nxoim.sample.ui.tasks.components.TaskSwipeAction
import com.nxoim.sample.ui.tasks.components.TaskSwipeActions
import com.nxoim.sample.ui.tasks.components.buildMagneticListAnimation
import com.nxoim.sample.ui.tasks.components.dispatchSwipeEnd
import com.nxoim.sample.ui.tasks.components.dispatchSwipeUpdate
import com.nxoim.sample.ui.tasks.components.rememberMagneticAnimationEnvironmentState
import com.nxoim.sample.ui.tasks.components.rememberTaskSwipeActionsState

@Composable
internal fun TaskListScreen(
    sharedElementKeys: SharedElementKeyFactory,
    category: KanbanCategory,
    controller: TaskListController,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onTask: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val animationEnvironment by rememberMagneticAnimationEnvironmentState()
        val listState = rememberLazyListState()
        val pageableState = controller.tasks.toState(listState)
        val animator = rememberCollectionSwipeAnimator(
            settleableFactory = { buildMagneticListAnimation() },
            contextFor = { position ->
                MagneticListAnimationContext(
                    position = position,
                    environment = animationEnvironment,
                )
            },
            visibleKeys = {
                listState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            },
        )

        Scaffold(
            modifier = Modifier.shrinkInBackground(),
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text("Category") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    },
                )
            },
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize(),
            ) {
                CategoryHeader(
                    category = category,
                    onReview = onReview,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            top = innerPadding.calculateTopPadding() + 12.dp,
                            start = 16.dp,
                            end = 16.dp,
                            bottom = 12.dp,
                        ),
                )

                if (pageableState.items.value.isEmpty()) {
                    EmptyState(
                        title = "Nothing to review",
                        description = "This category has no active tasks.",
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = innerPadding.calculateBottomPadding()),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(
                            bottom = innerPadding.calculateBottomPadding() + 16.dp,
                        ),
                    ) {
                        itemsIndexed(pageableState) { index, task ->
                            val swipeActionsState = rememberTaskSwipeActionsState(
                                onDismiss = { action ->
                                    when (action) {
                                        TaskSwipeAction.Archive -> controller.archiveTask(task.id)
                                        TaskSwipeAction.Delete -> controller.deleteTask(task.id)
                                    }
                                },
                            )

                            val startConstraint = SwipeConstraint.start()
                            val horizontalConstraint = SwipeConstraint.horizontal(tolerance = 120f)
                            // read when touched, as a new constraint
                            // would restart the gesture
                            val detectionConstraint = remember(
                                swipeActionsState,
                                startConstraint,
                                horizontalConstraint,
                            ) {
                                SwipeConstraint { angle ->
                                    val constraint = if (swipeActionsState.isIdle)
                                        startConstraint
                                    else
                                        horizontalConstraint

                                    constraint.classify(angle)
                                }
                            }

                            TaskSwipeActions(
                                state = swipeActionsState,
                                modifier = Modifier
                                    .swipeable(
                                        detectionConstraint = detectionConstraint,
                                        confirmationConstraint = SwipeConstraint.all(),
                                        thresholds = AnyRelease,
                                        onStart = {
                                            swipeActionsState.onSwipeStart()
                                            animator.onStart(task.id)
                                        },
                                        onProgress = { delta, _, _ ->
                                            val moved = swipeActionsState.onSwipeDelta(delta.x)
                                            animator.dispatchSwipeUpdate(Offset(moved, 0f))
                                        },
                                        onConfirm = { velocity, _ ->
                                            swipeActionsState.onSwipeEnd(velocity)
                                            animator.dispatchSwipeEnd(velocity)
                                            animator.onEnd()
                                        },
                                        onCancel = {
                                            swipeActionsState.onSwipeCancel()
                                            animator.onEnd()
                                        },
                                    )
                                    .then(animator.modifierFor(task.id)),
                            ) {
                                TaskRow(
                                    task = task,
                                    shape = ListItemShape.auto(index, pageableState.items.value.size),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = 16.dp,
                                            end = 16.dp,
                                            // a part of the row, to collapse with it
                                            bottom = KanbanDefaults.listItemSpacing,
                                        ),
                                    sharedKey = sharedElementKeys.task(task.id),
                                    onClick = { onTask(task.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


internal interface TaskListController {
    val tasks: Pageable<Int, KanbanTask>

    fun archiveTask(taskId: String): Boolean
    fun deleteTask(taskId: String): Boolean
}

// the row decides what a release means
private val AnyRelease = SwipeThresholds.Default.copy(
    confirmationMinDistance = 0.dp,
    confirmationVelocity = 0.1.dp,
)
