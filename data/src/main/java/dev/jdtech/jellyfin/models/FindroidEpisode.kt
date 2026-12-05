package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.util.UUID
import org.jellyfin.sdk.model.DateTime
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.PlayAccess

@Immutable
data class FindroidEpisode(
    override val id: UUID,
    override val name: String,
    override val originalTitle: String?,
    override val overview: String,
    val indexNumber: Int,
    val indexNumberEnd: Int?,
    val parentIndexNumber: Int,
    override val sources: List<FindroidSource>,
    override val played: Boolean,
    override val favorite: Boolean,
    override val canPlay: Boolean,
    override val canDownload: Boolean,
    override val runtimeTicks: Long,
    override val playbackPositionTicks: Long,
    val premiereDate: DateTime?,
    val seriesId: UUID,
    val seriesName: String,
    val seasonId: UUID,
    val seasonName: String?,
    val communityRating: Float?,
    val people: List<FindroidItemPerson>,
    override val unplayedItemCount: Int? = null,
    val missing: Boolean = false,
    override val images: FindroidImages,
    override val chapters: List<FindroidChapter>,
    override val trickplayInfo: Map<String, FindroidTrickplayInfo>?,
) : FindroidItem, FindroidSources

suspend fun BaseItemDto.toFindroidEpisode(
    jellyfinRepository: JellyfinRepository,
    database: ServerDatabaseDao? = null,
): FindroidEpisode? {
    val sources = mutableListOf<FindroidSource>()
    sources.addAll(mediaSources?.map { it.toFindroidSource(jellyfinRepository, id) } ?: emptyList())
    if (database != null) {
        sources.addAll(database.getSources(id).map { it.toFindroidSource(database) })
    }
    return try {
        FindroidEpisode(
            id = id,
            name = name.orEmpty(),
            originalTitle = originalTitle,
            overview = overview.orEmpty(),
            indexNumber = indexNumber ?: 0,
            indexNumberEnd = indexNumberEnd,
            parentIndexNumber = parentIndexNumber ?: 0,
            sources = sources,
            played = userData?.played == true,
            favorite = userData?.isFavorite == true,
            canPlay = playAccess != PlayAccess.NONE,
            canDownload = canDownload == true,
            runtimeTicks = runTimeTicks ?: 0,
            playbackPositionTicks = userData?.playbackPositionTicks ?: 0L,
            premiereDate = premiereDate,
            seriesId = seriesId!!,
            seriesName = seriesName.orEmpty(),
            seasonId = seasonId!!,
            seasonName = seasonName,
            communityRating = communityRating,
            people = people?.map { it.toFindroidPerson(jellyfinRepository) } ?: emptyList(),
            missing = locationType == LocationType.VIRTUAL,
            images = toFindroidImages(jellyfinRepository),
            chapters = toFindroidChapters(),
            trickplayInfo =
                trickplay
                    ?.mapNotNull { (width, info) ->
                        info?.get(info.keys.max())?.toFindroidTrickplayInfo()?.let { width to it }
                    }
                    ?.toMap(),
        )
    } catch (_: NullPointerException) {
        null
    }
}

suspend fun FindroidEpisodeDto.toFindroidEpisode(
    database: ServerDatabaseDao,
    userId: UUID,
): FindroidEpisode {
    val userData = database.getUserDataOrCreateNew(id, userId)
    val sources = database.getSources(id).map { it.toFindroidSource(database) }
    val trickplayInfos = mutableMapOf<String, FindroidTrickplayInfo>()
    for (source in sources) {
        database.getTrickplayInfo(source.id)?.toFindroidTrickplayInfo()?.let {
            trickplayInfos[source.id] = it
        }
    }
    return toFindroidEpisode(userData, sources, trickplayInfos)
}

private fun FindroidEpisodeDto.toFindroidEpisode(
    userData: FindroidUserDataDto,
    sources: List<FindroidSource>,
    trickplayInfos: Map<String, FindroidTrickplayInfo>,
): FindroidEpisode {
    return FindroidEpisode(
        id = id,
        name = name,
        originalTitle = "",
        overview = overview,
        indexNumber = indexNumber,
        indexNumberEnd = indexNumberEnd,
        parentIndexNumber = parentIndexNumber,
        sources = sources,
        played = userData.played,
        favorite = userData.favorite,
        canPlay = true,
        canDownload = false,
        runtimeTicks = runtimeTicks,
        playbackPositionTicks = userData.playbackPositionTicks,
        premiereDate = premiereDate,
        seriesId = seriesId,
        seriesName = seriesName,
        seasonId = seasonId,
        seasonName = null,
        communityRating = communityRating,
        people = emptyList(),
        images = toLocalFindroidImages(itemId = id),
        chapters = chapters ?: emptyList(),
        trickplayInfo = trickplayInfos,
    )
}

/**
 * Batched version of [FindroidEpisodeDto.toFindroidEpisode]: loads user data, sources, media
 * streams and trickplay infos for all episodes with a constant number of queries instead of
 * one round of queries per item.
 */
suspend fun List<FindroidEpisodeDto>.toFindroidEpisodes(
    database: ServerDatabaseDao,
    userId: UUID,
): List<FindroidEpisode> {
    if (isEmpty()) return emptyList()
    val ids = map { it.id }
    val userDataByItemId =
        database.getUserDataByItemIds(userId, ids).associateBy { it.itemId }.toMutableMap()
    val sourcesByItemId = database.getSourcesByItemIds(ids).groupBy { it.itemId }
    val allSourceDtos = sourcesByItemId.values.flatten()
    val streamsBySourceId =
        if (allSourceDtos.isEmpty()) {
            emptyMap()
        } else {
            database.getMediaStreamsBySourceIds(allSourceDtos.map { it.id }).groupBy { it.sourceId }
        }
    val trickplayBySourceId =
        if (allSourceDtos.isEmpty()) {
            emptyMap()
        } else {
            database.getTrickplayInfos(allSourceDtos.map { it.id }).associateBy { it.sourceId }
        }
    return map { dto ->
        val userData =
            userDataByItemId.getOrPut(dto.id) {
                FindroidUserDataDto(
                    userId = userId,
                    itemId = dto.id,
                    played = false,
                    favorite = false,
                    playbackPositionTicks = 0L,
                )
                    .also { database.insertUserData(it) }
            }
        val sources =
            sourcesByItemId[dto.id].orEmpty().map {
                it.toFindroidSource(streamsBySourceId[it.id].orEmpty())
            }
        val trickplayInfos = mutableMapOf<String, FindroidTrickplayInfo>()
        for (source in sources) {
            trickplayBySourceId[source.id]?.toFindroidTrickplayInfo()?.let {
                trickplayInfos[source.id] = it
            }
        }
        dto.toFindroidEpisode(userData, sources, trickplayInfos)
    }
}
