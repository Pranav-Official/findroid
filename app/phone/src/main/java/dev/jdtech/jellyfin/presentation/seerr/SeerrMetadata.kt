package dev.jdtech.jellyfin.presentation.seerr

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.presentation.theme.synopsisTextStyle
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.json.JSONObject

internal fun JSONObject.entries(field: String): List<JSONObject> {
    val array = optJSONArray(field) ?: return emptyList()
    return (0 until array.length()).mapNotNull(array::optJSONObject)
}

internal fun JSONObject.text(field: String): String =
    optString(field).takeUnless { it == "null" }.orEmpty()

internal fun JSONObject.art(field: String, size: String = "w500"): String? =
    text(field)
        .takeIf { Regex("/[A-Za-z0-9_-]+\\.(jpg|png|webp)").matches(it) }
        ?.let { "https://image.tmdb.org/t/p/$size$it" }

private fun JSONObject.names(field: String) = entries(field).joinToString(", ") { it.text("name") }

private fun money(value: Long) =
    if (value > 0)
        NumberFormat.getCurrencyInstance(Locale.US)
            .apply { maximumFractionDigits = 0 }
            .format(value)
    else ""

@Composable
internal fun SeerrMetadataSummary(title: SeerrTitle) {
    val d = remember(title.metadata) { JSONObject(title.metadata) }
    val ratings =
        if (title.kind == "tv")
            d.optJSONObject("contentRatings")?.entries("results").orEmpty().map {
                it.text("iso_3166_1") to it.text("rating")
            }
        else
            d.optJSONObject("releases")?.entries("results").orEmpty().flatMap { r ->
                r.entries("release_dates").map { r.text("iso_3166_1") to it.text("certification") }
            }
    val certification =
        ratings.firstOrNull { it.first == "US" && it.second.isNotBlank() }
            ?: ratings.firstOrNull { it.second.isNotBlank() }
    val runtime = d.optInt("runtime", d.optJSONArray("episodeRunTime")?.optInt(0) ?: 0)
    val labels =
        listOfNotNull(
            certification?.second,
            if (runtime > 0) stringResource(R.string.seerr_runtime, runtime) else null,
            d.names("genres").takeIf(String::isNotBlank),
            if (d.optInt("numberOfSeasons") > 0)
                stringResource(
                    R.string.seerr_series_counts,
                    d.optInt("numberOfSeasons"),
                    d.optInt("numberOfEpisodes"),
                )
            else null,
        )
    if (labels.isNotEmpty())
        Text(labels.joinToString(" · "), style = MaterialTheme.typography.labelLarge)
    if (d.text("tagline").isNotBlank())
        Text(
            d.text("tagline"),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.titleMedium,
        )
}

@Composable
private fun Heading(id: Int) {
    Text(
        stringResource(id),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun Fact(label: String, value: String) {
    if (value.isNotBlank())
        Column(
            Modifier.fillMaxWidth().padding(vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
}

@Composable
private fun WebLink(label: String, url: String?) {
    val uri = LocalUriHandler.current
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || !url.startsWith("https://") && !url.startsWith("http://")) return
    OutlinedButton(
        onClick = {
            try {
                uri.openUri(url)
            } catch (_: Exception) {
                failed = true
            }
        },
    ) {
        Text(label)
    }
    if (failed)
        Text(stringResource(R.string.seerr_link_error), color = MaterialTheme.colorScheme.error)
}

internal interface SeerrMetadataHost {
    suspend fun details(
        connection: SeerrConnection,
        kind: String,
        id: Int,
        section: String,
        number: Int = 0,
        page: Int = 1,
    ): JSONObject

    fun open(title: SeerrTitle)
}

@Composable
private fun Resource(
    title: SeerrTitle,
    connection: SeerrConnection,
    vm: SeerrMetadataHost,
    section: String,
    id: Int = title.id,
    number: Int = 0,
    content: @Composable (JSONObject) -> Unit,
) {
    var data by remember(title.key, section, id, number) { mutableStateOf<JSONObject?>(null) }
    var error by remember(title.key, section, id, number) { mutableStateOf("") }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(title.key, connection, section, id, number, version) {
        error = ""
        try {
            data = vm.details(connection, title.kind, id, section, number)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message.orEmpty()
        }
    }
    if (error.isNotBlank())
        Column {
            Text(error, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { version++ }) { Text(stringResource(R.string.seerr_retry)) }
        }
    else if (data == null)
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
    data?.let { content(it) }
}

@Composable
private fun TitleRow(titles: List<SeerrTitle>, open: (SeerrTitle) -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(titles, key = { Pair(it.kind, it.id) }, contentType = { "title" }) { title ->
            Surface(
                onClick = { open(title) },
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.width(132.dp)) {
                    SeerrArt(title.poster, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                    Column(
                        Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(title.name, style = MaterialTheme.typography.titleSmall, maxLines = 3)
                        Text(
                            title.year,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RelatedRow(
    title: SeerrTitle,
    connection: SeerrConnection,
    vm: SeerrMetadataHost,
    section: String,
) {
    var titles by remember(title.key, section) { mutableStateOf<List<SeerrTitle>>(emptyList()) }
    var page by remember(title.key, section) { mutableIntStateOf(1) }
    var more by remember(title.key, section) { mutableStateOf(true) }
    var busy by remember(title.key, section) { mutableStateOf(false) }
    var error by remember(title.key, section) { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    LaunchedEffect(title.key, connection, section, page, retry) {
        if (!more) return@LaunchedEffect
        busy = true
        error = ""
        try {
            val data = vm.details(connection, title.kind, title.id, section, page = page)
            titles =
                (titles +
                        data.entries("results").mapNotNull {
                            it.toTitle(title.kind, connection.specials)
                        })
                    .distinctBy { it.key }
            more = page < data.optInt("totalPages", page)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message.orEmpty()
        } finally {
            busy = false
        }
    }
    if (more && !busy && error.isBlank() && titles.isNotEmpty()) {
        LaunchedEffect(list, titles) {
            snapshotFlow {
                (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= titles.size - 3
            }
                .first { it }
            page++
        }
    }
    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(titles, key = { Pair(it.kind, it.id) }, contentType = { "title" }) { t ->
            Surface(
                onClick = { vm.open(t) },
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.width(132.dp)) {
                    SeerrArt(t.poster, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                    Text(
                        t.name,
                        Modifier.padding(10.dp),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 3,
                    )
                }
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) {
        Text(error, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.seerr_retry)) }
    } else if (!busy && titles.isEmpty()) Text(stringResource(R.string.seerr_no_related))
}

@Composable
private fun PersonRow(people: List<JSONObject>, select: (JSONObject) -> Unit, photos: Boolean) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        people.forEach { p ->
            Surface(
                onClick = { select(p) },
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.width(136.dp)) {
                    if (photos)
                        SeerrArt(
                            p.art("profilePath", "w185"),
                            Modifier.fillMaxWidth().aspectRatio(1f),
                        )
                    Column(
                        Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(p.text("name"), style = MaterialTheme.typography.titleSmall)
                        Text(
                            p.text("character").ifBlank { p.text("job") },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun SeerrMetadata(title: SeerrTitle, connection: SeerrConnection, vm: SeerrMetadataHost) {
    val d = remember(title.metadata) { JSONObject(title.metadata) }
    var person by remember(title.key) { mutableStateOf<JSONObject?>(null) }
    var crewOpen by remember(title.key) { mutableStateOf(false) }
    var season by remember(title.key) { mutableStateOf<Int?>(null) }
    val credits = d.optJSONObject("credits")
    val cast = credits?.entries("cast").orEmpty()
    val crew =
        d.entries("createdBy").map { JSONObject(it.toString()).put("job", "Creator") } +
            credits?.entries("crew").orEmpty()
    val lead =
        crew
            .filter {
                it.text("job") in
                    listOf(
                        "Director",
                        "Creator",
                        "Screenplay",
                        "Writer",
                        "Producer",
                        "Original Music Composer",
                        "Director of Photography",
                    )
            }
            .take(12)
    if (lead.isNotEmpty()) {
        Heading(R.string.seerr_behind_story)
        PersonRow(lead, { person = it }, false)
    }
    if (cast.isNotEmpty()) {
        Heading(R.string.seerr_cast)
        PersonRow(cast, { person = it }, true)
    }
    if (crew.isNotEmpty()) {
        TextButton(onClick = { crewOpen = !crewOpen }) {
            Text(
                stringResource(
                    if (crewOpen) R.string.seerr_hide_crew else R.string.seerr_full_crew,
                    crew.size,
                ),
            )
        }
        if (crewOpen) PersonRow(crew, { person = it }, false)
    }
    if (d.entries("keywords").isNotEmpty()) {
        Heading(R.string.seerr_themes)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            d.entries("keywords").forEach {
                SuggestionChip(onClick = {}, label = { Text(it.text("name")) })
            }
        }
    }
    val seasons = d.entries("seasons")
    if (seasons.isNotEmpty()) {
        Heading(R.string.seerr_episodes)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            seasons.forEach { s ->
                FilterChip(
                    selected = season == s.optInt("seasonNumber"),
                    onClick = {
                        season =
                            if (season == s.optInt("seasonNumber")) null
                            else s.optInt("seasonNumber")
                    },
                    label = { Text(s.text("name")) },
                )
            }
        }
        season?.let { number ->
            Resource(title, connection, vm, "season", number = number) { s ->
                Text(s.text("overview"), style = synopsisTextStyle)
                s.entries("episodes").forEach { e ->
                    Column(
                        Modifier.padding(vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SeerrArt(e.art("stillPath"), Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        Text(
                            "${e.optInt("episodeNumber")}. ${e.text("name")}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(e.text("airDate"), style = MaterialTheme.typography.labelMedium)
                        Text(e.text("overview"), style = synopsisTextStyle)
                    }
                }
            }
        }
    }
    val videos =
        d.entries("relatedVideos")
            .filter {
                it.text("site") == "YouTube" && Regex("[A-Za-z0-9_-]{6,20}").matches(it.text("key"))
            }
            .sortedBy { if (it.text("type") == "Trailer") 0 else 1 }
    if (videos.isNotEmpty()) {
        Heading(R.string.seerr_videos)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            videos.forEach { v ->
                Column(Modifier.width(240.dp)) {
                    SeerrArt(
                        "https://i.ytimg.com/vi/${v.text("key")}/hqdefault.jpg",
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    )
                    WebLink(v.text("name"), "https://www.youtube.com/watch?v=${v.text("key")}")
                    Text(v.text("type"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    val collection = d.optJSONObject("collection")
    if (collection != null && collection.optInt("id") > 0) {
        Text(
            collection.text("name"),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 18.dp),
        )
        Resource(title, connection, vm, "collection", collection.optInt("id")) { c ->
            TitleRow(
                c.entries("parts").mapNotNull { it.toTitle("movie", connection.specials) },
                vm::open,
            )
        }
    }
    Heading(R.string.seerr_recommendations)
    RelatedRow(title, connection, vm, "recommendations")
    Heading(R.string.seerr_similar)
    RelatedRow(title, connection, vm, "similar")
    Heading(R.string.seerr_about_title)
    val facts =
        listOf(
            R.string.seerr_content_status to d.text("status"),
            R.string.seerr_release_date to d.text("releaseDate").ifBlank { d.text("firstAirDate") },
            R.string.seerr_last_aired to d.text("lastAirDate"),
            R.string.seerr_original_title to
                d.text("originalTitle").ifBlank { d.text("originalName") },
            R.string.seerr_language to
                d.text("originalLanguage")
                    .takeIf(String::isNotBlank)
                    ?.let { Locale.forLanguageTag(it).displayLanguage }
                    .orEmpty(),
            R.string.seerr_languages to
                d.entries("spokenLanguages").joinToString(", ") {
                    it.text("englishName").ifBlank { it.text("name") }
                },
            R.string.seerr_countries to d.names("productionCountries"),
            R.string.seerr_studios to d.names("productionCompanies"),
            R.string.seerr_networks to d.names("networks"),
            R.string.seerr_budget to money(d.optLong("budget")),
            R.string.seerr_revenue to money(d.optLong("revenue")),
        )
    facts.forEach { (label, value) -> Fact(stringResource(label), value) }
    Heading(R.string.seerr_ratings)
    if (d.optInt("voteCount") > 0)
        Fact(
            "TMDB",
            "${d.optDouble("voteAverage")} / 10 · ${d.optInt("voteCount")} ${stringResource(R.string.seerr_votes)}",
        )
    Resource(title, connection, vm, "ratings") { r ->
        val rt = r.optJSONObject("rt") ?: r
        if (r.optJSONObject("imdb")?.has("criticsScore") == true)
            Fact("IMDb", "${r.getJSONObject("imdb").optDouble("criticsScore")} / 10")
        if (rt.has("criticsScore"))
            Fact(stringResource(R.string.seerr_critics), "${rt.optInt("criticsScore")}%")
        if (rt.has("audienceScore"))
            Fact(stringResource(R.string.seerr_audience), "${rt.optInt("audienceScore")}%")
    }
    val providers = d.entries("watchProviders")
    if (providers.isNotEmpty()) {
        Heading(R.string.seerr_where_watch)
        var country by
            remember(title.key) {
                mutableStateOf(
                    providers
                        .firstOrNull { it.text("iso_3166_1") == Locale.getDefault().country }
                        ?.text("iso_3166_1") ?: providers.first().text("iso_3166_1"),
                )
            }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            providers.forEach { p ->
                val code = p.text("iso_3166_1")
                FilterChip(
                    country == code,
                    { country = code },
                    label = { Text(Locale.Builder().setRegion(code).build().displayCountry) },
                )
            }
        }
        providers
            .find { it.text("iso_3166_1") == country }
            ?.let { p ->
                Fact(stringResource(R.string.seerr_stream), p.names("flatrate"))
                Fact(stringResource(R.string.seerr_rent), p.names("rent"))
                Fact(stringResource(R.string.seerr_buy), p.names("buy"))
                Text("JustWatch / TMDB", style = MaterialTheme.typography.labelSmall)
                WebLink(stringResource(R.string.seerr_view_providers), p.text("link"))
            }
    }
    Heading(R.string.seerr_external_links)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WebLink("TMDB", "https://www.themoviedb.org/${title.kind}/${title.id}")
        val ext = d.optJSONObject("externalIds")
        val imdb = ext?.text("imdbId").orEmpty().ifBlank { d.text("imdbId") }
        if (imdb.isNotBlank()) WebLink("IMDb", "https://www.imdb.com/title/$imdb/")
        if ((ext?.optInt("tvdbId") ?: 0) > 0)
            WebLink("TVDB", "https://thetvdb.com/?tab=series&id=${ext!!.optInt("tvdbId")}")
        WebLink(stringResource(R.string.seerr_website), d.text("homepage"))
    }
    person?.let { p ->
        AlertDialog(
            onDismissRequest = { person = null },
            title = { Text(p.text("name")) },
            confirmButton = {
                TextButton(onClick = { person = null }) {
                    Text(stringResource(R.string.seerr_close))
                }
            },
            text = {
                Column(
                    Modifier.fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SeerrArt(p.art("profilePath"), Modifier.width(120.dp).aspectRatio(2f / 3f))
                    Resource(title, connection, vm, "person", p.optInt("id")) { info ->
                        Fact(
                            stringResource(R.string.seerr_born),
                            listOf(info.text("birthday"), info.text("placeOfBirth"))
                                .filter(String::isNotBlank)
                                .joinToString(" · "),
                        )
                        Fact(stringResource(R.string.seerr_died), info.text("deathday"))
                        Text(
                            info.text("biography").ifBlank {
                                stringResource(R.string.seerr_no_bio)
                            },
                            style = synopsisTextStyle,
                        )
                    }
                    Heading(R.string.seerr_filmography)
                    Resource(title, connection, vm, "credits", p.optInt("id")) { c ->
                        val titles =
                            (c.entries("cast") + c.entries("crew"))
                                .sortedByDescending { it.optInt("voteCount") }
                                .mapNotNull { it.toTitle(null, connection.specials) }
                                .distinctBy { it.key }
                        TitleRow(titles) {
                            person = null
                            vm.open(it)
                        }
                    }
                }
            },
        )
    }
}
