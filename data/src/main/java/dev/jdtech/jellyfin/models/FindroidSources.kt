package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable

@Immutable
interface FindroidSources {
    val sources: List<FindroidSource>
    val runtimeTicks: Long
    val trickplayInfo: Map<String, FindroidTrickplayInfo>?
}
