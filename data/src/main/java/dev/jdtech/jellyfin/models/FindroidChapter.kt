package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import org.jellyfin.sdk.model.api.BaseItemDto

@Immutable
@Serializable
data class FindroidChapter(
    /** The start position. */
    val startPosition: Long,
    /** The name. */
    val name: String? = null,
)

fun BaseItemDto.toFindroidChapters(): List<FindroidChapter> {
    return chapters?.map { chapter ->
        FindroidChapter(startPosition = chapter.startPositionTicks / 10000, name = chapter.name)
    } ?: emptyList()
}
