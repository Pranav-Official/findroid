package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable
import java.util.UUID

@Immutable
data class HomeSection(val id: UUID, val name: UiText, val items: List<FindroidItem>)
