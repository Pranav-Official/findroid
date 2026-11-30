package dev.jdtech.jellyfin.presentation.seerr

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.jdtech.jellyfin.R
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

internal fun filterCount(filters: Map<String, String>) = filters.count { (k, v) ->
    v.isNotBlank() && k !in listOf("watchRegion", "certificationCountry", "sortBy")
}

private val optionNames = mutableMapOf<String, String>()
private val optionLogos = mutableMapOf<String, String>()

@Composable
internal fun SeerrFilters(
    kind: String,
    value: Map<String, String>,
    connection: SeerrConnection,
    vm: SeerrViewModel,
    close: () -> Unit,
    apply: (Map<String, String>) -> Unit,
) {
    var draft by remember { mutableStateOf(value) }
    var tab by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf(false) }
    fun update(key: String, value: String) {
        draft = if (value.isBlank()) draft - key else draft + (key to value)
    }
    val prefix = if (kind == "movie") "primaryReleaseDate" else "firstAirDate"
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp),
            ) {
                Row(
                    Modifier.padding(top = 18.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.seerr_filters),
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            stringResource(R.string.seerr_filters_active, filterCount(draft)),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    TextButton(onClick = close) { Text(stringResource(R.string.seerr_close)) }
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                            R.string.seerr_filter_story,
                            R.string.seerr_filter_ratings,
                            R.string.seerr_filter_availability,
                        )
                        .forEachIndexed { index, label ->
                            FilterChip(
                                tab == index,
                                { tab = index },
                                label = { Text(stringResource(label)) },
                            )
                        }
                }
                Column(
                    Modifier.weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when (tab) {
                        0 -> {
                            Text(
                                stringResource(R.string.seerr_sort),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            val sort =
                                listOf(
                                    "popularity.desc" to R.string.seerr_sort_popular,
                                    "vote_average.desc" to R.string.seerr_sort_rated,
                                    (if (kind == "movie") "primary_release_date.desc"
                                    else "first_air_date.desc") to R.string.seerr_sort_new,
                                    (if (kind == "movie") "primary_release_date.asc"
                                    else "first_air_date.asc") to R.string.seerr_sort_old,
                                )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                sort.forEach { (key, label) ->
                                    FilterChip(
                                        (draft["sortBy"] ?: "popularity.desc") == key,
                                        { update("sortBy", key) },
                                        label = { Text(stringResource(label)) },
                                    )
                                }
                            }
                            Text(
                                stringResource(
                                    if (kind == "movie") R.string.seerr_release_date
                                    else R.string.seerr_first_air_date,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    draft[prefix + "Gte"].orEmpty(),
                                    { update(prefix + "Gte", it) },
                                    Modifier.weight(1f),
                                    label = { Text(stringResource(R.string.seerr_from)) },
                                    placeholder = { Text("YYYY-MM-DD") },
                                    singleLine = true,
                                )
                                OutlinedTextField(
                                    draft[prefix + "Lte"].orEmpty(),
                                    { update(prefix + "Lte", it) },
                                    Modifier.weight(1f),
                                    label = { Text(stringResource(R.string.seerr_to)) },
                                    placeholder = { Text("YYYY-MM-DD") },
                                    singleLine = true,
                                )
                            }
                            Options(
                                R.string.seerr_genres,
                                kind,
                                "genres",
                                draft["genre"].orEmpty(),
                                { update("genre", it) },
                                connection,
                                vm,
                                multi = true,
                            )
                            if (kind == "tv") {
                                Text(
                                    stringResource(R.string.seerr_content_status),
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                val selected =
                                    draft["status"].orEmpty().split('|').filter(String::isNotBlank)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf(
                                            R.string.seerr_status_returning,
                                            R.string.seerr_status_planned,
                                            R.string.seerr_status_production,
                                            R.string.seerr_status_ended,
                                            R.string.seerr_status_canceled,
                                            R.string.seerr_status_pilot,
                                        )
                                        .forEachIndexed { id, label ->
                                            FilterChip(
                                                id.toString() in selected,
                                                {
                                                    update(
                                                        "status",
                                                        (if (id.toString() in selected)
                                                                selected - id.toString()
                                                            else selected + id.toString())
                                                            .joinToString("|"),
                                                    )
                                                },
                                                label = { Text(stringResource(label)) },
                                            )
                                        }
                                }
                            }
                            Options(
                                R.string.seerr_keywords,
                                kind,
                                "keywords",
                                draft["keywords"].orEmpty(),
                                { update("keywords", it) },
                                connection,
                                vm,
                                multi = true,
                                remote = true,
                            )
                            Options(
                                R.string.seerr_exclude_keywords,
                                kind,
                                "keywords",
                                draft["excludeKeywords"].orEmpty(),
                                { update("excludeKeywords", it) },
                                connection,
                                vm,
                                multi = true,
                                remote = true,
                            )
                            Options(
                                R.string.seerr_language,
                                kind,
                                "languages",
                                draft["language"].orEmpty(),
                                { update("language", it) },
                                connection,
                                vm,
                            )
                            if (kind == "movie")
                                Options(
                                    R.string.seerr_studios,
                                    kind,
                                    "company",
                                    draft["studio"].orEmpty(),
                                    { update("studio", it) },
                                    connection,
                                    vm,
                                    remote = true,
                                )
                        }
                        1 -> {
                            Options(
                                R.string.seerr_rating_country,
                                kind,
                                "regions",
                                draft["certificationCountry"] ?: "US",
                                {
                                    draft = draft - "certification" + ("certificationCountry" to it)
                                },
                                connection,
                                vm,
                            )
                            Options(
                                R.string.seerr_content_rating,
                                kind,
                                "certifications",
                                draft["certification"].orEmpty(),
                                { update("certification", it) },
                                connection,
                                vm,
                                multi = true,
                                region = draft["certificationCountry"] ?: "US",
                            )
                            NumberRange(
                                R.string.seerr_filter_runtime,
                                "withRuntime",
                                400f,
                                draft,
                                ::update,
                            )
                            NumberRange(
                                R.string.seerr_filter_score,
                                "voteAverage",
                                10f,
                                draft,
                                ::update,
                            )
                            NumberRange(
                                R.string.seerr_filter_votes,
                                "voteCount",
                                1000f,
                                draft,
                                ::update,
                            )
                        }
                        2 -> {
                            Options(
                                R.string.seerr_streaming_country,
                                kind,
                                "regions",
                                draft["watchRegion"] ?: "US",
                                { draft = draft - "watchProviders" + ("watchRegion" to it) },
                                connection,
                                vm,
                            )
                            Options(
                                R.string.seerr_streaming_services,
                                kind,
                                "providers",
                                draft["watchProviders"].orEmpty(),
                                { update("watchProviders", it) },
                                connection,
                                vm,
                                multi = true,
                                region = draft["watchRegion"] ?: "US",
                            )
                        }
                    }
                }
                if (error)
                    Text(
                        stringResource(R.string.seerr_filter_invalid),
                        color = MaterialTheme.colorScheme.error,
                    )
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OutlinedButton(
                        onClick = {
                            draft = emptyMap()
                            error = false
                        },
                    ) {
                        Text(stringResource(R.string.seerr_reset_filters))
                    }
                    Button(
                        onClick = {
                            val dates = runCatching {
                                listOf("Gte", "Lte").forEach { suffix ->
                                    draft[prefix + suffix]?.let(LocalDate::parse)
                                }
                            }
                                .isSuccess
                            val ordered =
                                draft[prefix + "Gte"].isNullOrBlank() ||
                                    draft[prefix + "Lte"].isNullOrBlank() ||
                                    draft.getValue(prefix + "Gte") <= draft.getValue(prefix + "Lte")
                            if (dates && ordered)
                                apply(
                                    (draft +
                                            (if (
                                                !draft["certification"].isNullOrBlank() &&
                                                    draft["certificationCountry"].isNullOrBlank()
                                            )
                                                mapOf("certificationCountry" to "US")
                                            else emptyMap()) +
                                            (if (
                                                !draft["watchProviders"].isNullOrBlank() &&
                                                    draft["watchRegion"].isNullOrBlank()
                                            )
                                                mapOf("watchRegion" to "US")
                                            else emptyMap()))
                                        .filterValues(String::isNotBlank),
                                )
                            else error = true
                        },
                    ) {
                        Text(stringResource(R.string.seerr_show_results))
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberRange(
    label: Int,
    prefix: String,
    maximum: Float,
    draft: Map<String, String>,
    update: (String, String) -> Unit,
) {
    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    val start = draft[prefix + "Gte"]?.toFloatOrNull() ?: 0f
    val end = draft[prefix + "Lte"]?.toFloatOrNull() ?: maximum
    Text(
        if (maximum == 10f) "${kotlin.math.round(start*10)/10} – ${kotlin.math.round(end*10)/10}"
        else "${start.toInt()} – ${end.toInt()}",
        style = MaterialTheme.typography.labelLarge,
    )
    RangeSlider(
        value = start..end,
        onValueChange = { r ->
            update(
                prefix + "Gte",
                if (r.start <= 0) ""
                else if (maximum == 10f) (kotlin.math.round(r.start * 10) / 10).toString()
                else r.start.toInt().toString(),
            )
            update(
                prefix + "Lte",
                if (r.endInclusive >= maximum) ""
                else if (maximum == 10f) (kotlin.math.round(r.endInclusive * 10) / 10).toString()
                else r.endInclusive.toInt().toString(),
            )
        },
        valueRange = 0f..maximum,
    )
}

@Composable
private fun Options(
    label: Int,
    kind: String,
    section: String,
    selected: String,
    change: (String) -> Unit,
    connection: SeerrConnection,
    vm: SeerrViewModel,
    multi: Boolean = false,
    remote: Boolean = false,
    region: String = "US",
) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var options by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val separator = if (section in listOf("providers", "certifications")) "|" else ","
    val parts = selected.split(separator).filter(String::isNotBlank)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (parts.isEmpty()) stringResource(R.string.seerr_any)
                else
                    parts.joinToString(", ") {
                        optionNames["$section:$it"]
                            ?: if (section == "regions")
                                Locale.Builder().setRegion(it).build().displayCountry
                            else if (section == "languages")
                                Locale.forLanguageTag(it).displayLanguage
                            else it
                    },
            )
        }
        if (expanded) {
            LaunchedEffect(kind, section, if (remote) query else "", region, retry) {
                if (remote && query.isBlank()) {
                    options = emptyList()
                    return@LaunchedEffect
                }
                busy = true
                error = false
                try {
                    if (remote) delay(350)
                    val data = vm.filterOptions(connection, kind, section, query, region)
                    val list =
                        if (section == "certifications")
                            data
                                .optJSONObject("certifications")
                                ?.let { c ->
                                    JSONObject()
                                        .put("results", c.optJSONArray(region))
                                        .entries("results")
                                }
                                .orEmpty()
                        else data.entries("results")
                    options = list.map { o ->
                        val id =
                            listOf("id", "iso_639_1", "iso_3166_1", "certification")
                                .firstNotNullOfOrNull { o.text(it).takeIf(String::isNotBlank) }
                                .orEmpty()
                        val name =
                            listOf("english_name", "englishName", "name", "certification")
                                .firstNotNullOfOrNull { o.text(it).takeIf(String::isNotBlank) }
                                .orEmpty()
                        optionNames["$section:$id"] = name
                        o.art("logoPath", "w92")?.let { optionLogos["$section:$id"] = it }
                        id to name
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = true
                } finally {
                    busy = false
                }
            }
            OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.seerr_find_options)) },
                singleLine = true,
            )
            if (parts.isNotEmpty())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    parts.forEach { id ->
                        InputChip(
                            true,
                            { change(parts.filter { it != id }.joinToString(separator)) },
                            label = { Text((optionNames["$section:$id"] ?: id) + " ×") },
                        )
                    }
                }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (error)
                TextButton(onClick = { retry++ }) { Text(stringResource(R.string.seerr_retry)) }
            else {
                val filtered =
                    if (remote) options else options.filter { it.second.contains(query, true) }
                FlowRow(
                    Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    filtered.forEach { (id, name) ->
                        FilterChip(
                            id in parts,
                            {
                                optionNames["$section:$id"] = name
                                change(
                                    if (multi)
                                        (if (id in parts) parts - id else parts + id).joinToString(
                                            separator,
                                        )
                                    else if (id in parts && section != "regions") "" else id,
                                )
                                if (!multi) expanded = false
                            },
                            leadingIcon =
                                optionLogos["$section:$id"]?.let { source ->
                                    { coil3.compose.AsyncImage(source, null, Modifier.size(24.dp)) }
                                },
                            label = { Text(name) },
                        )
                    }
                }
                if (filtered.isEmpty())
                    Text(
                        stringResource(
                            if (remote && query.isBlank()) R.string.seerr_type_options
                            else R.string.seerr_no_options,
                        ),
                    )
            }
        }
    }
}
