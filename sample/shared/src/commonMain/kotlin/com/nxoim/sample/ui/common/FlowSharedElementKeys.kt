package com.nxoim.sample.ui.common

/** Navigation-layer identity for Flow's optional shared-element wiring. */
internal object FlowSharedElementKeys : SharedElementKeyFactory {
    override fun category(categoryId: String): Any = FlowSharedElementKey.Category(categoryId)

    override fun task(taskId: String): Any = FlowSharedElementKey.Task(taskId)

    override fun note(taskId: String, noteId: String): Any =
        FlowSharedElementKey.Note(taskId, noteId)

    override fun composer(): Any = FlowSharedElementKey.Composer
}

private sealed interface FlowSharedElementKey {
    data object Composer : FlowSharedElementKey
    data class Category(val id: String) : FlowSharedElementKey
    data class Task(val id: String) : FlowSharedElementKey
    data class Note(val taskId: String, val noteId: String) : FlowSharedElementKey
}
