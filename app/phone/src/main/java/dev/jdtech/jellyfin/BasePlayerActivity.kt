package dev.jdtech.jellyfin

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.media3.session.MediaSession
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel

abstract class BasePlayerActivity : AppCompatActivity() {

    abstract val viewModel: PlayerViewModel

    private lateinit var mediaSession: MediaSession
    private var wasPip: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }

    override fun onStart() {
        super.onStart()

        mediaSession = MediaSession.Builder(this, viewModel.player).build()
    }

    override fun onResume() {
        super.onResume()

        if (wasPip) {
            wasPip = false
        } else {
            viewModel.player.playWhenReady = viewModel.playWhenReady
        }
        hideSystemUI()
    }

    override fun onPause() {
        super.onPause()

        if (isInPictureInPictureMode) {
            wasPip = true
        } else {
            viewModel.playWhenReady = viewModel.player.playWhenReady
            viewModel.player.playWhenReady = false
            viewModel.updatePlaybackProgress()
        }
    }

    override fun onStop() {
        super.onStop()

        mediaSession.release()

        if (wasPip) {
            finish()
        }
    }

    protected fun hideSystemUI() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        window.attributes =
            window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
    }

    protected fun configureInsets(playerControls: View) {
        val baseLeft = playerControls.paddingLeft
        val baseTop = playerControls.paddingTop
        val baseRight = playerControls.paddingRight
        val baseBottom = playerControls.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(playerControls) { view, windowInsets ->
            val cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(
                left = baseLeft + cutout.left,
                top = baseTop + cutout.top,
                right = baseRight + cutout.right,
                bottom = baseBottom + cutout.bottom,
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(playerControls)
    }

    protected fun configureCutoutMargins(overlayView: View) {
        val lp = overlayView.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val baseLeft = lp.leftMargin
        val baseTop = lp.topMargin
        val baseRight = lp.rightMargin
        val baseBottom = lp.bottomMargin
        ViewCompat.setOnApplyWindowInsetsListener(overlayView) { view, windowInsets ->
            val cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = baseLeft + cutout.left
                topMargin = baseTop + cutout.top
                rightMargin = baseRight + cutout.right
                bottomMargin = baseBottom + cutout.bottom
            }
            windowInsets
        }
        ViewCompat.requestApplyInsets(overlayView)
    }
}
