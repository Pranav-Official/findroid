package dev.jdtech.jellyfin

import android.app.AppOpsManager
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Rational
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.RoundedCornersTransformation
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import dev.jdtech.jellyfin.databinding.ActivityPlayerBinding
import dev.jdtech.jellyfin.player.local.mpv.MPVPlayer
import dev.jdtech.jellyfin.player.local.presentation.PlayerEvents
import dev.jdtech.jellyfin.player.local.presentation.PlayerViewModel
import dev.jdtech.jellyfin.presentation.connect.FindroidConnectClient
import dev.jdtech.jellyfin.presentation.connect.IncomingConnectEvent
import dev.jdtech.jellyfin.presentation.player.PlaybackDisplay
import dev.jdtech.jellyfin.presentation.player.QualitySelectionDialogFragment
import dev.jdtech.jellyfin.presentation.player.SpeedSelectionDialogFragment
import dev.jdtech.jellyfin.presentation.player.StyledSubtitleView
import dev.jdtech.jellyfin.presentation.player.TrackSelectionDialogFragment
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.PlayerGestureHelper
import dev.jdtech.jellyfin.utils.PreviewScrubListener
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

var isControlsLocked: Boolean = false

@AndroidEntryPoint
class PlayerActivity : BasePlayerActivity() {

    @Inject lateinit var appPreferences: AppPreferences
    @Inject lateinit var connectClient: FindroidConnectClient

    lateinit var binding: ActivityPlayerBinding
    private var lastUpNextImageUrl: String? = null
    private val playbackDisplay by lazy { PlaybackDisplay(this, ::changePlaybackDisplay) }
    private var externalPlayerView: PlayerView? = null
    private var phoneControllerTimeout = 0
    private var subtitleStyleListener: Player.Listener? = null
    private var playerGestureHelper: PlayerGestureHelper? = null
    override val viewModel: PlayerViewModel by viewModels()
    private var previewScrubListener: PreviewScrubListener? = null
    private var wasZoom: Boolean = false
    private var skipButtonTimeoutExpired: Boolean = true

    private lateinit var skipSegmentButton: Button

    private val isPipSupported by lazy {
        // Check if device has PiP feature
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return@lazy false
        }

        // Check if PiP is enabled for the app
        val appOps = getSystemService(APP_OPS_SERVICE) as AppOpsManager?
        appOps?.checkOpNoThrow(
            AppOpsManager.OPSTR_PICTURE_IN_PICTURE,
            Process.myUid(),
            packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    private val handler = Handler(Looper.getMainLooper())
    private val skipButtonTimeout = Runnable {
        if (!binding.playerView.isControllerFullyVisible) {
            skipSegmentButton.isVisible = false
            skipButtonTimeoutExpired = true
        }
    }

    private fun configureSubtitleStyle(target: PlayerView) {
        val player = viewModel.player as? ExoPlayer ?: return
        subtitleStyleListener?.let(player::removeListener)
        subtitleStyleListener = null
        val style = appPreferences.getSubtitleStyle() ?: return
        val nativeView = target.subtitleView ?: return
        val styledView = target.findViewById<StyledSubtitleView>(R.id.styled_subtitles)
        StyledSubtitleView.applyFallbackStyle(nativeView, style)
        val listener =
            object : Player.Listener {
                override fun onCues(cueGroup: CueGroup) {
                    val delayMs = viewModel.uiState.value.subtitleDelayMs.coerceAtLeast(0L)
                    val apply = Runnable {
                        val useStyledView = cueGroup.cues.all(StyledSubtitleView::canStyle)
                        styledView.isVisible = useStyledView
                        nativeView.isVisible = !useStyledView
                        styledView.setSubtitles(
                            style,
                            if (useStyledView) cueGroup.cues else emptyList(),
                        )
                    }
                    if (delayMs > 0L) {
                        handler.postDelayed(apply, delayMs)
                    } else {
                        apply.run()
                    }
                }
            }
        subtitleStyleListener = listener
        player.addListener(listener)
        listener.onCues(player.currentCues)
    }

    override fun onDestroy() {
        subtitleStyleListener?.let(viewModel.player::removeListener)
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Hilt injects the @Inject fields during super.onCreate(), so the preference is only
        // readable after that call. The theme is still applied before the layout is inflated
        // below, which is what the views and the window background read.
        setTheme(studioPlayerThemeFor(appPreferences.getValue(appPreferences.colorTheme)))

        val itemId = UUID.fromString(intent.extras!!.getString("itemId"))
        val itemKind = intent.extras!!.getString("itemKind")
        val startFromBeginning = intent.extras!!.getBoolean("startFromBeginning")
        val startPositionMs =
            intent.extras?.takeIf { it.containsKey("startPositionMs") }?.getLong("startPositionMs")

        if (!appPreferences.getValue(appPreferences.offlineMode)) {
            connectClient.startMonitoring()
        }

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        binding.playerView.player = viewModel.player
        phoneControllerTimeout = binding.playerView.controllerShowTimeoutMs
        configureSubtitleStyle(binding.playerView)
        binding.playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                if (visibility == View.GONE) {
                    hideSystemUI()
                }
            },
        )

        val playerControlsContent =
            binding.playerView.findViewById<View>(R.id.player_controls_content)
        val lockedControls = binding.playerView.findViewById<View>(R.id.locked_player_view)

        isControlsLocked = false

        configureInsets(playerControlsContent)
        configureInsets(lockedControls)

        if (appPreferences.getValue(appPreferences.playerGestures)) {
            playerGestureHelper =
                PlayerGestureHelper(
                    appPreferences,
                    this,
                    binding.playerView,
                    getSystemService(AUDIO_SERVICE) as AudioManager,
                )
        }

        binding.playerView.findViewById<View>(R.id.back_button).setOnClickListener {
            finishPlayback()
        }

        val videoNameTextView = binding.playerView.findViewById<TextView>(R.id.video_name)

        val audioButton = binding.playerView.findViewById<ImageButton>(R.id.btn_audio_track)
        val subtitleButton = binding.playerView.findViewById<ImageButton>(R.id.btn_subtitle)
        val qualityButton = binding.playerView.findViewById<ImageButton>(R.id.btn_quality)
        val speedButton = binding.playerView.findViewById<ImageButton>(R.id.btn_speed)
        skipSegmentButton = binding.playerView.findViewById(R.id.btn_skip_segment)
        configureCutoutMargins(skipSegmentButton)
        configureCutoutMargins(binding.upNextCard)
        val connectButton = binding.playerView.findViewById<ImageButton>(R.id.btn_connect)
        val pipButton = binding.playerView.findViewById<ImageButton>(R.id.btn_pip)
        val lockButton = binding.playerView.findViewById<ImageButton>(R.id.btn_lockview)
        val unlockButton = binding.playerView.findViewById<ImageButton>(R.id.btn_unlock)

        binding.btnUpNextPlay.setOnClickListener { viewModel.playUpNext() }
        binding.btnUpNextDismiss.setOnClickListener { viewModel.dismissUpNext() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { uiState ->
                        Timber.d("$uiState")
                        uiState.apply {
                            // Title
                            videoNameTextView.text = currentItemTitle

                            qualityButton.isVisible = canChangeStreamingQuality
                            qualityButton.isEnabled = !isChangingStreamingQuality
                            qualityButton.imageAlpha = if (isChangingStreamingQuality) 75 else 255

                            // Media segment (suppress duplicate Skip Outro when Up Next card is active)
                            val suppressedByUpNext =
                                upNext != null &&
                                    currentSegment?.type ==
                                        dev.jdtech.jellyfin.models.FindroidSegmentType.OUTRO
                            currentSegment
                                ?.takeUnless { suppressedByUpNext }
                                ?.let { segment ->
                                    // Skip Button - text
                                    skipSegmentButton.text = getString(currentSkipButtonStringRes)
                                    // Skip Button - visibility
                                    skipSegmentButton.isVisible = !isInPictureInPictureMode
                                    if (skipSegmentButton.isVisible) {
                                        skipButtonTimeoutExpired = false
                                        handler.removeCallbacks(skipButtonTimeout)
                                        handler.postDelayed(
                                            skipButtonTimeout,
                                            viewModel.segmentsSkipButtonDuration * 1000,
                                        )
                                    }
                                    // Skip Button - onClick
                                    skipSegmentButton.setOnClickListener {
                                        viewModel.skipSegment(segment)
                                        skipSegmentButton.isVisible = false
                                    }
                                } ?: run { skipSegmentButton.isVisible = false }

                            binding.playerView.setControllerVisibilityListener(
                                PlayerView.ControllerVisibilityListener { visibility ->
                                    if (skipButtonTimeoutExpired && currentSegment != null) {
                                        skipSegmentButton.visibility = visibility
                                    }
                                },
                            )

                            // Trickplay & Chapters
                            previewScrubListener?.let {
                                it.currentTrickplay = currentTrickplay
                                it.currentChapters = currentChapters
                            }

                            playerGestureHelper?.let { it.currentTrickplay = currentTrickplay }

                            // Up Next overlay
                            val next = upNext
                            binding.upNextCard.isVisible = next != null && !isInPictureInPictureMode
                            if (next != null) {
                                binding.upNextEyebrow.text = "UP NEXT · ${next.countdownSeconds}s"
                                binding.upNextTitle.text = next.title
                                binding.upNextSubtitle.isVisible = !next.subtitle.isNullOrBlank()
                                binding.upNextSubtitle.text = next.subtitle.orEmpty()
                                if (next.imageUrl != lastUpNextImageUrl) {
                                    lastUpNextImageUrl = next.imageUrl
                                    binding.upNextThumb.load(next.imageUrl) {
                                        crossfade(true)
                                        transformations(RoundedCornersTransformation(12f))
                                    }
                                }
                            }

                            // Chapters
                            val playerControlView =
                                findViewById<PlayerControlView>(R.id.exo_controller)
                            if (currentChapters.isNotEmpty()) {
                                val numOfChapters = currentChapters.size
                                playerControlView.setExtraAdGroupMarkers(
                                    LongArray(numOfChapters) { index ->
                                        currentChapters[index].startPosition
                                    },
                                    BooleanArray(numOfChapters) { false },
                                )
                            } else {
                                playerControlView.setExtraAdGroupMarkers(null, null)
                            }

                            // File Loaded
                            if (fileLoaded) {
                                audioButton.isEnabled = true
                                audioButton.imageAlpha = 255
                                lockButton.isEnabled = true
                                lockButton.imageAlpha = 255
                                subtitleButton.isEnabled = true
                                subtitleButton.imageAlpha = 255
                                speedButton.isEnabled = true
                                speedButton.imageAlpha = 255
                                pipButton.isEnabled = true
                                pipButton.imageAlpha = 255
                            }
                        }
                    }
                }

                launch {
                    viewModel.eventsChannelFlow.collect { event ->
                        when (event) {
                            is PlayerEvents.NavigateBack -> finishPlayback()
                            is PlayerEvents.IsPlayingChanged -> {
                                if (event.isPlaying) {
                                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                } else {
                                    window.clearFlags(
                                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                                    )
                                }

                                updateAutoPip(event.isPlaying)
                            }
                        }
                    }
                }

                launch {
                    while (true) {
                        viewModel.updatePlaybackProgress()
                        delay(5000L)
                    }
                }

                launch {
                    while (true) {
                        if (
                            appPreferences.getValue(appPreferences.playerMediaSegmentsSkipButton) ||
                                appPreferences.getValue(appPreferences.playerMediaSegmentsAutoSkip)
                        ) {
                            viewModel.updateCurrentSegment()
                        }
                        viewModel.updateUpNext()
                        delay(1000L)
                    }
                }

                launch {
                    connectClient.incoming.collect { event ->
                        when (event) {
                            is IncomingConnectEvent.Playstate -> {
                                when (event.command.lowercase()) {
                                    "pause" -> viewModel.player.pause()
                                    "unpause" -> viewModel.player.play()
                                    "playpause" -> {
                                        if (viewModel.player.isPlaying) viewModel.player.pause()
                                        else viewModel.player.play()
                                    }
                                    "stop" -> finishPlayback()
                                    "seek" -> event.seekPositionMs?.let { viewModel.player.seekTo(it) }
                                    "nexttrack" -> if (viewModel.player.hasNextMediaItem()) {
                                        viewModel.player.seekToNextMediaItem()
                                    }
                                    "previoustrack" -> if (viewModel.player.hasPreviousMediaItem()) {
                                        viewModel.player.seekToPreviousMediaItem()
                                    }
                                }
                            }
                            is IncomingConnectEvent.GeneralCommand -> {
                                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                                when (event.name.lowercase()) {
                                    "togglemute" -> {
                                        val isMuted = viewModel.player.volume == 0f
                                        viewModel.player.volume = if (isMuted) 1f else 0f
                                    }
                                    "setvolume" -> {
                                        val vol = event.arguments["Volume"]?.toIntOrNull()
                                        if (vol != null) {
                                            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                            val target = ((vol.coerceIn(0, 100) / 100f) * max).toInt()
                                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                                        }
                                    }
                                    "displaymessage" -> {
                                        val text = event.arguments["Text"] ?: event.arguments["Header"]
                                        if (!text.isNullOrBlank()) {
                                            Toast.makeText(this@PlayerActivity, text, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                            is IncomingConnectEvent.PlayItem -> Unit
                        }
                    }
                }
            }
        }

        audioButton.isEnabled = false
        audioButton.imageAlpha = 75

        lockButton.isEnabled = false
        lockButton.imageAlpha = 75

        subtitleButton.isEnabled = false
        subtitleButton.imageAlpha = 75

        speedButton.isEnabled = false
        speedButton.imageAlpha = 75

        if (isPipSupported) {
            pipButton.isEnabled = false
            pipButton.imageAlpha = 75
        } else {
            val pipSpace = binding.playerView.findViewById<Space>(R.id.space_pip)
            pipButton.isVisible = false
            pipSpace.isVisible = false
        }

        audioButton.setOnClickListener {
            TrackSelectionDialogFragment(C.TRACK_TYPE_AUDIO, viewModel)
                .show(supportFragmentManager, "trackselectiondialog")
        }

        lockButton.setOnClickListener { setControlsLocked(true) }
        unlockButton.setOnClickListener { setControlsLocked(false) }

        subtitleButton.setOnClickListener {
            TrackSelectionDialogFragment(C.TRACK_TYPE_TEXT, viewModel)
                .show(supportFragmentManager, "trackselectiondialog")
        }

        qualityButton.setOnClickListener {
            QualitySelectionDialogFragment().show(supportFragmentManager, "qualityselectiondialog")
        }

        speedButton.setOnClickListener {
            SpeedSelectionDialogFragment(viewModel)
                .show(supportFragmentManager, "speedselectiondialog")
        }

        connectButton.setOnClickListener { showConnectHandoffDialog() }

        pipButton.setOnClickListener { pictureInPicture() }

        // Set marker color
        val timeBar = binding.playerView.findViewById<DefaultTimeBar>(R.id.exo_progress)
        timeBar.setAdMarkerColor(Color.WHITE)

        val previewContainer = binding.playerView.findViewById<View>(R.id.preview_container)
        val imagePreview = binding.playerView.findViewById<ImageView>(R.id.image_preview)
        val previewTime = binding.playerView.findViewById<TextView>(R.id.preview_time)
        val previewChapter = binding.playerView.findViewById<TextView>(R.id.preview_chapter)
        previewScrubListener =
            PreviewScrubListener(
                previewContainer = previewContainer,
                scrubbingPreview = imagePreview,
                previewTime = previewTime,
                previewChapter = previewChapter,
                timeBarView = timeBar,
                player = viewModel.player,
            ).apply {
                trickplayEnabled = appPreferences.getValue(appPreferences.playerTrickplay)
            }
        timeBar.addListener(previewScrubListener!!)

        viewModel.initializePlayer(
            itemId = itemId,
            itemKind = itemKind ?: "",
            startFromBeginning = startFromBeginning,
            startPositionMs = startPositionMs,
        )
        hideSystemUI()
    }

    private fun showConnectHandoffDialog() {
        lifecycleScope.launch {
            val sessions = connectClient.refreshSessions().filter { it.supportsRemote }
            if (isFinishing || isDestroyed) return@launch
            if (sessions.isEmpty()) {
                MaterialAlertDialogBuilder(this@PlayerActivity)
                    .setTitle("Send to device")
                    .setMessage(
                        "No other controllable Findroid devices are online right now. Open Findroid on Linux or another device signed into the same account.",
                    )
                    .setPositiveButton("OK", null)
                    .show()
                return@launch
            }
            val labels =
                sessions.map { s ->
                    if (s.nowPlaying != null) "${s.deviceName} · ${s.client} (Playing)"
                    else "${s.deviceName} · ${s.client}"
                }.toTypedArray()
            MaterialAlertDialogBuilder(this@PlayerActivity)
                .setTitle("Send playback to device")
                .setItems(labels) { _, which ->
                    val target = sessions[which]
                    val currentId = viewModel.currentItemId() ?: return@setItems
                    val posMs = viewModel.player.currentPosition.coerceAtLeast(0L)
                    lifecycleScope.launch {
                        val ok = connectClient.handoffPlayback(target.id, currentId, posMs)
                        if (ok) {
                            Toast.makeText(
                                this@PlayerActivity,
                                "Sent to ${target.deviceName}",
                                Toast.LENGTH_SHORT,
                            ).show()
                            viewModel.player.pause()
                            finishPlayback()
                        } else {
                            Toast.makeText(
                                this@PlayerActivity,
                                "Could not hand off to ${target.deviceName}",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isInPictureInPictureMode) playbackDisplay.start()
    }

    override fun onStop() {
        playbackDisplay.stop()
        super.onStop()
    }

    private fun changePlaybackDisplay(external: PlayerView?, displayName: String) {
        val phone = binding.playerView
        val player = viewModel.player
        val previous = externalPlayerView ?: phone
        val target = external ?: phone
        val isRemote = external != null
        externalPlayerView = external

        val phoneVideo = phone.findViewById<View>(androidx.media3.ui.R.id.exo_content_frame)
        if (!isRemote) phoneVideo.isVisible = true
        PlayerView.switchTargetView(player, previous, target)
        configureSubtitleStyle(target)
        if (isRemote) {
            phoneVideo.isVisible = false
            phone.findViewById<View>(R.id.styled_subtitles).isVisible = false
        }

        if (playerGestureHelper?.isZoomEnabled == true) {
            (player as? MPVPlayer)?.updateZoomMode(!isRemote)
        }

        val controller = phone.findViewById<PlayerControlView>(R.id.exo_controller)
        val remoteBackground =
            MaterialColors.getColor(
                phone,
                com.google.android.material.R.attr.colorSurface,
                Color.BLACK,
            )
        phone.setBackgroundColor(if (isRemote) remoteBackground else Color.BLACK)
        phone.controllerShowTimeoutMs = if (isRemote) 0 else phoneControllerTimeout
        if (isRemote) {
            if (isControlsLocked) setControlsLocked(false)
            // The phone keeps its transport controls while the presentation owns the video surface.
            controller.player = player
        }
        phone.showController()
        phone.findViewById<TextView>(R.id.playback_display_name).apply {
            text = if (isRemote) getString(R.string.player_external_display, displayName) else ""
            isVisible = isRemote
        }
        phone.findViewById<View>(R.id.btn_lockview).isVisible = !isRemote
        phone.findViewById<View>(R.id.space_lock).isVisible = !isRemote
        phone.findViewById<View>(R.id.btn_pip).isVisible = !isRemote && isPipSupported
        phone.findViewById<View>(R.id.space_pip).isVisible = !isRemote && isPipSupported

        updateAutoPip(player.isPlaying)
    }

    private fun updateAutoPip(isPlaying: Boolean) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                isPipSupported &&
                appPreferences.getValue(appPreferences.playerPipGesture)
        ) {
            try {
                setPictureInPictureParams(pipParams(isPlaying && externalPlayerView == null))
            } catch (_: IllegalArgumentException) {}
        }
    }

    private fun setControlsLocked(locked: Boolean) {
        binding.playerView.findViewById<View>(R.id.player_controls).isVisible = !locked
        binding.playerView.findViewById<View>(R.id.locked_player_view).isVisible = locked
        requestedOrientation =
            if (locked) ActivityInfo.SCREEN_ORIENTATION_LOCKED
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        isControlsLocked = locked
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        val itemId = UUID.fromString(intent.extras!!.getString("itemId"))
        val itemKind = intent.extras!!.getString("itemKind")
        val startFromBeginning = intent.extras!!.getBoolean("startFromBeginning")
        val startPositionMs =
            intent.extras?.takeIf { it.containsKey("startPositionMs") }?.getLong("startPositionMs")

        viewModel.initializePlayer(
            itemId = itemId,
            itemKind = itemKind ?: "",
            startFromBeginning = startFromBeginning,
            startPositionMs = startPositionMs,
        )
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
                appPreferences.getValue(appPreferences.playerPipGesture) &&
                viewModel.player.isPlaying &&
                !isControlsLocked
        ) {
            pictureInPicture()
        }
    }

    private fun finishPlayback() {
        playbackDisplay.stop()
        try {
            viewModel.player.clearVideoSurfaceView(
                binding.playerView.videoSurfaceView as SurfaceView,
            )
        } catch (e: Exception) {
            Timber.e(e)
        }
        handler.removeCallbacks(skipButtonTimeout)
        finish()
    }

    private fun pipParams(
        enableAutoEnter: Boolean = viewModel.player.isPlaying,
    ): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        val width = binding.playerView.width
        val height = binding.playerView.height
        val size = viewModel.player.videoSize
        val hasVideoBounds = size.width > 0 && size.height > 0 && width > 0 && height > 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(enableAutoEnter && hasVideoBounds)
        }
        if (!hasVideoBounds) return builder.build()

        val displayAspectRatio = Rational(width, height)
        val aspectRatio =
            Rational(
                size.width.coerceAtMost((size.height * 2.39f).toInt()),
                size.height.coerceAtMost((size.width * 2.39f).toInt()),
            )

        val sourceRectHint =
            if (displayAspectRatio < aspectRatio) {
                val space =
                    ((binding.playerView.height -
                            (binding.playerView.width.toFloat() / aspectRatio.toFloat())) / 2)
                        .toInt()
                Rect(
                    0,
                    space,
                    binding.playerView.width,
                    (binding.playerView.width.toFloat() / aspectRatio.toFloat()).toInt() + space,
                )
            } else {
                val space =
                    ((binding.playerView.width -
                            (binding.playerView.height.toFloat() * aspectRatio.toFloat())) / 2)
                        .toInt()
                Rect(
                    space,
                    0,
                    (binding.playerView.height.toFloat() * aspectRatio.toFloat()).toInt() + space,
                    binding.playerView.height,
                )
            }

        return builder.setAspectRatio(aspectRatio).setSourceRectHint(sourceRectHint).build()
    }

    private fun studioPlayerThemeFor(themeId: String?): Int =
        when (themeId?.lowercase()) {
            "netflix" -> R.style.Theme_Findroid_StudioPlayer_Netflix
            "hulu" -> R.style.Theme_Findroid_StudioPlayer_Hulu
            "crunchyroll" -> R.style.Theme_Findroid_StudioPlayer_Crunchyroll
            "prime" -> R.style.Theme_Findroid_StudioPlayer_Prime
            "disney" -> R.style.Theme_Findroid_StudioPlayer_Disney
            "max" -> R.style.Theme_Findroid_StudioPlayer_Max
            "appletv" -> R.style.Theme_Findroid_StudioPlayer_AppleTv
            "mubi" -> R.style.Theme_Findroid_StudioPlayer_Mubi
            "sakura" -> R.style.Theme_Findroid_StudioPlayer_Sakura
            else -> R.style.Theme_Findroid_StudioPlayer
        }

    private fun pictureInPicture() {
        if (!isPipSupported || externalPlayerView != null) {
            return
        }

        try {
            enterPictureInPictureMode(pipParams())
        } catch (_: IllegalArgumentException) {}
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        viewModel.isInPictureInPictureMode = isInPictureInPictureMode
        when (isInPictureInPictureMode) {
            true -> {
                playbackDisplay.stop()
                binding.playerView.useController = false
                skipSegmentButton.isVisible = false
                binding.upNextCard.isVisible = false

                wasZoom = playerGestureHelper?.isZoomEnabled == true
                playerGestureHelper?.updateZoomMode(false)

                // Brightness mode Auto
                window.attributes =
                    window.attributes.apply {
                        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    }
            }

            false -> {
                binding.playerView.useController = true
                playerGestureHelper?.updateZoomMode(wasZoom)
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                    playbackDisplay.start()

                // Override auto brightness
                if (
                    appPreferences.getValue(appPreferences.playerGesturesVB) &&
                        appPreferences.getValue(appPreferences.playerGesturesBrightnessRemember)
                ) {
                    window.attributes =
                        window.attributes.apply {
                            screenBrightness =
                                appPreferences.getValue(appPreferences.playerBrightness)
                        }
                }
            }
        }
    }
}
