package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable

@Immutable
data class CollectionSection(val id: Int, val name: UiText, val items: List<FindroidItem>)
