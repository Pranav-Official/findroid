package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable
import java.util.UUID

@Immutable
sealed class HomeItem {
    @Immutable
    data object OfflineCard : HomeItem() {
        override val id: UUID = UUID.fromString("dbfef8a9-7ff0-4c36-9e36-81dfd65fdd46")
    }

    @Immutable
    data class Suggestions(override val id: UUID, val items: List<FindroidItem>) : HomeItem()

    @Immutable
    data class Section(val homeSection: HomeSection) : HomeItem() {
        override val id = homeSection.id
    }

    @Immutable
    data class ViewItem(val view: View) : HomeItem() {
        override val id = view.id
    }

    abstract val id: UUID
}
