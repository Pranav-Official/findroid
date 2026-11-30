package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import dev.jdtech.jellyfin.settings.R as SettingsR

class QualitySelectionDialogFragment : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val viewModel = ViewModelProvider(requireActivity())[PlayerViewModel::class.java]
        val labels =
            arrayOf(getString(R.string.player_quality_automatic)) +
                resources.getStringArray(SettingsR.array.mobile_streaming_quality_labels)
        val choices =
            listOf<Int?>(null) +
                resources
                    .getStringArray(SettingsR.array.mobile_streaming_quality_values)
                    .map(String::toInt)

        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.player_quality)
            .setSingleChoiceItems(labels, choices.indexOf(viewModel.streamingBitrateOverride)) {
                dialog,
                which ->
                viewModel.selectStreamingQuality(choices[which])
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
    }

    override fun onDestroy() {
        super.onDestroy()
        activity?.window?.let {
            WindowCompat.getInsetsController(it, it.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}
