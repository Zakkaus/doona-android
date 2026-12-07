package dev.doona.android.feature.model

/** The node lists' 排序, by the order's name (null until one is picked), and 隱藏測試失敗的節點. */
data class NodeListChoice(val sort: String?, val hideFailed: Boolean)

interface NodeListSettings {
    suspend fun nodeList(): NodeListChoice

    suspend fun setNodeSort(name: String)

    suspend fun setHideFailedNodes(hide: Boolean)
}
