package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.util.UUID
import org.jellyfin.sdk.model.DateTime
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.PlayAccess

@Immutable
data class FindroidShow(
    override val id: UUID,
    override val name: String,
    override val originalTitle: String?,
    override val overview: String,
    override val sources: List<FindroidSource>,
    val seasons: List<FindroidSeason>,
    override val played: Boolean,
    override val favorite: Boolean,
    override val canPlay: Boolean,
    override val canDownload: Boolean,
    override val playbackPositionTicks: Long = 0L,
    override val unplayedItemCount: Int?,
    val genres: List<String>,
    val people: List<FindroidItemPerson>,
    override val runtimeTicks: Long,
    val communityRating: Float?,
    val officialRating: String?,
    val status: String,
    val productionYear: Int?,
    val endDate: DateTime?,
    val trailer: String?,
    override val images: FindroidImages,
    override val chapters: List<FindroidChapter> = emptyList(),
    val tmdbId: Int? = null,
) : FindroidItem

internal fun Map<String, String?>?.tmdbId(): Int? =
    this?.entries
        ?.firstOrNull { it.key.equals("tmdb", ignoreCase = true) }
        ?.value
        ?.toIntOrNull()
        ?.takeIf { it > 0 }

fun BaseItemDto.toFindroidShow(jellyfinRepository: JellyfinRepository): FindroidShow {
    return FindroidShow(
        id = id,
        name = name.orEmpty(),
        originalTitle = originalTitle,
        overview = overview.orEmpty(),
        played = userData?.played == true,
        favorite = userData?.isFavorite == true,
        canPlay = playAccess != PlayAccess.NONE,
        canDownload = canDownload == true,
        unplayedItemCount = userData?.unplayedItemCount,
        sources = emptyList(),
        seasons = emptyList(),
        genres = genres ?: emptyList(),
        people = people?.map { it.toFindroidPerson(jellyfinRepository) } ?: emptyList(),
        runtimeTicks = runTimeTicks ?: 0,
        communityRating = communityRating,
        officialRating = officialRating,
        status = status ?: "Ended",
        productionYear = productionYear,
        endDate = endDate,
        trailer = remoteTrailers?.getOrNull(0)?.url,
        images = toFindroidImages(jellyfinRepository),
        tmdbId = providerIds.tmdbId(),
    )
}

suspend fun FindroidShowDto.toFindroidShow(
    database: ServerDatabaseDao,
    userId: UUID,
): FindroidShow {
    val userData = database.getUserDataOrCreateNew(id, userId)
    return toFindroidShow(userData)
}

private fun FindroidShowDto.toFindroidShow(userData: FindroidUserDataDto): FindroidShow {
    return FindroidShow(
        id = id,
        name = name,
        originalTitle = originalTitle,
        overview = overview,
        played = userData.played,
        favorite = userData.favorite,
        canPlay = true,
        canDownload = false,
        unplayedItemCount = null,
        sources = emptyList(),
        seasons = emptyList(),
        genres = emptyList(),
        people = emptyList(),
        runtimeTicks = runtimeTicks,
        communityRating = communityRating,
        officialRating = officialRating,
        status = status,
        productionYear = productionYear,
        endDate = endDate,
        trailer = null,
        images = toLocalFindroidImages(itemId = id),
    )
}

/**
 * Batched version of [FindroidShowDto.toFindroidShow]: loads user data for all shows with a
 * single query instead of one round of queries per item.
 */
suspend fun List<FindroidShowDto>.toFindroidShows(
    database: ServerDatabaseDao,
    userId: UUID,
): List<FindroidShow> {
    if (isEmpty()) return emptyList()
    val userDataByItemId =
        database.getUserDataByItemIds(userId, map { it.id }).associateBy { it.itemId }
            .toMutableMap()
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
        dto.toFindroidShow(userData)
    }
}
