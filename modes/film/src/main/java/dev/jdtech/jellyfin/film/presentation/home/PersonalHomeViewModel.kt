package dev.jdtech.jellyfin.film.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.Preference
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class HomeRow {
    CONTINUE_WATCHING,
    NEXT_UP,
    RECENTLY_ADDED,
    WATCH_LATER,
}

data class PersonalHomeState(
    val profile: String? = null,
    val watchLater: List<UUID> = emptyList(),
    val rows: List<HomeRow> = HomeRow.entries,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PersonalHomeViewModel
@Inject
constructor(
    private val preferences: AppPreferences,
    database: ServerDatabaseDao,
) : ViewModel() {
    private val homeRowByName: Map<String, HomeRow> = HomeRow.entries.associateBy { it.name }

    val state =
        preferences
            .observe(preferences.currentServer)
            .flatMapLatest { serverId ->
                if (serverId == null) flowOf(null)
                else
                    database.observeServerCurrentUserId(serverId).map { userId ->
                        userId?.let { "$serverId/$it" }
                    }
            }
            .flatMapLatest { profile ->
                if (profile == null) flowOf(PersonalHomeState())
                else
                    combine(
                        preferences.observe(watchLater(profile)),
                        preferences.observe(rows(profile)),
                    ) { saved, order ->
                        val ordered =
                            order.split(',').mapNotNull { name ->
                                homeRowByName[name]
                            }
                        PersonalHomeState(
                            profile,
                            parseIds(saved),
                            (ordered + HomeRow.entries).distinct(),
                        )
                    }
                        .flowOn(Dispatchers.Default)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PersonalHomeState())

    fun toggleWatchLater(id: UUID) {
        val profile = state.value.profile ?: return
        val key = watchLater(profile)
        val saved = parseIds(preferences.getValue(key))
        val updated = if (id in saved) saved - id else listOf(id) + saved
        preferences.setValue(key, updated.joinToString(","))
    }

    fun saveRows(profile: String, order: List<HomeRow>) {
        preferences.setValue(rows(profile), order.joinToString(",") { it.name })
    }

    private fun parseIds(value: String) =
        value
            .split(',')
            .mapNotNull { token ->
                if (token.length != 36) null
                else runCatching { UUID.fromString(token) }.getOrNull()
            }

    private fun watchLater(profile: String) = Preference("watch_later/$profile", "")

    private fun rows(profile: String) = Preference("home_row_order/$profile", "")
}
