package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidShow
import java.util.Locale

internal enum class TitleSort(val label: Int) {
    Library(R.string.explore_library_order),
    Title(R.string.explore_sort_title),
    Year(R.string.explore_sort_year),
    Rating(R.string.explore_sort_rating),
}

internal fun sortLibraryTitles(
    items: List<FindroidItem>,
    sort: TitleSort,
    descending: Boolean,
    unwatched: Boolean,
): List<FindroidItem> {
    val visible = if (unwatched) items.filterNot { it.played } else items
    val comparator =
        when (sort) {
            TitleSort.Library -> return if (descending) visible.asReversed() else visible
            TitleSort.Title -> compareBy<FindroidItem> { it.name.lowercase(Locale.getDefault()) }
            TitleSort.Year ->
                compareBy<FindroidItem> {
                    when (it) {
                        is FindroidMovie -> it.productionYear
                        is FindroidShow -> it.productionYear
                        else -> null
                    } ?: 0
                }
            TitleSort.Rating ->
                compareBy<FindroidItem> {
                    when (it) {
                        is FindroidMovie -> it.communityRating
                        is FindroidShow -> it.communityRating
                        else -> null
                    } ?: 0f
                }
        }
    return visible.sortedWith(if (descending) comparator.reversed() else comparator)
}

@Composable
internal fun LibrarySortControls(
    sort: TitleSort,
    descending: Boolean,
    unwatched: Boolean,
    changeSort: (TitleSort) -> Unit,
    changeDirection: () -> Unit,
    changeUnwatched: () -> Unit,
) {
    val directionLabel =
        when (sort) {
            TitleSort.Library ->
                if (descending) R.string.explore_reverse_order else R.string.explore_default_order
            TitleSort.Title -> if (descending) R.string.explore_z_to_a else R.string.explore_a_to_z
            TitleSort.Year -> if (descending) R.string.explore_newest else R.string.explore_oldest
            TitleSort.Rating ->
                if (descending) R.string.explore_highest else R.string.explore_lowest
        }
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            false,
            { changeSort(TitleSort.entries[(sort.ordinal + 1) % TitleSort.entries.size]) },
            label = { Text(stringResource(sort.label)) },
        )
        FilterChip(false, changeDirection, label = { Text(stringResource(directionLabel)) })
        FilterChip(
            unwatched,
            changeUnwatched,
            label = { Text(stringResource(R.string.explore_unwatched)) },
        )
    }
}
