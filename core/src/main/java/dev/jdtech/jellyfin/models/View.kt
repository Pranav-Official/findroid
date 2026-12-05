package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable
import java.util.UUID

@Immutable
data class View(
    val id: UUID,
    val name: String,
    val items: List<FindroidItem>,
    val type: CollectionType,
)
