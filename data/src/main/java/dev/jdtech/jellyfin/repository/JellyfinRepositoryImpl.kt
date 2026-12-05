package dev.jdtech.jellyfin.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.CuratedLibraryShelf
import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidPerson
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidSegment
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.PlaybackConnection
import dev.jdtech.jellyfin.models.PlaybackSession
import dev.jdtech.jellyfin.models.SortBy
import dev.jdtech.jellyfin.models.SortOrder
import dev.jdtech.jellyfin.models.toFindroidBoxSet
import dev.jdtech.jellyfin.models.toFindroidCollection
import dev.jdtech.jellyfin.models.toFindroidEpisode
import dev.jdtech.jellyfin.models.toFindroidEpisodes
import dev.jdtech.jellyfin.models.toFindroidImages
import dev.jdtech.jellyfin.models.toFindroidItem
import dev.jdtech.jellyfin.models.toFindroidItems
import dev.jdtech.jellyfin.models.toFindroidMovie
import dev.jdtech.jellyfin.models.toFindroidMovies
import dev.jdtech.jellyfin.models.toFindroidPerson
import dev.jdtech.jellyfin.models.toFindroidSeason
import dev.jdtech.jellyfin.models.toFindroidSegment
import dev.jdtech.jellyfin.models.toFindroidSegmentsDto
import dev.jdtech.jellyfin.models.toFindroidShow
import dev.jdtech.jellyfin.models.toFindroidShows
import dev.jdtech.jellyfin.models.toFindroidSource
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.videoApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.DeviceOptionsDto
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DirectPlayProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.EncodingContext
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.PublicSystemInfo
import org.jellyfin.sdk.model.api.RepeatMode
import org.jellyfin.sdk.model.api.SortOrder as ItemSortOrder
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.api.SubtitleProfile
import org.jellyfin.sdk.model.api.TranscodingProfile
import org.jellyfin.sdk.model.api.UserConfiguration
import timber.log.Timber

class JellyfinRepositoryImpl(
    private val context: Context,
    private val jellyfinApi: JellyfinApi,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
) : JellyfinRepository {
    private suspend fun ensureApi() = jellyfinApi.awaitConfigured()

    override suspend fun getPublicSystemInfo(): PublicSystemInfo =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.systemApi.getPublicSystemInfo().content
        }

    override suspend fun getUserViews(): List<BaseItemDto> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.userViewApi.getUserViews(jellyfinApi.userId!!).content.items
        }

    override suspend fun getEpisode(itemId: UUID): FindroidEpisode =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidEpisode(this@JellyfinRepositoryImpl, database)!!
        }

    override suspend fun getMovie(itemId: UUID): FindroidMovie =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidMovie(this@JellyfinRepositoryImpl, database)
        }

    override suspend fun getShow(itemId: UUID): FindroidShow =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidShow(this@JellyfinRepositoryImpl)
        }

    override suspend fun getSeason(itemId: UUID): FindroidSeason =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItem(itemId, jellyfinApi.userId!!)
                .content
                .toFindroidSeason(this@JellyfinRepositoryImpl)
        }

    override suspend fun getLibraries(): List<FindroidCollection> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi.getItems(jellyfinApi.userId!!).content.items.mapNotNull {
                it.toFindroidCollection(this@JellyfinRepositoryImpl)
            }
        }

    override suspend fun getItem(itemId: UUID): FindroidItem? =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItem(itemId = itemId, userId = jellyfinApi.userId!!)
                .content
                .toFindroidItem(this@JellyfinRepositoryImpl)
        }

    override suspend fun getCuratedLibraryShelves(): List<CuratedLibraryShelf> =
        withContext(Dispatchers.IO) {
            ensureApi()
            val uid = jellyfinApi.userId ?: return@withContext emptyList()
            coroutineScope {
                val mediaDeferred = async {
                    val media = mutableListOf<BaseItemDto>()
                    val seen = mutableSetOf<UUID>()
                    var start = 0
                    while (true) {
                        val page =
                            jellyfinApi.libraryApi
                                .getItems(
                                    userId = uid,
                                    includeItemTypes =
                                        listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                                    recursive = true,
                                    startIndex = start,
                                    limit = 250,
                                    sortBy = listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME),
                                    sortOrder =
                                        listOf(org.jellyfin.sdk.model.api.SortOrder.DESCENDING),
                                    fields =
                                        listOf(
                                            ItemFields.GENRES,
                                            ItemFields.TAGS,
                                            ItemFields.PRODUCTION_LOCATIONS,
                                            ItemFields.DATE_CREATED,
                                            ItemFields.OVERVIEW,
                                            ItemFields.ORIGINAL_TITLE,
                                        ),
                                )
                                .content
                        val next = page.items.filter { seen.add(it.id) }
                        if (next.isEmpty()) break
                        media.addAll(next)
                        start += page.items.size
                        if (start >= page.totalRecordCount) break
                    }
                    media
                }
                val collectionsDeferred = async {
                    runCatching {
                            jellyfinApi.libraryApi
                                .getItems(
                                    userId = uid,
                                    includeItemTypes = listOf(BaseItemKind.BOX_SET),
                                    recursive = true,
                                    sortBy = listOf(ItemSortBy.SORT_NAME),
                                    sortOrder =
                                        listOf(org.jellyfin.sdk.model.api.SortOrder.ASCENDING),
                                    fields = listOf(ItemFields.OVERVIEW, ItemFields.CHILD_COUNT),
                                )
                                .content
                                .items
                        }
                        .getOrDefault(emptyList())
                }
                val rawMedia = mediaDeferred.await()
                val rawCollections = collectionsDeferred.await()

                val membership = mutableMapOf<UUID, UUID>()
                val collectionReads = Semaphore(6)
                val collectionItems =
                    rawCollections
                        .map { collection ->
                            async {
                                val children = collectionReads.withPermit {
                                    try {
                                        jellyfinApi.libraryApi
                                            .getItems(userId = uid, parentId = collection.id)
                                            .content
                                            .items
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                        emptyList()
                                    }
                                }
                                collection to children
                            }
                        }
                        .awaitAll()
                        .map { (collection, children) ->
                            children.forEach { membership.putIfAbsent(it.id, collection.id) }
                            val posters =
                                children
                                    .asSequence()
                                    .mapNotNull { child ->
                                        val images =
                                            child.toFindroidImages(this@JellyfinRepositoryImpl)
                                        images.primary ?: images.backdrop
                                    }
                                    .distinct()
                                    .take(8)
                                    .toList()
                            collection
                                .toFindroidBoxSet(this@JellyfinRepositoryImpl)
                                .copy(carouselPosters = posters)
                        }

                val mediaItems = rawMedia.toFindroidItems(this@JellyfinRepositoryImpl, database)
                val mediaPairs =
                    rawMedia.zip(mediaItems).mapNotNull { (dto, item) ->
                        item?.let { dto to it }
                    }

                fun isAnime(dto: BaseItemDto): Boolean {
                    if (dto.tags.orEmpty().any { it.equals("anime", ignoreCase = true) })
                        return true
                    val isAnim =
                        dto.genres.orEmpty().any { it.equals("Animation", ignoreCase = true) }
                    val isJp =
                        dto.productionLocations.orEmpty().any {
                            it.equals("Japan", ignoreCase = true)
                        }
                    return isAnim && (isJp || dto.originalLanguage.equals("ja", ignoreCase = true))
                }

                fun hasGenre(dto: BaseItemDto, vararg names: String): Boolean =
                    dto.genres.orEmpty().any { g -> names.any { g.equals(it, ignoreCase = true) } }

                fun hasTag(dto: BaseItemDto, vararg names: String): Boolean =
                    dto.tags.orEmpty().any { t -> names.any { t.equals(it, ignoreCase = true) } }

                fun balance(
                    pool: List<Pair<BaseItemDto, FindroidItem>>,
                    maxPerCollection: Int,
                    sortByRating: Boolean,
                ): Pair<List<FindroidItem>, List<FindroidItem>> {
                    val ordered =
                        if (sortByRating) {
                            pool.sortedByDescending { it.first.communityRating ?: 0f }
                        } else {
                            pool
                        }
                    val counts = mutableMapOf<UUID, Int>()
                    val preview = mutableListOf<FindroidItem>()
                    for ((dto, item) in ordered) {
                        if (preview.size >= 18) break
                        val colId = membership[dto.id]
                        if (colId != null) {
                            val c = counts.getOrDefault(colId, 0)
                            if (c >= maxPerCollection) continue
                            counts[colId] = c + 1
                        }
                        preview += item
                    }
                    return preview to ordered.map { it.second }
                }

                val shelves = mutableListOf<CuratedLibraryShelf>()
                fun addShelf(
                    id: String,
                    title: String,
                    subtitle: String,
                    preview: List<FindroidItem>,
                    all: List<FindroidItem>,
                ) {
                    if (all.isEmpty()) return
                    shelves += CuratedLibraryShelf(id, title, subtitle, all.size, preview, all)
                }

                if (collectionItems.isNotEmpty()) {
                    addShelf(
                        "collections",
                        "Collections",
                        "Your curated franchise hubs",
                        collectionItems.take(18),
                        collectionItems,
                    )
                }

                if (mediaPairs.isNotEmpty()) {
                    val (preview, all) =
                        balance(mediaPairs, maxPerCollection = 3, sortByRating = false)
                    addShelf(
                        "recent",
                        "Recently Added",
                        "Latest arrivals in your library",
                        preview,
                        all,
                    )
                }

                val nonAnimeMovies = mediaPairs.filter { (dto, _) ->
                    dto.type == BaseItemKind.MOVIE &&
                        !isAnime(dto) &&
                        dto.originalLanguage.equals("en", ignoreCase = true)
                }
                if (nonAnimeMovies.size >= 3) {
                    val (preview, all) =
                        balance(nonAnimeMovies, maxPerCollection = 3, sortByRating = true)
                    addShelf(
                        "english-movies",
                        "English Movies",
                        "Live-action & Western cinema",
                        preview,
                        all,
                    )
                }

                val regional =
                    mapOf(
                        "ml" to "Malayalam Movies",
                        "ta" to "Tamil Movies",
                        "hi" to "Hindi Movies",
                        "te" to "Telugu Movies",
                        "kn" to "Kannada Movies",
                    )
                val regionalMovies = mediaPairs.filter { (dto, _) ->
                    dto.type == BaseItemKind.MOVIE
                }
                val dedicatedLanguages =
                    regional
                        .mapNotNull { (code, title) ->
                            val matches = regionalMovies.filter { (dto, _) ->
                                dto.originalLanguage == code
                            }
                            if (matches.size < 3) return@mapNotNull null
                            val (preview, all) =
                                balance(matches, maxPerCollection = 3, sortByRating = true)
                            addShelf("lang-$code", title, "", preview, all)
                            code
                        }
                        .toSet()
                val indian = regionalMovies.filter { (dto, _) ->
                    val language = dto.originalLanguage
                    language !in dedicatedLanguages &&
                        (language in regional ||
                            dto.productionLocations.orEmpty().any {
                                it.equals("India", ignoreCase = true)
                            })
                }
                if (indian.size >= 2) {
                    val (preview, all) = balance(indian, maxPerCollection = 3, sortByRating = true)
                    addShelf("indian-cinema", "Indian & Regional Cinema", "", preview, all)
                }

                val animeSeries = mediaPairs.filter { (dto, _) ->
                    dto.type == BaseItemKind.SERIES && isAnime(dto)
                }
                if (animeSeries.size >= 2) {
                    val (preview, all) =
                        balance(animeSeries, maxPerCollection = 3, sortByRating = true)
                    addShelf(
                        "anime-series",
                        "Anime Series",
                        "Episodic anime in your library",
                        preview,
                        all,
                    )
                }

                val animeMovies = mediaPairs.filter { (dto, _) ->
                    dto.type == BaseItemKind.MOVIE && isAnime(dto)
                }
                if (animeMovies.size >= 3) {
                    val (preview, all) =
                        balance(animeMovies, maxPerCollection = 3, sortByRating = true)
                    addShelf(
                        "anime-movies",
                        "Anime Movies",
                        "Feature-length Japanese animation",
                        preview,
                        all,
                    )
                }

                val tvShows = mediaPairs.filter { (dto, _) ->
                    dto.type == BaseItemKind.SERIES && !isAnime(dto)
                }
                if (tvShows.size >= 2) {
                    val (preview, all) = balance(tvShows, maxPerCollection = 3, sortByRating = true)
                    addShelf("tv-shows", "TV Shows", "Series in your library", preview, all)
                }

                val moods =
                    listOf(
                        Triple(
                            "superhero",
                            "Superhero & Comic Book",
                            "Caped crusaders & graphic novel adaptations",
                        ) to
                            mediaPairs.filter { (d, _) ->
                                hasTag(
                                    d,
                                    "superhero",
                                    "based on comic",
                                    "marvel cinematic universe",
                                    "dc extended universe",
                                )
                            },
                        Triple(
                            "action-thriller",
                            "Action & Thriller",
                            "High-octane fights, heists & suspense",
                        ) to
                            mediaPairs.filter { (d, _) ->
                                hasGenre(d, "Action", "Action & Adventure", "Thriller") ||
                                    hasTag(d, "martial arts")
                            },
                        Triple(
                            "scifi-dystopia",
                            "Sci-Fi & Dystopia",
                            "Future worlds, tech & time travel",
                        ) to
                            mediaPairs.filter { (d, _) ->
                                hasGenre(d, "Science Fiction", "Sci-Fi & Fantasy") ||
                                    hasTag(d, "dystopia", "cyberpunk")
                            },
                        Triple(
                            "crime-drama",
                            "Crime & Drama",
                            "Gritty stories & character studies",
                        ) to mediaPairs.filter { (d, _) -> hasGenre(d, "Crime", "Drama") },
                        Triple(
                            "fantasy-adventure",
                            "Fantasy & Adventure",
                            "Epic quests & mythic worlds",
                        ) to mediaPairs.filter { (d, _) -> hasGenre(d, "Fantasy", "Adventure") },
                    )
                var addedMoods = 0
                for ((meta, pool) in moods) {
                    if (addedMoods >= 4) break
                    if (pool.size >= 3) {
                        val (preview, all) =
                            balance(pool, maxPerCollection = 2, sortByRating = true)
                        if (preview.size >= 3) {
                            addShelf(meta.first, meta.second, meta.third, preview, all)
                            addedMoods++
                        }
                    }
                }

                val topRated = mediaPairs.filter { (d, _) -> (d.communityRating ?: 0f) >= 7.4f }
                if (topRated.size >= 3) {
                    val (preview, all) =
                        balance(topRated, maxPerCollection = 2, sortByRating = true)
                    addShelf(
                        "top-rated",
                        "Top Rated",
                        "Highest-scoring titles in your library",
                        preview,
                        all,
                    )
                }

                shelves.take(10)
            }
        }

    override suspend fun getItemsByIds(ids: List<UUID>): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            val userId = requireNotNull(jellyfinApi.userId)
            val items =
                ids.chunked(75)
                    .flatMap { batch ->
                        jellyfinApi.libraryApi
                            .getItems(userId, ids = batch)
                            .content
                            .items
                            .toFindroidItems(this@JellyfinRepositoryImpl, database)
                            .filterNotNull()
                    }
                    .associateBy { it.id }
            ids.mapNotNull(items::get)
        }

    override suspend fun getItems(
        parentId: UUID?,
        includeTypes: List<BaseItemKind>?,
        recursive: Boolean,
        sortBy: SortBy,
        sortOrder: SortOrder,
        startIndex: Int?,
        limit: Int?,
    ): List<FindroidItem> =
        getItemsPage(parentId, includeTypes, recursive, sortBy, sortOrder, startIndex, limit).items

    override suspend fun getItemsPage(
        parentId: UUID?,
        includeTypes: List<BaseItemKind>?,
        recursive: Boolean,
        sortBy: SortBy,
        sortOrder: SortOrder,
        startIndex: Int?,
        limit: Int?,
    ): ItemsPage =
        withContext(Dispatchers.IO) {
            ensureApi()
            val response =
                jellyfinApi.libraryApi
                    .getItems(
                        jellyfinApi.userId!!,
                        parentId = parentId,
                        includeItemTypes = includeTypes,
                        recursive = recursive,
                        sortBy = listOf(ItemSortBy.fromName(sortBy.sortString)),
                        sortOrder = listOf(ItemSortOrder.fromName(sortOrder.sortString)),
                        startIndex = startIndex,
                        limit = limit,
                    )
                    .content
            ItemsPage(
                response.items.toFindroidItems(this@JellyfinRepositoryImpl, database).filterNotNull(),
                response.startIndex,
                response.totalRecordCount,
            )
        }

    override suspend fun getItemsPaging(
        parentId: UUID?,
        includeTypes: List<BaseItemKind>?,
        recursive: Boolean,
        sortBy: SortBy,
        sortOrder: SortOrder,
    ): Flow<PagingData<FindroidItem>> {
        return Pager(
                config =
                    PagingConfig(
                        pageSize = 30,
                        initialLoadSize = 60,
                        prefetchDistance = 30,
                        enablePlaceholders = false,
                    ),
                pagingSourceFactory = {
                    ItemsPagingSource(this, parentId, includeTypes, recursive, sortBy, sortOrder)
                },
            )
            .flow
    }

    override suspend fun getPerson(personId: UUID): FindroidPerson =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItem(personId, jellyfinApi.userId!!)
                .content
                .toFindroidPerson(this@JellyfinRepositoryImpl)
        }

    override suspend fun getPersonItems(
        personIds: List<UUID>,
        includeTypes: List<BaseItemKind>?,
        recursive: Boolean,
    ): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItems(
                    jellyfinApi.userId!!,
                    personIds = personIds,
                    includeItemTypes = includeTypes,
                    recursive = recursive,
                )
                .content
                .items
                .toFindroidItems(this@JellyfinRepositoryImpl, database)
                .filterNotNull()
        }

    override suspend fun getFavoriteItems(): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItems(
                    jellyfinApi.userId!!,
                    filters = listOf(ItemFilter.IS_FAVORITE),
                    includeItemTypes =
                        listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE),
                    recursive = true,
                    limit = FAVORITE_ITEMS_LIMIT,
                    fields = LIST_ITEM_FIELDS,
                )
                .content
                .items
                .toFindroidItems(this@JellyfinRepositoryImpl, database)
                .filterNotNull()
        }

    override suspend fun getSearchItems(query: String): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getItems(
                    jellyfinApi.userId!!,
                    searchTerm = query,
                    includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                    recursive = true,
                    limit = SEARCH_ITEMS_LIMIT,
                    fields = LIST_ITEM_FIELDS,
                )
                .content
                .items
                .toFindroidItems(this@JellyfinRepositoryImpl, database)
                .filterNotNull()
        }

    override suspend fun getSuggestions(): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.suggestionApi
                .getSuggestions(
                    jellyfinApi.userId!!,
                    limit = 6,
                    type = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                )
                .content
                .items
                .toFindroidItems(this@JellyfinRepositoryImpl, database)
                .filterNotNull()
        }

    override suspend fun getResumeItems(): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getResumeItems(
                    jellyfinApi.userId!!,
                    limit = 12,
                    includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
                )
                .content
                .items
                .toFindroidItems(this@JellyfinRepositoryImpl, database)
                .filterNotNull()
        }

    override suspend fun getLatestMedia(parentId: UUID): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.libraryApi
                .getLatestMedia(jellyfinApi.userId!!, parentId = parentId, limit = 16)
                .content
                .toFindroidItems(this@JellyfinRepositoryImpl, database)
                .filterNotNull()
        }

    override suspend fun getSeasons(seriesId: UUID, offline: Boolean): List<FindroidSeason> =
        withContext(Dispatchers.IO) {
            ensureApi()
            if (!offline) {
                jellyfinApi.showApi.getSeasons(seriesId, jellyfinApi.userId!!).content.items.map {
                    it.toFindroidSeason(this@JellyfinRepositoryImpl)
                }
            } else {
                database.getSeasonsByShowId(seriesId).map {
                    it.toFindroidSeason(database, jellyfinApi.userId!!)
                }
            }
        }

    override suspend fun getNextUp(seriesId: UUID?): List<FindroidEpisode> =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.showApi
                .getNextUp(
                    jellyfinApi.userId!!,
                    limit = 24,
                    seriesId = seriesId,
                    enableResumable = false,
                )
                .content
                .items
                .mapNotNull { it.toFindroidEpisode(this@JellyfinRepositoryImpl) }
        }

    override suspend fun getEpisodes(
        seriesId: UUID,
        seasonId: UUID,
        fields: List<ItemFields>?,
        startItemId: UUID?,
        limit: Int?,
        offline: Boolean,
    ): List<FindroidEpisode> =
        withContext(Dispatchers.IO) {
            ensureApi()
            if (!offline) {
                jellyfinApi.showApi
                    .getEpisodes(
                        seriesId,
                        jellyfinApi.userId!!,
                        seasonId = seasonId,
                        fields = fields,
                        startItemId = startItemId,
                        limit = limit,
                    )
                    .content
                    .items
                    .mapNotNull { it.toFindroidEpisode(this@JellyfinRepositoryImpl, database) }
            } else {
                database.getEpisodesBySeasonId(seasonId).toFindroidEpisodes(
                    database,
                    jellyfinApi.userId!!,
                )
            }
        }

    override suspend fun getMediaSources(itemId: UUID, includePath: Boolean): List<FindroidSource> =
        withContext(Dispatchers.IO) {
            ensureApi()
            val sources = mutableListOf<FindroidSource>()
            sources.addAll(
                jellyfinApi.mediaInfoApi
                    .getPostedPlaybackInfo(
                        itemId,
                        PlaybackInfoDto(
                            userId = jellyfinApi.userId!!,
                            deviceProfile = playbackProfile(null),
                            maxStreamingBitrate = UNLIMITED_BITRATE,
                        ),
                    )
                    .content
                    .mediaSources
                    .map { it.toFindroidSource(this@JellyfinRepositoryImpl, itemId, includePath) },
            )
            sources.addAll(database.getSources(itemId).map { it.toFindroidSource(database) })
            sources
        }

    override fun getPlaybackConnection(): PlaybackConnection? {
        val address = getBaseUrl().takeIf { it.isNotBlank() } ?: return null
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        val maxBitrate =
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true)
                appPreferences
                    .getValue(appPreferences.mobileStreamingQuality)
                    ?.toIntOrNull()
                    ?.takeIf { it > 0 }
            else null
        return PlaybackConnection(address, maxBitrate, available = capabilities != null)
    }

    override suspend fun getPlaybackSource(
        itemId: UUID,
        connection: PlaybackConnection?,
        mediaSourceId: String?,
        forceCompatible: Boolean,
    ): FindroidSource =
        withContext(Dispatchers.IO) {
            ensureApi()
            if (mediaSourceId == null && !forceCompatible) {
                val downloaded =
                    database.getSources(itemId).firstOrNull {
                        it.type == FindroidSourceType.LOCAL &&
                            File(it.path).isFile &&
                            File(it.path).length() > 0
                    }
                if (downloaded != null) return@withContext downloaded.toFindroidSource(database)
            }

            val route = checkNotNull(connection)
            val compatible = forceCompatible || route.maxBitrate != null
            val api = jellyfinApi.createPlaybackClient(route.address)
            val response =
                api.mediaInfoApi
                    .getPostedPlaybackInfo(
                        itemId,
                        PlaybackInfoDto(
                            userId = requireNotNull(jellyfinApi.userId),
                            mediaSourceId = mediaSourceId,
                            deviceProfile = playbackProfile(route.maxBitrate, compatible),
                            maxStreamingBitrate = route.maxBitrate ?: UNLIMITED_BITRATE,
                            enableDirectPlay = !forceCompatible,
                            enableDirectStream = !forceCompatible,
                            enableTranscoding = compatible,
                            allowVideoStreamCopy = !forceCompatible && route.maxBitrate == null,
                            allowAudioStreamCopy = !compatible,
                        ),
                    )
                    .content
            val source =
                checkNotNull(
                    response.mediaSources.firstOrNull {
                        mediaSourceId == null || it.id == mediaSourceId
                    },
                )
            val sourceId = requireNotNull(source.id)
            val needsStream =
                forceCompatible ||
                    (route.maxBitrate != null &&
                        (!source.supportsDirectPlay ||
                            (source.bitrate ?: Int.MAX_VALUE) > route.maxBitrate))
            if (
                needsStream &&
                    source.transcodingUrl.isNullOrBlank() &&
                    !forceCompatible &&
                    source.supportsDirectPlay
            ) {
                return@withContext getPlaybackSource(
                    itemId,
                    route,
                    sourceId,
                    forceCompatible = true,
                )
            }
            val path =
                if (needsStream) {
                    val relative = requireNotNull(source.transcodingUrl)
                    val uri = URI(relative)
                    require(!uri.isAbsolute && uri.rawAuthority == null)
                    "${route.address.trimEnd('/')}/${relative.trimStart('/')}"
                } else if (source.protocol == MediaProtocol.FILE) {
                    api.videoApi.getVideoStreamUrl(itemId, static = true, mediaSourceId = sourceId)
                } else {
                    source.path.orEmpty()
                }

            check(path.isNotBlank())
            source
                .toFindroidSource(this@JellyfinRepositoryImpl, itemId)
                .copy(
                    path = path,
                    playbackSession =
                        PlaybackSession(response.playSessionId, sourceId, needsStream),
                )
        }

    private fun playbackProfile(maxBitrate: Int?, compatible: Boolean = false): DeviceProfile =
        DeviceProfile(
            name = "Findroid",
            maxStaticBitrate = UNLIMITED_BITRATE,
            maxStreamingBitrate = maxBitrate ?: UNLIMITED_BITRATE,
            codecProfiles = emptyList(),
            containerProfiles = emptyList(),
            directPlayProfiles =
                if (compatible)
                    listOf(DirectPlayProfile(container = "", type = DlnaProfileType.VIDEO))
                else emptyList(),
            transcodingProfiles =
                if (compatible)
                    listOf(
                        TranscodingProfile(
                            container = "ts",
                            type = DlnaProfileType.VIDEO,
                            videoCodec = "h264",
                            audioCodec = "aac",
                            protocol = MediaStreamProtocol.HLS,
                            context = EncodingContext.STREAMING,
                            conditions = emptyList(),
                        ),
                    )
                else emptyList(),
            subtitleProfiles =
                listOf(
                    SubtitleProfile("srt", SubtitleDeliveryMethod.EXTERNAL),
                    SubtitleProfile("ass", SubtitleDeliveryMethod.EXTERNAL),
                ),
        )

    override suspend fun getStreamUrl(itemId: UUID, mediaSourceId: String): String =
        withContext(Dispatchers.IO) {
            ensureApi()
            try {
                jellyfinApi.videoApi.getVideoStreamUrl(
                    itemId,
                    static = true,
                    mediaSourceId = mediaSourceId,
                )
            } catch (e: Exception) {
                Timber.e(e)
                ""
            }
        }

    override suspend fun getSegments(itemId: UUID): List<FindroidSegment> =
        withContext(Dispatchers.IO) {
            ensureApi()
            val databaseSegments = database.getSegments(itemId).map { it.toFindroidSegment() }

            if (databaseSegments.isNotEmpty()) {
                return@withContext databaseSegments
            }

            try {
                val apiSegments =
                    jellyfinApi.mediaSegmentApi.getItemSegments(itemId).content.items.map {
                        it.toFindroidSegment()
                    }

                // Persist the fetched segments so repeat playback does not refetch them.
                apiSegments.forEach { database.insertSegment(it.toFindroidSegmentsDto(itemId)) }

                return@withContext apiSegments
            } catch (e: Exception) {
                Timber.e(e)
                return@withContext emptyList()
            }
        }

    override suspend fun getTrickplayData(itemId: UUID, width: Int, index: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            ensureApi()
            try {
                try {
                    val sources = File(context.filesDir, "trickplay/$itemId").listFiles()
                    if (sources != null) {
                        return@withContext File(sources.first(), index.toString()).readBytes()
                    }
                } catch (_: Exception) {}

                return@withContext jellyfinApi.trickPlayApi
                    .getTrickplayTileImage(itemId, width, index)
                    .content
            } catch (_: Exception) {
                return@withContext null
            }
        }

    override suspend fun postCapabilities() {
        Timber.d("Sending capabilities")
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.sessionApi.postCapabilities(
                playableMediaTypes = listOf(MediaType.VIDEO),
                supportedCommands =
                    listOf(
                        GeneralCommandType.VOLUME_UP,
                        GeneralCommandType.VOLUME_DOWN,
                        GeneralCommandType.TOGGLE_MUTE,
                        GeneralCommandType.SET_AUDIO_STREAM_INDEX,
                        GeneralCommandType.SET_SUBTITLE_STREAM_INDEX,
                        GeneralCommandType.MUTE,
                        GeneralCommandType.UNMUTE,
                        GeneralCommandType.SET_VOLUME,
                        GeneralCommandType.DISPLAY_MESSAGE,
                        GeneralCommandType.PLAY,
                        GeneralCommandType.PLAY_STATE,
                        GeneralCommandType.PLAY_NEXT,
                        GeneralCommandType.PLAY_MEDIA_SOURCE,
                    ),
                supportsMediaControl = true,
            )
        }
    }

    override suspend fun postPlaybackStart(itemId: UUID, session: PlaybackSession?) {
        Timber.d("Sending start $itemId")
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.sessionApi.reportPlaybackStart(
                PlaybackStartInfo(
                    itemId = itemId,
                    playSessionId = session?.id,
                    mediaSourceId = session?.mediaSourceId,
                    canSeek = true,
                    isPaused = false,
                    isMuted = false,
                    playMethod =
                        if (session?.isTranscoded == true) PlayMethod.TRANSCODE
                        else PlayMethod.DIRECT_PLAY,
                    repeatMode = RepeatMode.REPEAT_NONE,
                    playbackOrder = PlaybackOrder.DEFAULT,
                ),
            )
        }
    }

    override suspend fun postPlaybackStop(
        itemId: UUID,
        positionTicks: Long,
        playedPercentage: Int,
        session: PlaybackSession?,
    ) {
        Timber.d("Sending stop $itemId")
        withContext(Dispatchers.IO) {
            ensureApi()
            when {
                playedPercentage < 10 -> {
                    database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, positionTicks)
                    database.setPlayed(jellyfinApi.userId!!, itemId, false)
                }
                playedPercentage > 90 -> {
                    database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, 0)
                    database.setPlayed(jellyfinApi.userId!!, itemId, true)
                }
                else -> {
                    database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, positionTicks)
                    database.setPlayed(jellyfinApi.userId!!, itemId, false)
                }
            }
            try {
                jellyfinApi.sessionApi.reportPlaybackStopped(
                    PlaybackStopInfo(
                        itemId = itemId,
                        playSessionId = session?.id,
                        mediaSourceId = session?.mediaSourceId,
                        positionTicks = positionTicks,
                        failed = false,
                    ),
                )
            } catch (_: Exception) {
                database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
            }
        }
    }

    override suspend fun postPlaybackProgress(
        itemId: UUID,
        positionTicks: Long,
        isPaused: Boolean,
        session: PlaybackSession?,
    ) {
        Timber.d("Posting progress of $itemId, position: $positionTicks")
        withContext(Dispatchers.IO) {
            ensureApi()
            database.setPlaybackPositionTicks(itemId, jellyfinApi.userId!!, positionTicks)
            try {
                jellyfinApi.sessionApi.reportPlaybackProgress(
                    PlaybackProgressInfo(
                        itemId = itemId,
                        playSessionId = session?.id,
                        mediaSourceId = session?.mediaSourceId,
                        canSeek = true,
                        isPaused = isPaused,
                        isMuted = false,
                        playMethod =
                            if (session?.isTranscoded == true) PlayMethod.TRANSCODE
                            else PlayMethod.DIRECT_PLAY,
                        repeatMode = RepeatMode.REPEAT_NONE,
                        playbackOrder = PlaybackOrder.DEFAULT,
                        positionTicks = positionTicks,
                    ),
                )
            } catch (_: Exception) {
                database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
            }
        }
    }

    override suspend fun markAsFavorite(itemId: UUID) {
        withContext(Dispatchers.IO) {
            ensureApi()
            database.setFavorite(jellyfinApi.userId!!, itemId, true)
            try {
                jellyfinApi.userDataApi.markFavoriteItem(itemId)
            } catch (_: Exception) {
                database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
            }
        }
    }

    override suspend fun unmarkAsFavorite(itemId: UUID) {
        withContext(Dispatchers.IO) {
            ensureApi()
            database.setFavorite(jellyfinApi.userId!!, itemId, false)
            try {
                jellyfinApi.userDataApi.unmarkFavoriteItem(itemId)
            } catch (_: Exception) {
                database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
            }
        }
    }

    override suspend fun markAsPlayed(itemId: UUID) {
        withContext(Dispatchers.IO) {
            ensureApi()
            database.setPlayed(jellyfinApi.userId!!, itemId, true)
            try {
                jellyfinApi.userDataApi.markPlayedItem(itemId)
            } catch (_: Exception) {
                database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
            }
        }
    }

    override suspend fun markAsUnplayed(itemId: UUID) {
        withContext(Dispatchers.IO) {
            ensureApi()
            database.setPlayed(jellyfinApi.userId!!, itemId, false)
            try {
                jellyfinApi.userDataApi.markUnplayedItem(itemId)
            } catch (_: Exception) {
                database.setUserDataToBeSynced(jellyfinApi.userId!!, itemId, true)
            }
        }
    }

    override fun getBaseUrl() = jellyfinApi.api.baseUrl.orEmpty()

    override suspend fun updateDeviceName(name: String) {
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.jellyfin.deviceInfo?.id?.let { id ->
                jellyfinApi.deviceApi.updateDeviceOptions(
                    id,
                    DeviceOptionsDto(0, customName = name),
                )
            }
        }
    }

    override suspend fun getUserConfiguration(): UserConfiguration =
        withContext(Dispatchers.IO) {
            ensureApi()
            jellyfinApi.userApi.getCurrentUser().content.configuration!!
        }

    override suspend fun getDownloads(): List<FindroidItem> =
        withContext(Dispatchers.IO) {
            ensureApi()
            val items = mutableListOf<FindroidItem>()
            items.addAll(
                database
                    .getMoviesByServerId(appPreferences.getValue(appPreferences.currentServer)!!)
                    .toFindroidMovies(database, jellyfinApi.userId!!),
            )
            items.addAll(
                database
                    .getShowsByServerId(appPreferences.getValue(appPreferences.currentServer)!!)
                    .toFindroidShows(database, jellyfinApi.userId!!),
            )
            items
        }

    override fun getUserId(): UUID {
        return jellyfinApi.userId!!
    }

    private companion object {
        const val UNLIMITED_BITRATE = 1_000_000_000
        const val FAVORITE_ITEMS_LIMIT = 100
        const val SEARCH_ITEMS_LIMIT = 100

        /**
         * Extra fields requested on list paths. Base fields (name, images, ratings, user data)
         * are always included; only overview/genres are added for list rendering.
         */
        val LIST_ITEM_FIELDS = listOf(ItemFields.OVERVIEW, ItemFields.GENRES)
    }
}
