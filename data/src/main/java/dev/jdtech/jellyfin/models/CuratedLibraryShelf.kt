package dev.jdtech.jellyfin.models

data class CuratedLibraryShelf(
    val id: String,
    val title: String,
    val subtitle: String,
    val total: Int,
    val items: List<FindroidItem>,
    val allItems: List<FindroidItem>,
)
