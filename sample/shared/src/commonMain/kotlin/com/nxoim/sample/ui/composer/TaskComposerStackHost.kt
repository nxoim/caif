package com.nxoim.sample.ui.composer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.nxoim.caif.decompose.DecomposeStack
import com.nxoim.caif.shared.sharedElement

@Composable
internal fun TaskComposerStackHost(
    sharedElementKey: Any,
    component: TaskComposerComponent,
) {
    DecomposeStack(
        stack = component.stack,
        backHandler = component.backHandler,
        onPop = component.navigation::navigateBack,
        modifier = Modifier.sharedElement(sharedElementKey),
    ) { child ->
        when (child) {
            ComposerChild.Writing -> WritingScreen(
                controller = component.model,
                onBack = component.navigation::navigateBack,
            )

            is ComposerChild.CategorySelection -> CategorySelectionScreen(
                controller = child.component.model,
                onBack = component.navigation::navigateBack,
            )
        }
    }
}
