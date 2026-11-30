package dev.jdtech.jellyfin.presentation.player

import android.app.Activity
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.hardware.display.DisplayManager
import android.media.MediaRouter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.ui.PlayerView
import dev.jdtech.jellyfin.R
import timber.log.Timber

/** Uses Android's selected video route and observes changes to presentation-capable displays. */
internal class PlaybackDisplay(
    private val activity: Activity,
    private val onOutputChanged: (PlayerView?, String) -> Unit,
) : DisplayManager.DisplayListener {
    private val displays = activity.getSystemService(DisplayManager::class.java)
    private val routes = activity.getSystemService(MediaRouter::class.java)
    private val routeCallback =
        object : MediaRouter.SimpleCallback() {
            override fun onRouteSelected(
                router: MediaRouter,
                type: Int,
                info: MediaRouter.RouteInfo,
            ) {
                updateOutput()
            }

            override fun onRouteUnselected(
                router: MediaRouter,
                type: Int,
                info: MediaRouter.RouteInfo,
            ) {
                updateOutput()
            }

            override fun onRoutePresentationDisplayChanged(
                router: MediaRouter,
                info: MediaRouter.RouteInfo,
            ) {
                updateOutput()
            }
        }
    private var listening = false
    private var presentation: VideoPresentation? = null

    fun start() {
        if (listening) return
        listening = true
        displays.registerDisplayListener(this, Handler(Looper.getMainLooper()))
        routes.addCallback(MediaRouter.ROUTE_TYPE_LIVE_VIDEO, routeCallback)
        updateOutput()
    }

    fun stop() {
        if (!listening) return
        listening = false
        routes.removeCallback(routeCallback)
        displays.unregisterDisplayListener(this)
        closePresentation()
    }

    override fun onDisplayAdded(displayId: Int) = updateOutput()

    override fun onDisplayRemoved(displayId: Int) = updateOutput()

    override fun onDisplayChanged(displayId: Int) = updateOutput()

    private fun updateOutput() {
        if (!listening || activity.isFinishing) return
        val phoneDisplay = activity.window.decorView.display?.displayId ?: Display.DEFAULT_DISPLAY
        val selected =
            routes.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_VIDEO).presentationDisplay
        val target =
            selected?.takeIf { it.isValid && it.displayId != phoneDisplay }
                ?: displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull {
                    it.isValid && it.displayId != phoneDisplay
                }
        if (target?.displayId == presentation?.display?.displayId) return

        closePresentation()
        if (target == null) return

        val next = VideoPresentation(activity, target)
        try {
            next.show()
        } catch (e: WindowManager.InvalidDisplayException) {
            Timber.w(e, "Could not open the playback display")
            return
        } catch (e: SecurityException) {
            Timber.w(e, "Could not open the playback display")
            return
        }

        presentation = next
        next.setOnDismissListener {
            if (presentation === next) {
                presentation = null
                onOutputChanged(null, "")
            }
        }
        onOutputChanged(next.playerView, target.name)
    }

    private fun closePresentation() {
        val previous = presentation ?: return
        presentation = null
        onOutputChanged(null, "")
        previous.dismiss()
    }

    private class VideoPresentation(context: Context, display: Display) :
        Presentation(context, display) {
        lateinit var playerView: PlayerView
            private set

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(R.layout.playback_presentation)
            playerView = findViewById(R.id.presentation_player_view)
            window?.apply {
                addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                setBackgroundDrawable(ColorDrawable(Color.BLACK))
                setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                )
                WindowCompat.getInsetsController(this, decorView)
                    .hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
}
