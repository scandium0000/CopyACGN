// SPDX-License-Identifier: Apache-2.0
package com.copyacgn.media.online

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Menu
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.copyacgn.data.AndroidUserDataStore
import com.copyacgn.domain.model.ContentId
import com.copyacgn.domain.model.ReadingProgress
import com.copyacgn.domain.model.ProgressPayload
import com.copyacgn.domain.playback.AnimePlaybackPlanner
import com.copyacgn.domain.playback.AnimePlaybackTarget
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.copyacgn.domain.model.PlaybackProtocol
import com.copyacgn.domain.model.PlaybackSource
import com.copyacgn.domain.playback.AnimePlaybackAttempt
import com.copyacgn.domain.playback.AnimePlaybackCoordinator
import com.copyacgn.domain.playback.AnimePlaybackResolution
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Stable native Activity + PlayerView host with lifecycle-scoped multi-line fallback. */
@OptIn(UnstableApi::class)
class AnimeOnlinePlaybackActivity : Activity() {
    private var player: ExoPlayer? = null
    private var playerView: PlayerView? = null
    private var topBar: View? = null
    private var speedButton: TextView? = null
    private var episodeTitleView: TextView? = null
    private var nativePreviousEpisodeButton: View? = null
    private var nativeNextEpisodeButton: View? = null
    private var playbackSession: AnimePlaybackSession? = null
    private var currentEpisodeIndex: Int = 0
    private var currentAttempt: AnimePlaybackAttempt? = null
    private var switchingEpisode = false
    private var progressKey: String = ""
    private var baselineResumePositionMs: Long = 0L
    private var pendingResumePositionMs: Long = 0L
    private var shouldResumeAfterStop = false
    private var currentSpeed = 1f
    private var controlsVisible = true
    private var sessionId: String? = null
    private var coordinator: AnimePlaybackCoordinator? = null
    private var currentAttemptId: Long? = null
    private var currentAttemptStarted = false
    private var resolvingNextLine = false
    private var destroyed = false
    private val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Used only once per episode to migrate older SharedPreferences checkpoints into SQLite.
    private val legacyProgressPreferences by lazy {
        getSharedPreferences(PROGRESS_PREFERENCES, MODE_PRIVATE)
    }
    private val progressHandler = Handler(Looper.getMainLooper())
    private val progressSaver = object : Runnable {
        override fun run() {
            savePlaybackProgress()
            progressHandler.postDelayed(this, PROGRESS_SAVE_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        sessionId = intent.getStringExtra(EXTRA_SESSION_ID)
        val session = sessionId?.let(AnimePlaybackSessionRegistry::get)
        if (sessionId != null && session == null) {
            Toast.makeText(this, "播放会话已失效，请返回作品详情重新播放。", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        coordinator = session?.coordinator
        playbackSession = session
        currentEpisodeIndex = session?.initialTargetIndex ?: 0
        // Prevent a fast tap on the native controls from racing the initial SQLite resume read.
        switchingEpisode = session != null
        val title = session?.title ?: intent.getStringExtra(EXTRA_TITLE)
            .orEmpty().ifBlank { "CopyACGN 在线播放" }
        progressKey = session?.progressKey ?: intent.getStringExtra(EXTRA_PROGRESS_KEY)
            ?.takeIf { it.isNotBlank() && it.length <= 512 && it.none { ch -> ch.code < 0x20 } }
            .orEmpty()
        baselineResumePositionMs = if (session == null && progressKey.isNotBlank()) {
            legacyProgressPreferences.getLong(progressKey, 0L).coerceAtLeast(0L)
        } else 0L
        pendingResumePositionMs = baselineResumePositionMs

        // Keep the previously stable Activity + PlayerView startup and create DecorView first.
        setContentView(buildPlayerLayout(title))
        bindNativeEpisodeButtons()
        // V1-B.4.3: synchronize the custom top bar with Media3's initial controller state.
        // Media3 may begin hidden without dispatching a visibility callback.
        // Establish the real initial state after PlayerView is attached.
        playerView?.let { currentPlayerView ->
            onControllerVisibilityChanged(currentPlayerView.isControllerFullyVisible)
        }

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        // Controls are shown by default, so system bars must also start visible.
        scheduleSystemBars(controlsVisible = true)

        // Tests still build the real PlayerView, but must not start a network request.
        if (intent.getBooleanExtra(EXTRA_SKIP_SOURCE_FOR_TEST, false)) return

        if (session != null) {
            playbackScope.launch {
                val savedPosition = loadSavedEpisodePosition(session.initialAttempt)
                if (!destroyed && !isFinishing) {
                    baselineResumePositionMs = savedPosition
                    pendingResumePositionMs = savedPosition
                    switchingEpisode = false
                    updateEpisodeButtonAvailability()
                    startAttempt(session.initialAttempt)
                }
            }
        } else {
            val legacySource = readLegacySource()
            if (legacySource == null) {
                Toast.makeText(this, "播放地址无效。", Toast.LENGTH_LONG).show()
                finish()
            } else {
                startSource(legacySource, attempt = null)
            }
        }
    }

    private fun readLegacySource(): PlaybackSource? {
        val rawUri = intent.getStringExtra(EXTRA_URI)?.takeIf(String::isNotBlank) ?: return null
        val parsedUri = Uri.parse(rawUri)
        if (parsedUri.scheme !in setOf("http", "https") || parsedUri.host.isNullOrBlank()) return null
        val headerPairs = intent.getStringArrayListExtra(EXTRA_HEADERS).orEmpty()
        val headers = buildMap {
            var index = 0
            while (index + 1 < headerPairs.size) {
                val name = headerPairs[index].trim()
                val value = headerPairs[index + 1]
                if (validHeader(name, value)) put(name, value)
                index += 2
            }
        }
        val protocol = runCatching {
            PlaybackProtocol.valueOf(intent.getStringExtra(EXTRA_PROTOCOL).orEmpty().uppercase())
        }.getOrDefault(PlaybackProtocol.UNKNOWN)
        return PlaybackSource(
            uri = rawUri,
            protocol = protocol,
            displayName = "直接播放源",
            mimeType = intent.getStringExtra(EXTRA_MIME_TYPE),
            requestHeaders = headers,
        )
    }

    private fun startAttempt(attempt: AnimePlaybackAttempt) {
        if (destroyed || isFinishing || coordinator?.phase == AnimePlaybackCoordinator.Phase.CLOSED) return
        startSource(attempt.source, attempt)
    }

    private fun startSource(source: PlaybackSource, attempt: AnimePlaybackAttempt?) {
        releaseCurrentPlayer()
        currentAttemptId = attempt?.id
        currentAttempt = attempt
        currentAttemptStarted = false
        // A failed line never contributes a new resume position to its replacement.
        pendingResumePositionMs = baselineResumePositionMs

        val parsedUri = Uri.parse(source.uri)
        if (parsedUri.scheme !in setOf("http", "https") || parsedUri.host.isNullOrBlank()) {
            handlePlaybackFailure(attempt, "播放地址无效。")
            return
        }
        val headers = source.requestHeaders.filter { (name, value) -> validHeader(name.trim(), value) }
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("CopyACGN/1.1 (Android Media3)")
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(false)
        val mediaItemBuilder = MediaItem.Builder()
            .setUri(parsedUri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(intent.getStringExtra(EXTRA_TITLE) ?: "CopyACGN").build())
        source.mimeType?.takeIf(String::isNotBlank)?.let(mediaItemBuilder::setMimeType)
        if (source.protocol == PlaybackProtocol.HLS) mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        val mediaItem = mediaItemBuilder.build()
        val cacheFactory = PlaybackCache.dataSourceFactory(this, httpFactory)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 120_000, 1_500, 5_000)
            .setBackBuffer(60_000, true)
            .build()
        val exoPlayer = ExoPlayer.Builder(this).setLoadControl(loadControl).build().apply {
            setSeekBackIncrementMs(SEEK_INCREMENT_MS)
            setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
            setHandleAudioBecomingNoisy(true)
            setPlaybackParameters(PlaybackParameters(currentSpeed))
        }
        player = exoPlayer
        playerView?.player = exoPlayer
        bindNativeEpisodeButtons()
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (!isCurrentCallback(attempt)) return
                handlePlaybackFailure(attempt, error.toFriendlyPlaybackMessage())
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!isCurrentCallback(attempt)) return
                if (playbackState == Player.STATE_READY) {
                    restoreSavedPosition(exoPlayer)
                    // READY proves Media3 loaded and initialized this attempt; resolution alone does not.
                    val accepted = attempt == null || coordinator?.onPlaybackStarted(attempt.id) == true
                    if (accepted) {
                        currentAttemptStarted = true
                        saveWorkLevelProgress(completed = false)
                    }
                }
                if (playbackState == Player.STATE_ENDED) {
                    saveWorkLevelProgress(completed = true)
                    clearSavedPosition(completed = true)
                }
            }
        })

        when (source.protocol) {
            PlaybackProtocol.HLS -> {
                exoPlayer.setMediaSource(HlsMediaSource.Factory(cacheFactory).createMediaSource(mediaItem))
            }
            PlaybackProtocol.PROGRESSIVE -> {
                exoPlayer.setMediaSource(ProgressiveMediaSource.Factory(cacheFactory).createMediaSource(mediaItem))
            }
            else -> {
                handlePlaybackFailure(attempt, "当前播放格式暂未接入 Media3。")
                return
            }
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    private fun isCurrentCallback(attempt: AnimePlaybackAttempt?): Boolean =
        !destroyed && currentAttemptId == attempt?.id

    private fun handlePlaybackFailure(attempt: AnimePlaybackAttempt?, message: String) {
        if (destroyed || isFinishing) return
        if (attempt == null) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            return
        }
        val activeCoordinator = coordinator ?: return
        if (!activeCoordinator.onPlaybackFailed(attempt.id, message)) {
            if (isCurrentCallback(attempt)) Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            return
        }
        releaseCurrentPlayer()
        if (resolvingNextLine) return
        resolvingNextLine = true
        Toast.makeText(
            this,
            "${attempt.candidate.line.title}不可用，正在自动尝试下一条线路。",
            Toast.LENGTH_SHORT,
        ).show()
        playbackScope.launch {
            when (val result = activeCoordinator.resolveNextPlayable()) {
                is AnimePlaybackResolution.Ready -> {
                    resolvingNextLine = false
                    if (!destroyed && !isFinishing) startAttempt(result.attempt)
                }
                is AnimePlaybackResolution.Exhausted -> {
                    resolvingNextLine = false
                    if (!destroyed) {
                        val detail = result.lastError?.takeIf(String::isNotBlank)?.let { "最后错误：$it" }.orEmpty()
                        Toast.makeText(
                            this@AnimeOnlinePlaybackActivity,
                            "已尝试全部 ${result.attemptedLines} 条线路，仍无法播放。$detail",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                AnimePlaybackResolution.Closed -> resolvingNextLine = false
                AnimePlaybackResolution.AlreadyPlaying,
                AnimePlaybackResolution.AlreadyResolving,
                -> {
                    resolvingNextLine = false
                    if (!destroyed) Toast.makeText(this@AnimeOnlinePlaybackActivity, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun restoreSavedPosition(exoPlayer: ExoPlayer) {
        if (pendingResumePositionMs <= 0L) return
        val duration = exoPlayer.duration
        if (duration == C.TIME_UNSET || duration <= 0L) return
        val saved = pendingResumePositionMs
        pendingResumePositionMs = 0L
        if (saved < (duration - RESUME_END_GUARD_MS).coerceAtLeast(0L)) {
            exoPlayer.seekTo(saved)
            Toast.makeText(this, "已恢复上次播放进度", Toast.LENGTH_SHORT).show()
        } else {
            clearSavedPosition()
        }
    }

    private fun releaseCurrentPlayer() {
        playerView?.player = null
        player?.release()
        player = null
    }

    override fun onStart() {
        super.onStart()
        progressHandler.removeCallbacks(progressSaver)
        progressHandler.postDelayed(progressSaver, PROGRESS_SAVE_INTERVAL_MS)
        if (shouldResumeAfterStop) {
            player?.play()
            shouldResumeAfterStop = false
        }
    }

    override fun onPause() {
        savePlaybackProgress()
        super.onPause()
    }

    override fun onStop() {
        shouldResumeAfterStop = player?.let {
            it.playWhenReady && it.playbackState != Player.STATE_ENDED
        } ?: false
        savePlaybackProgress()
        player?.pause()
        progressHandler.removeCallbacks(progressSaver)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) scheduleSystemBars(controlsVisible)
    }

    private fun onControllerVisibilityChanged(visible: Boolean) {
        controlsVisible = visible
        topBar?.visibility = if (visible) View.VISIBLE else View.GONE
        scheduleSystemBars(visible)
    }

    private fun scheduleSystemBars(controlsVisible: Boolean) {
        val decorView = window.decorView
        // Never query Window.insetsController during Activity.onCreate; DecorView may not exist yet.
        decorView.post {
            if (!destroyed && !isFinishing && !isDestroyed && decorView.isAttachedToWindow) {
                applySystemBars(decorView, controlsVisible)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applySystemBars(decorView: View, controlsVisible: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            decorView.windowInsetsController?.let { controller ->
                val statusBars = WindowInsets.Type.statusBars()
                val navigationBars = WindowInsets.Type.navigationBars()
                // Landscape devices place the system navigation bar on the right edge.
                // Keep it hidden while Media3 controls are visible so the settings control
                // remains inside the interactive PlayerView area. A swipe can still reveal
                // transient system bars when the user explicitly needs system navigation.
                if (controlsVisible) {
                    controller.show(statusBars)
                    controller.hide(navigationBars)
                } else {
                    controller.hide(statusBars or navigationBars)
                }
                controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    (if (controlsVisible) 0 else View.SYSTEM_UI_FLAG_FULLSCREEN)
        }
    }

    override fun onDestroy() {
        destroyed = true
        savePlaybackProgress()
        playbackScope.cancel()
        progressHandler.removeCallbacks(progressSaver)
        sessionId?.let(AnimePlaybackSessionRegistry::remove)
        coordinator?.close()
        coordinator = null
        releaseCurrentPlayer()
        playerView = null
        topBar = null
        speedButton = null
        episodeTitleView = null
        nativePreviousEpisodeButton = null
        nativeNextEpisodeButton = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    private fun buildPlayerLayout(title: String): FrameLayout {
        val root = FrameLayout(this).apply {
            contentDescription = PLAYER_SURFACE_CONTENT_DESCRIPTION
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setBackgroundColor(Color.BLACK)
        }
        val view = PlayerView(this).apply {
            useController = true
            controllerAutoShow = true
            controllerShowTimeoutMs = 4_000
            controllerHideOnTouch = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            keepScreenOn = true
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                onControllerVisibilityChanged(visibility == View.VISIBLE)
            })
        }
        playerView = view
        root.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(3), dp(10), dp(3))
            background = ColorDrawable(Color.argb(155, 0, 0, 0))
            contentDescription = PLAYER_TOP_BAR_CONTENT_DESCRIPTION
        }
        topBar = controls
        val backButton = TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            contentDescription = "返回"
            isClickable = true
            isFocusable = true
            setOnClickListener { finish() }
        }
        controls.addView(backButton, LinearLayout.LayoutParams(dp(44), dp(48)))
        val titleView = TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
        }
        episodeTitleView = titleView
        controls.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        val speed = TextView(this).apply {
            text = "1.0×"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            contentDescription = "播放速度"
            isClickable = true
            isFocusable = true
            setOnClickListener { showSpeedMenu() }
        }
        speedButton = speed
        controls.addView(speed, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))
        updateEpisodeButtonAvailability()
        root.addView(
            controls,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, dp(52), Gravity.TOP),
        )
        return root
    }

    private fun showSpeedMenu() {
        val anchor = speedButton ?: return
        val popup = PopupMenu(this, anchor)
        SUPPORTED_SPEEDS.forEachIndexed { index, speed -> popup.menu.add(Menu.NONE, index, index, "${speedLabel(speed)}×") }
        popup.setOnMenuItemClickListener { item ->
            val speed = SUPPORTED_SPEEDS.getOrNull(item.itemId) ?: return@setOnMenuItemClickListener false
            currentSpeed = speed
            player?.setPlaybackParameters(PlaybackParameters(speed))
            anchor.text = "${speedLabel(speed)}×"
            true
        }
        popup.show()
    }

    private fun bindNativeEpisodeButtons() {
        // Media3 supports both simple ImageButtons and styled amount-bearing TextViews.
        // Resolve the simple IDs first, then fall back to the corresponding amount IDs.
        // This mirrors PlayerControlView's own compatibility lookup.
        nativePreviousEpisodeButton =
            playerView?.findViewById<View>(androidx.media3.ui.R.id.exo_rew)
                ?: playerView?.findViewById<View>(androidx.media3.ui.R.id.exo_rew_with_amount)
        nativeNextEpisodeButton =
            playerView?.findViewById<View>(androidx.media3.ui.R.id.exo_ffwd)
                ?: playerView?.findViewById<View>(androidx.media3.ui.R.id.exo_ffwd_with_amount)
        nativePreviousEpisodeButton?.apply {
            contentDescription = "上一集"
            setOnClickListener { switchEpisode(-1) }
        }
        nativeNextEpisodeButton?.apply {
            contentDescription = "下一集"
            setOnClickListener { switchEpisode(1) }
        }
        updateEpisodeButtonAvailability()
    }

    private fun updateEpisodeButtonAvailability() {
        val targets = playbackSession?.episodeTargets.orEmpty()
        nativePreviousEpisodeButton?.isEnabled = playbackSession != null && !switchingEpisode && currentEpisodeIndex > 0
        nativeNextEpisodeButton?.isEnabled = playbackSession != null && !switchingEpisode && currentEpisodeIndex < targets.lastIndex
        nativePreviousEpisodeButton?.alpha = if (nativePreviousEpisodeButton?.isEnabled == true) 1f else 0.45f
        nativeNextEpisodeButton?.alpha = if (nativeNextEpisodeButton?.isEnabled == true) 1f else 0.45f
    }

    private fun switchEpisode(delta: Int) {
        val session = playbackSession ?: return
        if (switchingEpisode) return
        val targetIndex = currentEpisodeIndex + delta
        val target = session.episodeTargets.getOrNull(targetIndex)
        if (target == null) {
            Toast.makeText(this, if (delta < 0) "已经是第一集。" else "已经是最后一集。", Toast.LENGTH_SHORT).show()
            return
        }
        savePlaybackProgress()
        saveWorkLevelProgress(completed = false)
        switchingEpisode = true
        updateEpisodeButtonAvailability()
        val nextCoordinator = AnimePlaybackCoordinator(
            AnimePlaybackPlanner.candidates(session.animeStructure, session.contentId, target),
            session.resolver,
        )
        playbackScope.launch {
            when (val result = nextCoordinator.resolveNextPlayable()) {
                is AnimePlaybackResolution.Ready -> {
                    val previous = coordinator
                    coordinator = nextCoordinator
                    currentEpisodeIndex = targetIndex
                    val title = target.episode.title.ifBlank { "第 ${target.episode.number ?: targetIndex + 1} 集" }
                    episodeTitleView?.text = "${session.title.substringBeforeLast(" - ")} - $title"
                    progressKey = "${session.contentId.value}::${result.attempt.candidate.episode.id.value}"
                    val savedPosition = loadSavedEpisodePosition(result.attempt)
                    baselineResumePositionMs = savedPosition
                    pendingResumePositionMs = savedPosition
                    switchingEpisode = false
                    updateEpisodeButtonAvailability()
                    previous?.close()
                    startAttempt(result.attempt)
                }
                is AnimePlaybackResolution.Exhausted -> {
                    nextCoordinator.close()
                    switchingEpisode = false
                    updateEpisodeButtonAvailability()
                    Toast.makeText(this@AnimeOnlinePlaybackActivity, "该集暂无可用播放线路。", Toast.LENGTH_LONG).show()
                }
                AnimePlaybackResolution.Closed,
                AnimePlaybackResolution.AlreadyPlaying,
                AnimePlaybackResolution.AlreadyResolving -> {
                    nextCoordinator.close()
                    switchingEpisode = false
                    updateEpisodeButtonAvailability()
                    Toast.makeText(this@AnimeOnlinePlaybackActivity, "无法切换到该集，请重试。", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun saveWorkLevelProgress(completed: Boolean) {
        val session = playbackSession ?: return
        val attempt = currentAttempt ?: return
        if (!currentAttemptStarted && !completed) return
        val activePlayer = player
        val duration = activePlayer?.duration?.takeIf { it != C.TIME_UNSET && it > 0L }
        val position = if (completed) (duration ?: activePlayer?.currentPosition ?: 0L) else activePlayer?.currentPosition ?: 0L
        val safePosition = if (duration != null) position.coerceIn(0L, duration) else position.coerceAtLeast(0L)
        AndroidUserDataStore.get(applicationContext).saveAnimeEpisodeProgressFromPlayer(
            contentId = session.contentId.value,
            seasonId = attempt.candidate.line.id.value,
            episodeId = attempt.candidate.episode.id.value,
            positionMs = safePosition,
            durationMs = duration,
            completed = completed,
        )
        AndroidUserDataStore.get(applicationContext).saveProgressFromPlayer(
            ReadingProgress(
                contentId = session.contentId,
                updatedAtEpochMs = System.currentTimeMillis().coerceAtLeast(0L),
                payload = ProgressPayload.Anime(
                    seasonId = attempt.candidate.line.id,
                    episodeId = attempt.candidate.episode.id,
                    positionMs = safePosition,
                    durationMs = duration,
                    completed = completed,
                ),
            ),
        )
    }

    private fun validHeader(name: String, value: String): Boolean =
        name.isNotBlank() && name.length <= 128 && name.none { it == '\r' || it == '\n' } &&
            value.length <= 4_096 && value.none { it == '\r' || it == '\n' }

    private suspend fun loadSavedEpisodePosition(attempt: AnimePlaybackAttempt): Long {
        val candidate = attempt.candidate
        val store = AndroidUserDataStore.get(applicationContext)
        val legacyKey = "${candidate.contentId.value}::${candidate.episode.id.value}"
        val stored = store.getAnimeEpisodeProgress(
            candidate.contentId.value,
            candidate.line.id.value,
            candidate.episode.id.value,
        )
        if (stored != null) {
            legacyProgressPreferences.edit().remove(legacyKey).apply()
            return if (stored.completed) 0L else stored.positionMs
        }

        // Migrate the old key synchronously before removing it, so a process stop cannot lose progress.
        val legacyPosition = legacyProgressPreferences.getLong(legacyKey, 0L).coerceAtLeast(0L)
        if (legacyPosition > 0L) {
            store.saveAnimeEpisodeProgress(
                candidate.contentId.value, candidate.line.id.value, candidate.episode.id.value,
                legacyPosition, null, false,
            )
        }
        legacyProgressPreferences.edit().remove(legacyKey).apply()
        return legacyPosition
    }

    private fun savePlaybackProgress() {
        val activePlayer = player ?: return
        if (!currentAttemptStarted) return
        val attempt = currentAttempt
        if (attempt == null) {
            // Compatibility fallback for the legacy standalone URI intent; normal anime sessions use SQLite.
            if (progressKey.isNotBlank()) {
                val duration = activePlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                val position = activePlayer.currentPosition.coerceAtLeast(0L)
                val reachedEnd = activePlayer.playbackState == Player.STATE_ENDED ||
                    (duration != null && position >= (duration - RESUME_END_GUARD_MS).coerceAtLeast(0L))
                if (reachedEnd || position <= 2_000L) legacyProgressPreferences.edit().remove(progressKey).apply()
                else legacyProgressPreferences.edit().putLong(progressKey, position).apply()
                baselineResumePositionMs = if (reachedEnd || position <= 2_000L) 0L else position
            }
            return
        }
        val duration = activePlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
        val position = activePlayer.currentPosition.coerceAtLeast(0L)
        val reachedEnd = activePlayer.playbackState == Player.STATE_ENDED ||
            (duration != null && position >= (duration - RESUME_END_GUARD_MS).coerceAtLeast(0L))
        val savedPosition = if (reachedEnd || position <= 2_000L) 0L else position
        AndroidUserDataStore.get(applicationContext).saveAnimeEpisodeProgressFromPlayer(
            contentId = attempt.candidate.contentId.value,
            seasonId = attempt.candidate.line.id.value,
            episodeId = attempt.candidate.episode.id.value,
            positionMs = savedPosition,
            durationMs = duration,
            completed = reachedEnd,
        )
        baselineResumePositionMs = savedPosition
        saveWorkLevelProgress(completed = reachedEnd)
    }

    private fun clearSavedPosition(completed: Boolean = false) {
        baselineResumePositionMs = 0L
        val attempt = currentAttempt
        if (attempt == null) {
            if (progressKey.isNotBlank()) legacyProgressPreferences.edit().remove(progressKey).apply()
            return
        }
        val duration = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0L }
        AndroidUserDataStore.get(applicationContext).saveAnimeEpisodeProgressFromPlayer(
            contentId = attempt.candidate.contentId.value,
            seasonId = attempt.candidate.line.id.value,
            episodeId = attempt.candidate.episode.id.value,
            positionMs = 0L,
            durationMs = duration,
            completed = completed,
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    @VisibleForTesting
    internal fun nativeEpisodeControlsBoundForTest(): Boolean =
        nativePreviousEpisodeButton?.contentDescription == "上一集" &&
            nativeNextEpisodeButton?.contentDescription == "下一集"

    @VisibleForTesting
    internal fun customEpisodeButtonCountForTest(): Int {
        val bar = topBar as? LinearLayout ?: return 0
        return (0 until bar.childCount).count { index ->
            val text = (bar.getChildAt(index) as? TextView)?.text?.toString()
            text == "上一集" || text == "下一集"
        }
    }

    @VisibleForTesting
    internal fun setControllerVisibleForTest(visible: Boolean) {
        if (visible) playerView?.showController() else playerView?.hideController()
    }

    @VisibleForTesting
    internal fun setControllerAutoShowForTest(enabled: Boolean) {
        playerView?.setControllerAutoShow(enabled)
    }

    @VisibleForTesting
    internal fun isTopBarVisibleForTest(): Boolean = controlsVisible && topBar?.visibility == View.VISIBLE

    @VisibleForTesting
    internal fun isNavigationBarVisibleForTest(): Boolean {
        val decorView = window.decorView
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            decorView.rootWindowInsets?.isVisible(WindowInsets.Type.navigationBars()) ?: true
        } else {
            decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_HIDE_NAVIGATION == 0
        }
    }

    companion object {
        const val EXTRA_SESSION_ID = "com.copyacgn.media.online.SESSION_ID"
        const val EXTRA_URI = "com.copyacgn.media.online.URI"
        const val EXTRA_TITLE = "com.copyacgn.media.online.TITLE"
        const val EXTRA_PROTOCOL = "com.copyacgn.media.online.PROTOCOL"
        const val EXTRA_MIME_TYPE = "com.copyacgn.media.online.MIME_TYPE"
        const val EXTRA_HEADERS = "com.copyacgn.media.online.HEADERS"
        const val EXTRA_PROGRESS_KEY = "com.copyacgn.media.online.PROGRESS_KEY"
        @VisibleForTesting
        internal const val EXTRA_SKIP_SOURCE_FOR_TEST = "com.copyacgn.media.online.SKIP_SOURCE_FOR_TEST"
        const val PLAYER_SURFACE_CONTENT_DESCRIPTION = "CopyACGN 在线播放器"
        const val PLAYER_TOP_BAR_CONTENT_DESCRIPTION = "CopyACGN 播放器顶部栏"

        private const val PROGRESS_PREFERENCES = "copyacgn.online.playback.progress"
        private const val PROGRESS_SAVE_INTERVAL_MS = 5_000L
        private const val SEEK_INCREMENT_MS = 10_000L
        private const val RESUME_END_GUARD_MS = 15_000L
        private val SUPPORTED_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    }
}

private fun speedLabel(speed: Float): String = when (speed) {
    0.75f -> "0.75"
    1f -> "1.0"
    1.25f -> "1.25"
    1.5f -> "1.5"
    1.75f -> "1.75"
    2f -> "2.0"
    else -> "1.0"
}

private fun PlaybackException.toFriendlyPlaybackMessage(): String {
    val code = errorCodeName.uppercase()
    return when {
        "NETWORK_CONNECTION" in code || "TIMEOUT" in code -> "网络连接不稳定或请求超时。"
        "BAD_HTTP_STATUS" in code -> "媒体服务器暂时无法提供视频资源。"
        "DECODING_FORMAT_UNSUPPORTED" in code -> "设备暂不支持该视频的编码格式。"
        "DECODING" in code -> "视频解码失败。"
        "PARSING_MANIFEST" in code -> "播放清单无法读取。"
        "PARSING" in code -> "媒体数据格式异常。"
        else -> "播放失败（$errorCodeName）。"
    }
}
