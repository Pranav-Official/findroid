package dev.jdtech.jellyfin.presentation.settings

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.SubtitleStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@HiltViewModel
class SubtitleStyleViewModel @Inject constructor(private val preferences: AppPreferences) :
    ViewModel() {
    private val mutableStyle = MutableStateFlow(preferences.getSubtitleStyle())
    val style = mutableStyle.asStateFlow()

    fun update(style: SubtitleStyle?) {
        if (mutableStyle.value == style) return
        mutableStyle.value = style
        preferences.setSubtitleStyle(style)
    }
}
