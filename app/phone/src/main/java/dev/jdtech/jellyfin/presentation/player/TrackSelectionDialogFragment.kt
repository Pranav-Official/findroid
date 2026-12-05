package dev.jdtech.jellyfin.presentation.player

import android.app.Dialog
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.DialogFragment
import androidx.media3.common.C
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dev.jdtech.jellyfin.R as PhoneR
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.domain.getTrackNames
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import java.lang.IllegalStateException
import java.util.Locale

class TrackSelectionDialogFragment(
    private val type: @C.TrackType Int,
    private val viewModel: PlayerViewModel,
) : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val titleResource =
            when (type) {
                C.TRACK_TYPE_AUDIO -> R.string.select_audio_track
                C.TRACK_TYPE_TEXT -> R.string.select_subtitle_track
                else -> throw IllegalStateException("TrackType must be AUDIO or TEXT")
            }
        val tracksGroups =
            viewModel.player.currentTracks.groups.filter { it.type == type && it.isSupported }
        return activity?.let { activity ->
            val builder = MaterialAlertDialogBuilder(activity)
            if (type == C.TRACK_TYPE_TEXT) {
                builder.setCustomTitle(buildSubtitleHeader(activity, getString(titleResource)))
            } else {
                builder.setTitle(getString(titleResource))
            }
            builder.setSingleChoiceItems(
                arrayOf(getString(R.string.none)) +
                    tracksGroups.getTrackNames(), // Add "None" at the top of the list
                tracksGroups.indexOfFirst { it.isSelected } +
                    1, // Add 1 to the index to account for the "None" item
            ) { dialog, which ->
                viewModel.switchToTrack(
                    type,
                    which - 1, // Minus 1 to get the correct group without the "None" item. "None"
                    // becomes -1
                )
                dialog.dismiss()
            }
            builder.create()
        } ?: throw IllegalStateException("Activity cannot be null")
    }

    private fun buildSubtitleHeader(context: android.content.Context, title: String): View {
        val dp = { v: Int ->
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                v.toFloat(),
                context.resources.displayMetrics,
            ).toInt()
        }
        val ivory =
            MaterialColors.getColor(
                context,
                com.google.android.material.R.attr.colorOnSurface,
                ContextCompat.getColor(context, PhoneR.color.studio_player_ivory),
            )
        val lime =
            MaterialColors.getColor(
                context,
                androidx.appcompat.R.attr.colorPrimary,
                ContextCompat.getColor(context, PhoneR.color.studio_player_lime),
            )
        val muted =
            MaterialColors.getColor(
                context,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                0xFFCEC3DB.toInt(),
            )

        val root =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(20), dp(24), dp(8))
            }

        val titleView =
            TextView(context).apply {
                text = title
                setTextColor(ivory)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTypeface(typeface, Typeface.BOLD)
            }
        root.addView(titleView)

        val labelView =
            TextView(context).apply {
                text =
                    if (viewModel.isMpvBackend()) {
                        "Timing offset (live)"
                    } else {
                        "Timing offset (positive delay on ExoPlayer; full ± on MPV)"
                    }
                setTextColor(muted)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(10), 0, dp(6))
            }
        root.addView(labelView)

        val valueView =
            TextView(context).apply {
                setTextColor(lime)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                gravity = Gravity.CENTER
                minWidth = dp(68)
            }

        fun syncValue() {
            val sec = viewModel.uiState.value.subtitleDelayMs / 1000.0
            valueView.text = String.format(Locale.US, "%+.2fs", sec)
        }
        syncValue()

        val row =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

        fun stepButton(label: String, onClick: () -> Unit): Button =
            Button(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
                .apply {
                    text = label
                    isAllCaps = false
                    minHeight = dp(38)
                    minimumHeight = dp(38)
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                    setTextColor(ivory)
                    setOnClickListener {
                        onClick()
                        syncValue()
                    }
                }

        row.addView(stepButton("−0.25s") { viewModel.adjustSubtitleDelay(-250L) })
        row.addView(valueView)
        row.addView(stepButton("+0.25s") { viewModel.adjustSubtitleDelay(250L) })
        row.addView(
            stepButton("Reset") { viewModel.resetSubtitleDelay() }.apply {
                val lp =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    )
                lp.marginStart = dp(8)
                layoutParams = lp
            },
        )
        root.addView(row)
        return root
    }

    override fun onDestroy() {
        super.onDestroy()
        // Fix for hiding the system bars on API < 30
        activity?.window?.let {
            WindowCompat.getInsetsController(it, it.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}
