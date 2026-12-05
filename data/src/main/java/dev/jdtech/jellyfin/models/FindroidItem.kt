package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

@Immutable
interface FindroidItem {
    val id: UUID
    val name: String
    val originalTitle: String?
    val overview: String
    val played: Boolean
    val favorite: Boolean
    val canPlay: Boolean
    val canDownload: Boolean
    val sources: List<FindroidSource>
    val runtimeTicks: Long
    val playbackPositionTicks: Long
    val unplayedItemCount: Int?
    val images: FindroidImages
    val chapters: List<FindroidChapter>
}

suspend fun BaseItemDto.toFindroidItem(
    jellyfinRepository: JellyfinRepository,
    serverDatabase: ServerDatabaseDao? = null,
): FindroidItem? {
    return when (type) {
        BaseItemKind.MOVIE -> toFindroidMovie(jellyfinRepository, serverDatabase)
        BaseItemKind.EPISODE -> toFindroidEpisode(jellyfinRepository)
        BaseItemKind.SEASON -> toFindroidSeason(jellyfinRepository)
        BaseItemKind.SERIES -> toFindroidShow(jellyfinRepository)
        BaseItemKind.BOX_SET -> toFindroidBoxSet(jellyfinRepository)
        BaseItemKind.FOLDER -> toFindroidFolder(jellyfinRepository)
        else -> null
    }
}

/**
 * Batched version of [BaseItemDto.toFindroidItem] for list paths: local download sources and
 * their media streams are loaded for all items with two queries instead of one round of
 * queries per item. Results are identical to mapping each item individually.
 */
suspend fun List<BaseItemDto>.toFindroidItems(
    jellyfinRepository: JellyfinRepository,
    serverDatabase: ServerDatabaseDao? = null,
): List<FindroidItem?> {
    if (isEmpty()) return emptyList()
    val localSourcesByItemId: Map<UUID, List<FindroidSource>> =
        if (serverDatabase != null && any { it.type == BaseItemKind.MOVIE }) {
            val movieIds = filter { it.type == BaseItemKind.MOVIE }.map { it.id }
            val sourceDtos = serverDatabase.getSourcesByItemIds(movieIds)
            val streamsBySourceId =
                if (sourceDtos.isEmpty()) {
                    emptyMap()
                } else {
                    serverDatabase
                        .getMediaStreamsBySourceIds(sourceDtos.map { it.id })
                        .groupBy { it.sourceId }
                }
            sourceDtos
                .groupBy({ it.itemId }, { it.toFindroidSource(streamsBySourceId[it.id].orEmpty()) })
        } else {
            emptyMap()
        }
    return map { dto ->
        when (dto.type) {
            BaseItemKind.MOVIE ->
                dto.toFindroidMovie(jellyfinRepository, localSourcesByItemId[dto.id].orEmpty())
            else -> dto.toFindroidItem(jellyfinRepository, serverDatabase)
        }
    }
}

fun FindroidItem.isDownloading(): Boolean {
    return sources
        .filter { it.type == FindroidSourceType.LOCAL }
        .any { it.path.endsWith(".download") }
}

fun FindroidItem.isDownloaded(): Boolean {
    return sources
        .filter { it.type == FindroidSourceType.LOCAL }
        .any { !it.path.endsWith(".download") }
}
