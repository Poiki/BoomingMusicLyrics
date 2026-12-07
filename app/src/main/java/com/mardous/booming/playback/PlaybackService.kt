package com.mardous.booming.playback

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.service.media.MediaBrowserService
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.getSystemService
import androidx.core.os.postDelayed
import androidx.media.utils.MediaConstants
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder.UnshuffledShuffleOrder
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult.AcceptedResultBuilder
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.mardous.booming.BuildConfig
import com.mardous.booming.R
import com.mardous.booming.coil.CoilBitmapLoader
import com.mardous.booming.coil.PlaybackArtworkStore
import com.mardous.booming.core.appwidgets.WidgetData
import com.mardous.booming.core.appwidgets.WidgetDataSource
import com.mardous.booming.core.appwidgets.WidgetPresenter
import com.mardous.booming.core.appwidgets.state.PlaybackState
import com.mardous.booming.core.audio.AudioOutputObserver
import com.mardous.booming.core.model.queue.QueuePosition
import com.mardous.booming.data.local.MediaStoreObserver
import com.mardous.booming.data.local.ReplayGainTagExtractor
import com.mardous.booming.data.model.QueueSong
import com.mardous.booming.data.model.Song
import com.mardous.booming.data.model.network.NetworkFeature
import com.mardous.booming.data.model.network.ScrobblingService
import com.mardous.booming.data.repository.Repository
import com.mardous.booming.extensions.isBluetoothA2dpConnected
import com.mardous.booming.extensions.isBluetoothA2dpDisconnected
import com.mardous.booming.extensions.showToast
import com.mardous.booming.playback.equalizer.EqualizerManager
import com.mardous.booming.playback.library.LibraryProvider
import com.mardous.booming.playback.library.CarQueueBrowser
import com.mardous.booming.playback.library.MediaIDs
import com.mardous.booming.playback.queue.carRootChildren
import com.mardous.booming.playback.lyrics.CarLyricsMetadataPlayer
import com.mardous.booming.playback.lyrics.CarLyricsModes
import com.mardous.booming.playback.lyrics.CarLyricsArtworkStore
import com.mardous.booming.playback.lyrics.CarLyricsOverlayController
import com.mardous.booming.playback.lyrics.CurrentLyricsCoordinator
import com.mardous.booming.playback.processor.BalanceAudioProcessor
import com.mardous.booming.playback.processor.ReplayGainAudioProcessor
import com.mardous.booming.playback.renderer.AlacWorkaroundCodecSelector
import com.mardous.booming.playback.renderer.BoomingMusicRenderersFactory
import com.mardous.booming.playback.renderer.needsOffloadSpeedSupport
import com.mardous.booming.ui.screen.MainActivity
import com.mardous.booming.util.CLEAR_QUEUE_ON_COMPLETION
import com.mardous.booming.util.ENABLE_HISTORY
import com.mardous.booming.util.IGNORE_AUDIO_FOCUS
import com.mardous.booming.util.IGNORE_MEDIA_STORE
import com.mardous.booming.util.MP3_INDEX_SEEKING
import com.mardous.booming.util.PAUSE_ON_ZERO_VOLUME
import com.mardous.booming.util.PLAY_ON_STARTUP_MODE
import com.mardous.booming.util.PREFERRED_IMAGE_SIZE
import com.mardous.booming.util.PackageValidator
import com.mardous.booming.util.PlayOnStartupMode
import com.mardous.booming.util.Preferences
import com.mardous.booming.util.Preferences.requireString
import com.mardous.booming.util.QUEUE_NEXT_MODE
import com.mardous.booming.util.REWIND_WITH_BACK
import com.mardous.booming.util.SEEK_INTERVAL
import com.mardous.booming.util.STOP_WHEN_CLOSED_FROM_RECENTS
import com.mardous.booming.util.SongPlayCountHelper
import com.mardous.booming.util.USE_FOLDER_ART
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.Dispatchers.Main
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.resume
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalAtomicApi::class)
class PlaybackService :
    MediaLibraryService(),
    MediaLibrarySession.Callback,
    Player.Listener,
    AnalyticsListener,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private val serviceScope = CoroutineScope(Job() + Main)
    private val uiHandler = Handler(Looper.getMainLooper())

    private val preferences: SharedPreferences by inject()
    private val sleepTimer: SleepTimer by inject()
    private val equalizerManager: EqualizerManager by inject()
    private val audioOutputObserver: AudioOutputObserver by inject()
    private val repository: Repository by inject()
    private val currentLyricsCoordinator: CurrentLyricsCoordinator by inject()

    private val queueStateHolder: QueueStateHolder by inject()
    private val isInTimelineUpdate = AtomicBoolean(false)
    private var generateQueueJob: Job? = null

    private val libraryProvider = LibraryProvider(repository)
    private val songPlayCountHelper = SongPlayCountHelper()
    private val mediaStoreObserver = MediaStoreObserver(uiHandler) {
        repository.invalidateArtistCache()
        invalidatePlaybackArtwork()
        WidgetDataSource.invalidate()
        dispatchPlayQueue(player)
        mediaSession?.let { session ->
            listOf(MediaIDs.ROOT, MediaIDs.CAR_LIBRARY, MediaIDs.SONGS, MediaIDs.ARTISTS, MediaIDs.ALBUM_ARTISTS).forEach { parent ->
                session.notifyChildrenChanged(parent, Int.MAX_VALUE, null)
            }
        }
        mediaSession?.broadcastCustomCommand(
            SessionCommand(Playback.EVENT_MEDIA_CONTENT_CHANGED, Bundle.EMPTY),
            Bundle.EMPTY
        )
    }

    /** Ignore the transient unset duration a resumed player reports. */
    private val currentDurationMs get() = player.duration.let { if (it == C.TIME_UNSET) 0L else it }
    private val currentPositionMs get() = player.currentPosition.coerceAtLeast(0L)

    private val widgets = WidgetPresenter(this, serviceScope, object : WidgetPresenter.Playback {
        override val isPlaying get() = player.isPlaying
        override val positionMs get() = currentPositionMs
        override val durationMs get() = currentDurationMs
        override suspend fun snapshot(needs: Set<WidgetData>) = buildPlaybackState(needs)
    })

    private val playerThread = HandlerThread("Booming-ExoPlayer", Process.THREAD_PRIORITY_AUDIO)
    private val balanceProcessor: BalanceAudioProcessor by inject()
    private val replayGainProcessor: ReplayGainAudioProcessor by inject()

    private lateinit var packageValidator: PackageValidator
    private lateinit var nm: NotificationManager
    private lateinit var persistentStorage: PersistentStorage
    private lateinit var customCommands: List<CommandButton>
    private lateinit var player: AdvancedForwardingPlayer
    private lateinit var carLyricsPlayer: CarLyricsMetadataPlayer
    private lateinit var carQueueBrowser: CarQueueBrowser
    private val carRootLimits = mutableMapOf<MediaSession.ControllerInfo, Int>()
    private var queueBrowserUpdateJob: Job? = null
    private val queueBrowserParents = mutableSetOf<String>()
    private lateinit var carLyricsOverlayController: CarLyricsOverlayController
    private lateinit var artworkPreloader: PlaybackArtworkPreloader
    private var carBridgeEstablished = false
    private var carLyricsModesRestored = false
    private var mediaSession: MediaLibrarySession? = null
    private val publishedButtonLayouts = mutableMapOf<MediaSession.ControllerInfo, List<CommandButton>>()

    private var eqStateHandler: Handler = Handler(Looper.getMainLooper())

    private var errorRecoveryRetryCount = 0
    private var pausedByZeroVolume = false
    private var hasSetUnshuffledOrder = false
    private var stopIndex = -1
    private var prefetchGainJob: Job? = null

    private var headsetClickCount = 0
    private val headsetClickRunnable = Runnable {
        if (!::player.isInitialized) return@Runnable
        val count = headsetClickCount
        headsetClickCount = 0
        when (count) {
            1 -> if (player.isPlaying) player.pause() else resumePlayback()
            2 -> player.seekToNext()
            3 -> player.seekToPrevious()
        }
    }

    private fun resumePlayback() {
        when (player.playbackState) {
            Player.STATE_IDLE -> player.prepare()
            Player.STATE_ENDED -> player.seekTo(player.currentMediaItemIndex, C.TIME_UNSET)
        }
        player.play()
    }

    private var fadeOutAnimator: ValueAnimator? = null

    val isInTransientFocusLoss: Boolean
        get() = player.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS

    val isPlaying: Boolean
        get() = player.isPlaying

    private val shuffleCommand: CommandButton
        get() = if (player.shuffleModeEnabled) {
            customCommands[1]
        } else {
            customCommands[0]
        }

    private val repeatCommand: CommandButton
        get() = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> customCommands[3]
            Player.REPEAT_MODE_ONE -> customCommands[4]
            else -> customCommands[2]
        }

    private val carLyricsTitleCommand: CommandButton
        get() = carLyricsCommand(
            Playback.TOGGLE_CAR_LYRICS_TITLE,
            carLyricsOverlayController.modes.title,
            CommandButton.ICON_SUBTITLES,
            R.drawable.ic_lyrics_24dp, R.drawable.ic_lyrics_outline_24dp,
            R.string.action_hide_lyrics_title, R.string.action_show_lyrics_title
        )

    private val carLyricsArtworkCommand: CommandButton
        get() = carLyricsCommand(
            Playback.TOGGLE_CAR_LYRICS_ARTWORK,
            carLyricsOverlayController.modes.artwork,
            CommandButton.ICON_ALBUM,
            R.drawable.ic_album_filled_24dp, R.drawable.ic_album_24dp,
            R.string.action_hide_lyrics_artwork, R.string.action_show_lyrics_artwork
        )

    private fun carLyricsCommand(
        action: String,
        enabled: Boolean,
        icon: Int,
        @DrawableRes onIcon: Int,
        @DrawableRes offIcon: Int,
        @StringRes onLabel: Int,
        @StringRes offLabel: Int
    ) = CommandButton.Builder(icon)
        .setCustomIconResId(if (enabled) onIcon else offIcon)
        .setDisplayName(getString(if (enabled) onLabel else offLabel))
        .setSessionCommand(SessionCommand(action, Bundle.EMPTY))
        .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
        .build()

    private val pauseOnZeroVolume: Boolean
        get() = preferences.getBoolean(PAUSE_ON_ZERO_VOLUME, false)
    private val sequentialTimeline: Boolean
        get() = preferences.getString(QUEUE_NEXT_MODE, "1") == "1"
    private val handleAudioFocus: Boolean
        get() = preferences.getBoolean(IGNORE_AUDIO_FOCUS, false).not()
    private val maxSeekToPreviousMs: Long
        get() = if (preferences.getBoolean(REWIND_WITH_BACK, true)) REWIND_INSTEAD_PREVIOUS_MILLIS else 0
    private val seekInterval: Long
        get() = preferences.getInt(SEEK_INTERVAL, 10) * 1000L

    override fun onCreate() {
        super.onCreate()
        nm = requireNotNull(getSystemService<NotificationManager>())
        createNotificationChannel()

        packageValidator = PackageValidator(this, R.xml.allowed_media_browser_callers)

        customCommands = listOf(
            CommandButton.Builder(CommandButton.ICON_SHUFFLE_OFF)
                .setDisplayName(getString(R.string.shuffle_mode))
                .setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE, true)
                .build(),
            CommandButton.Builder(CommandButton.ICON_SHUFFLE_ON)
                .setDisplayName(getString(R.string.shuffle_mode))
                .setPlayerCommand(Player.COMMAND_SET_SHUFFLE_MODE, false)
                .build(),
            CommandButton.Builder(CommandButton.ICON_REPEAT_OFF)
                .setDisplayName(getString(R.string.repeat_mode))
                .setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE, Player.REPEAT_MODE_ALL)
                .build(),
            CommandButton.Builder(CommandButton.ICON_REPEAT_ALL)
                .setDisplayName(getString(R.string.repeat_mode))
                .setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE, Player.REPEAT_MODE_ONE)
                .build(),
            CommandButton.Builder(CommandButton.ICON_REPEAT_ONE)
                .setDisplayName(getString(R.string.repeat_mode))
                .setPlayerCommand(Player.COMMAND_SET_REPEAT_MODE, Player.REPEAT_MODE_OFF)
                .build()
        )

        playerThread.start()
        player = AdvancedForwardingPlayer(
            ExoPlayer.Builder(this)
                .setWakeMode(C.WAKE_MODE_LOCAL)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .setUsage(C.USAGE_MEDIA)
                        .build(), handleAudioFocus
                )
                .setRenderersFactory(
                    BoomingMusicRenderersFactory(this, balanceProcessor, replayGainProcessor)
                        .setEnableAudioFloatOutput(equalizerManager.loadAudioFloatOutput())
                        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                        .setMediaCodecSelector(AlacWorkaroundCodecSelector())
                        .setEnableDecoderFallback(true)
                )
                .setMediaSourceFactory(
                    DefaultMediaSourceFactory(
                        this, DefaultExtractorsFactory()
                            .setConstantBitrateSeekingEnabled(true)
                            .also {
                                if (preferences.getBoolean(MP3_INDEX_SEEKING, false)) {
                                    it.setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
                                }
                            }
                    )
                )
                .setSkipSilenceEnabled(equalizerManager.skipSilence.value)
                .setHandleAudioBecomingNoisy(true)
                .setMaxSeekToPreviousPositionMs(maxSeekToPreviousMs)
                .setSeekBackIncrementMs(seekInterval)
                .setSeekForwardIncrementMs(seekInterval)
                .setPlaybackLooper(playerThread.looper)
                .build()
        )

        player.exoPlayer.applyShuffleOrder(ImprovedShuffleOrder(0, 0, Random.nextLong()))
        player.setSequentialTimelineEnabled(sequentialTimeline)
        player.addListener(this)
        player.exoPlayer.addAnalyticsListener(this)

        carQueueBrowser = CarQueueBrowser(this, player.exoPlayer)
        carLyricsPlayer = CarLyricsMetadataPlayer(player, CarLyricsArtworkStore.placeholderUri(this)).apply {
            selectQueueItem = carQueueBrowser::select
        }
        carLyricsOverlayController = CarLyricsOverlayController(
            context = this,
            player = player,
            metadataPlayer = carLyricsPlayer,
            lyricsCoordinator = currentLyricsCoordinator,
            scope = serviceScope
        )
        artworkPreloader = PlaybackArtworkPreloader(this, player, repository, serviceScope)

        mediaSession = MediaLibrarySession.Builder(this, carLyricsPlayer, this)
            .setId(packageName)
            .setSessionActivity(createSessionActivityIntent())
            .setBitmapLoader(CacheBitmapLoader(CoilBitmapLoader(this@PlaybackService)))
            .build()

        setForegroundServiceTimeoutMs(FOREGROUND_SERVICE_TIMEOUT)
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(
                this,
                { _ -> NOTIFICATION_ID },
                CHANNEL_ID,
                R.string.playing_notification_description
            ).apply {
                setSmallIcon(R.drawable.ic_stat_music_playback)
            }
        )

        mediaStoreObserver.init(this)

        persistentStorage = PersistentStorage(this, serviceScope, player)
        persistentStorage.restoreState { items, shuffleOrder ->
            player.setMediaItems(items.mediaItems, items.startIndex, items.startPositionMs)
            player.prepare()
            if (player.shuffleModeEnabled && shuffleOrder != null) {
                player.exoPlayer.applyShuffleOrder(shuffleOrder)
            }
        }

        sleepTimer.addFinishListener { sleepParams ->
            if (player.playWhenReady && player.isPlaying) {
                if (sleepParams.pendingQuit) {
                    player.exoPlayer.pauseAtEndOfMediaItems = true
                } else {
                    if (sleepParams.fadeOut) {
                        launchMusicFadeOut(sleepParams.fadeDuration)
                    } else {
                        player.pause()
                    }
                }
            }
        }

        preferences.registerOnSharedPreferenceChangeListener(this)
        audioOutputObserver.startObserver()

        prepareEqualizerAndSoundSettings()
        registerReceivers()
        widgets.start()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if ((!isPlaybackOngoing && !isInTransientFocusLoss) ||
            preferences.getBoolean(STOP_WHEN_CLOSED_FROM_RECENTS, false)) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        widgets.stop()
        if (bluetoothConnectedRegistered) {
            unregisterReceiver(bluetoothReceiver)
            bluetoothConnectedRegistered = false
        }
        if (headsetReceiverRegistered) {
            unregisterReceiver(headsetReceiver)
            headsetReceiverRegistered = false
        }
        eqStateHandler.removeCallbacksAndMessages(null)
        uiHandler.removeCallbacks(headsetClickRunnable)
        serviceScope.cancel()
        preferences.unregisterOnSharedPreferenceChangeListener(this)
        audioOutputObserver.stopObserver()
        mediaStoreObserver.stop(this)
        artworkPreloader.release()
        carLyricsOverlayController.release()
        mediaSession?.release()
        player.removeListener(this)
        player.exoPlayer.removeAnalyticsListener(this)
        carLyricsPlayer.release()
        playerThread.quitSafely()
        equalizerManager.release()
        sleepTimer.release()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        val myPackageName = this.packageName
        val controllerPackageName = controllerInfo.packageName
        if (controllerPackageName == myPackageName ||
            controllerPackageName == MediaBrowserService.SERVICE_INTERFACE ||
            controllerPackageName == MediaSession.ControllerInfo.LEGACY_CONTROLLER_PACKAGE_NAME) {
            return mediaSession
        }
        val controllerType = controllerInfo.connectionHints.getString(CONNECTION_HINT_KEY_CONTROLLER_INFO_TYPE)
        if (controllerType == Intent.ACTION_MEDIA_BUTTON &&
            controllerPackageName == MediaSessionService.SERVICE_INTERFACE) {
            val sessionId = controllerInfo.connectionHints.getString(CONNECTION_HINT_KEY_SESSION_ID)
            if (sessionId == myPackageName) {
                return mediaSession
            }
        } else if (mediaSession?.isCarController(controllerInfo) == true ||
            packageValidator.isKnownCaller(controllerPackageName, controllerInfo.uid)) {
            return mediaSession
        }
        return null
    }

    override fun onConnectAsync(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): ListenableFuture<MediaSession.ConnectionResult> {
        val connectionResult = AcceptedResultBuilder(session, controller).build()
        val availableSessionCommands = connectionResult.availableSessionCommands.buildUpon()
        if (controller.uid == Process.myUid()) {
            availableSessionCommands.add(SessionCommand(Playback.CYCLE_REPEAT, Bundle.EMPTY))
            availableSessionCommands.add(SessionCommand(Playback.TOGGLE_SHUFFLE, Bundle.EMPTY))
            availableSessionCommands.add(SessionCommand(Playback.TOGGLE_FAVORITE, Bundle.EMPTY))
            availableSessionCommands.add(SessionCommand(Playback.RESTORE_PLAYBACK, Bundle.EMPTY))
            availableSessionCommands.add(SessionCommand(Playback.SET_UNSHUFFLED_ORDER, Bundle.EMPTY))
            availableSessionCommands.add(SessionCommand(Playback.SET_STOP_POSITION, Bundle.EMPTY))
        }
        if (BuildConfig.CAR_LYRICS_OVERLAY_ENABLED &&
            (session.isCarController(controller) || session.isMediaNotificationController(controller))) {
            availableSessionCommands.add(SessionCommand(Playback.TOGGLE_CAR_LYRICS_TITLE, Bundle.EMPTY))
            availableSessionCommands.add(SessionCommand(Playback.TOGGLE_CAR_LYRICS_ARTWORK, Bundle.EMPTY))
        }
        return Futures.immediateFuture(
            MediaSession.ConnectionResult.accept(
                availableSessionCommands.build(),
                connectionResult.availablePlayerCommands
            )
        )
    }

    override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (session.isCarController(controller)) artworkPreloader.enable()
        if (BuildConfig.CAR_LYRICS_OVERLAY_ENABLED && session.isCarController(controller)) {
            carBridgeEstablished = true
            if (!carLyricsModesRestored) {
                carLyricsModesRestored = true
                preferences.edit().remove("car_queue_artwork_mode").apply()
                carLyricsOverlayController.setModes(
                    CarLyricsModes(
                        title = preferences.getBoolean(CAR_LYRICS_TITLE_MODE, false),
                        artwork = preferences.getBoolean(CAR_LYRICS_ARTWORK_MODE, false)
                    )
                )
            }
            refreshMediaButtonCustomLayout()
            if (BuildConfig.DEBUG) {
                Log.d(
                    TAG,
                    "Car controller connected: package=${controller.packageName}, " +
                            "lyricsModes=${carLyricsOverlayController.modes}"
                )
            }
        }
    }

    override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
        publishedButtonLayouts.remove(controller)
        carRootLimits.remove(controller)
        if (BuildConfig.DEBUG && session.isCarController(controller)) {
            Log.d(
                TAG,
                "Car controller disconnected: package=${controller.packageName}, " +
                        "bridge=$carBridgeEstablished, " +
                        "lyricsModes=${carLyricsOverlayController.modes}"
            )
        }
    }

    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent
    ): Boolean {
        val ke = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        if (ke != null && (ke.keyCode == KeyEvent.KEYCODE_HEADSETHOOK || ke.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) {
            if (ke.action == KeyEvent.ACTION_DOWN && ke.repeatCount == 0) {
                headsetClickCount++
                uiHandler.removeCallbacks(headsetClickRunnable)
                if (headsetClickCount >= 3) {
                    uiHandler.post(headsetClickRunnable)
                } else {
                    uiHandler.postDelayed(headsetClickRunnable, 300)
                }
            }
            return true
        }
        return super.onMediaButtonEvent(session, controllerInfo, intent)
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        equalizerManager.setSessionId(audioSessionId)
    }

    override fun onGetLibraryRoot(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> {
        if (session.isCarController(browser)) {
            val key = MediaConstants.BROWSER_ROOT_HINTS_KEY_ROOT_CHILDREN_LIMIT
            carRootLimits[browser] = (params?.extras?.getInt(key, 0)?.takeIf { it > 0 }
                ?: browser.connectionHints.getInt(key, 4)).coerceIn(1, 8)
        }
        val outExtras = Bundle().apply {
            putBoolean(MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_SEARCH_SUPPORTED, true)
        }
        val libraryParams = LibraryParams.Builder()
            .setOffline(true)
            .setExtras(outExtras)
            .build()
        val mediaItem = MediaItem.Builder()
            .setMediaId(if (params?.isRecent == true) MediaIDs.RECENT_SONGS else MediaIDs.ROOT)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()
        return Futures.immediateFuture(LibraryResult.ofItem(mediaItem, libraryParams))
    }

    override fun onGetChildren(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        // getChildren resolves any id it is handed, so FAVORITES and HISTORY are reachable without ever
        // appearing in a root listing.
        session.denyUntrusted<ImmutableList<MediaItem>>(browser)?.let { return it }
        if (carQueueBrowser.isQueueParent(parentId)) {
            queueBrowserParents.add(parentId)
            return Futures.immediateFuture(LibraryResult.ofItemList(carQueueBrowser.children(parentId), params))
        }
        val isCar = session.isCarController(browser)
        val rootLimit = carRootLimits[browser] ?: 4
        return serviceScope.future(IO) {
            val result = runCatching {
                val children = libraryProvider.getChildren(
                    this@PlaybackService,
                    if (parentId == MediaIDs.CAR_LIBRARY) MediaIDs.ROOT else parentId,
                    forCar = isCar
                )
                when {
                    parentId == MediaIDs.ROOT && isCar -> carRootChildren(
                        children, carQueueBrowser.root, carQueueBrowser.library, rootLimit)
                    parentId == MediaIDs.CAR_LIBRARY && rootLimit == 1 -> listOf(carQueueBrowser.root) + children
                    else -> children
                }
            }
            if (result.isSuccess) {
                LibraryResult.ofItemList(result.getOrThrow(), params)
            } else {
                LibraryResult.ofError(SessionError.ERROR_UNKNOWN)
            }
        }
    }

    override fun onGetItem(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> {
        session.denyUntrusted<MediaItem>(browser)?.let { return it }
        carQueueBrowser.item(mediaId)?.let {
            return Futures.immediateFuture(LibraryResult.ofItem(it, null))
        }
        return serviceScope.future(IO) {
            val mediaItem = runCatching { libraryProvider.getItem(this@PlaybackService, mediaId) }
                .getOrDefault(MediaItem.EMPTY)
            if (mediaItem != MediaItem.EMPTY) {
                LibraryResult.ofItem(mediaItem, null)
            } else {
                LibraryResult.ofError(SessionError.ERROR_IO)
            }
        }
    }

    override fun onSearch(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        session.denyUntrusted<Void>(browser)?.let { return it }
        return serviceScope.future(IO) {
            runCatching { libraryProvider.search(browser.uid, query) }
                .onSuccess { session.notifySearchResultChanged(browser, query, it.size, params) }

            LibraryResult.ofVoid()
        }
    }

    override fun onGetSearchResult(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        session.denyUntrusted<ImmutableList<MediaItem>>(browser)?.let { return it }
        return Futures.immediateFuture(
            LibraryResult.ofItemList(libraryProvider.searchResult(browser.uid), params)
        )
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        return serviceScope.future(IO) {
            libraryProvider.resolveMediaItems(mediaItems)
        }
    }

    override fun onSetMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<MediaItemsWithStartPosition> {
        if (mediaItems.any { CarQueueBrowser.isQueueItem(it.mediaId) }) {
            if (!mediaSession.isTrustedController(controller) || mediaItems.size != 1) {
                return Futures.immediateFailedFuture(IllegalArgumentException("Invalid queue selection"))
            }
            val item = carQueueBrowser.item(mediaItems.single().mediaId)
                ?: return Futures.immediateFailedFuture(IllegalArgumentException("Queue item is no longer available"))
            return Futures.immediateFuture(MediaItemsWithStartPosition(listOf(item), 0, startPositionMs))
        }
        player.exoPlayer.let { exoPlayer ->
            if (exoPlayer.shuffleOrder !is ImprovedShuffleOrder && !hasSetUnshuffledOrder) {
                exoPlayer.applyRandomShuffleOrder()
            }

            hasSetUnshuffledOrder = false
        }
        return serviceScope.future(Main) {
            val resolved = withContext(IO) {
                mediaItems.takeIf { it.size == 1 }
                    ?.let { libraryProvider.tryToResolveComplexMediaItems(controller.uid, it) }
                    ?: MediaItemsWithStartPosition(
                        libraryProvider.resolveMediaItems(mediaItems),
                        startIndex,
                        startPositionMs
                    )
            }
            // Android Auto sends no start index, so seed the shuffle from the resolved selection.
            (player.exoPlayer.shuffleOrder as? ImprovedShuffleOrder)?.playerIndex = resolved.startIndex
            resolved
        }.also { future ->
            future.addListener({
                val result = runCatching { future.get() }.getOrNull()
                if (result != null && result.mediaItems.isNotEmpty()) {
                    this.mediaSession?.broadcastCustomCommand(
                        SessionCommand(Playback.EVENT_PLAYBACK_STARTED, Bundle.EMPTY),
                        Bundle.EMPTY
                    )
                }
            }, ContextCompat.getMainExecutor(this))
        }
    }

    private fun <T : Any> MediaSession.denyUntrusted(
        controller: MediaSession.ControllerInfo
    ): ListenableFuture<LibraryResult<T>>? =
        if (isTrustedController(controller)) null
        else Futures.immediateFuture(LibraryResult.ofError<T>(SessionError.ERROR_PERMISSION_DENIED))

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        return when (customCommand.customAction) {
            Playback.TOGGLE_SHUFFLE -> serviceScope.future(Main) {
                awaitRestoration()
                toggleShuffle()
                awaitSavedState()
                SessionResult(SessionResult.RESULT_SUCCESS, modesBundle())
            }

            Playback.CYCLE_REPEAT -> serviceScope.future(Main) {
                awaitRestoration()
                cycleRepeat()
                awaitSavedState()
                SessionResult(SessionResult.RESULT_SUCCESS, modesBundle())
            }

            Playback.TOGGLE_FAVORITE -> serviceScope.future(Main) {
                awaitRestoration()
                toggleFavorite()
                SessionResult(SessionResult.RESULT_SUCCESS)
            }

            Playback.TOGGLE_CAR_LYRICS_TITLE, Playback.TOGGLE_CAR_LYRICS_ARTWORK -> {
                val isLegacyCarBridge = session.isMediaNotificationController(controller) &&
                        carBridgeEstablished
                if (BuildConfig.CAR_LYRICS_OVERLAY_ENABLED &&
                    (session.isCarController(controller) || isLegacyCarBridge)) {
                    val modes = carLyricsOverlayController.modes.let {
                        if (customCommand.customAction == Playback.TOGGLE_CAR_LYRICS_TITLE) {
                            it.copy(title = !it.title)
                        } else {
                            it.copy(artwork = !it.artwork)
                        }
                    }
                    carLyricsOverlayController.setModes(modes)
                    preferences.edit()
                        .putBoolean(CAR_LYRICS_TITLE_MODE, modes.title)
                        .putBoolean(CAR_LYRICS_ARTWORK_MODE, modes.artwork)
                        .apply()
                    refreshMediaButtonCustomLayout()
                    Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                } else {
                    Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
                }
            }

            Playback.RESTORE_PLAYBACK -> {
                val playOnStartupMode = preferences.requireString(PLAY_ON_STARTUP_MODE, PlayOnStartupMode.NEVER)
                if (playOnStartupMode != PlayOnStartupMode.NEVER) {
                    CallbackToFutureAdapter.getFuture { completer ->
                        persistentStorage.waitForRestoration {
                            if (!player.currentTimeline.isEmpty) {
                                mediaSession?.broadcastCustomCommand(
                                    SessionCommand(
                                        Playback.EVENT_PLAYBACK_RESTORED,
                                        Bundle.EMPTY
                                    ),
                                    Bundle.EMPTY
                                )
                                completer.set(SessionResult(SessionResult.RESULT_SUCCESS))
                            } else {
                                completer.setException(IllegalStateException("Timeline is empty"))
                            }
                        }
                    }
                } else {
                    Futures.immediateFuture(SessionResult(SessionError.ERROR_INVALID_STATE))
                }
            }

            Playback.SET_UNSHUFFLED_ORDER -> {
                hasSetUnshuffledOrder = true
                with(player.exoPlayer) { applyShuffleOrder(UnshuffledShuffleOrder(mediaItemCount)) }
                Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }

            Playback.SET_STOP_POSITION -> {
                val newStopIndex = customCommand.customExtras.getInt("index", -1)
                val canceled = newStopIndex > -1 && newStopIndex == stopIndex
                if (canceled) {
                    player.exoPlayer.pauseAtEndOfMediaItems = false
                    stopIndex = -1
                } else if (newStopIndex == player.currentMediaItemIndex) {
                    player.exoPlayer.pauseAtEndOfMediaItems = true
                    stopIndex = -1
                } else {
                    player.exoPlayer.pauseAtEndOfMediaItems = false
                    stopIndex = newStopIndex
                }
                Futures.immediateFuture(
                    SessionResult(SessionResult.RESULT_SUCCESS, Bundle().apply {
                        putBoolean("canceled", canceled)
                    })
                )
            }

            else -> Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
        }
    }

    override fun onPlaybackResumption(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        isForPlayback: Boolean
    ): ListenableFuture<MediaItemsWithStartPosition> {
        if (persistentStorage.restorationState.isRestored) {
            return Futures.immediateFailedFuture(IllegalStateException("No MediaItems saved"))
        } else {
            val settableFuture = SettableFuture.create<MediaItemsWithStartPosition>()
            persistentStorage.waitForMediaItems { items, shuffleOrder ->
                if (items.mediaItems.isNotEmpty()) {
                    if (player.shuffleModeEnabled && shuffleOrder != null) {
                        player.exoPlayer.applyShuffleOrder(shuffleOrder)
                    }
                    settableFuture.set(items)
                } else {
                    settableFuture.setException(IllegalStateException("No MediaItems saved"))
                }
            }
            return settableFuture
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (player.playWhenReady && playbackState == Player.STATE_BUFFERING) {
            Log.i(TAG, "Playback buffering at ${player.currentPosition} ms")
        }
        if (player.playbackState == Player.STATE_ENDED &&
            preferences.getBoolean(CLEAR_QUEUE_ON_COMPLETION, false)) {
            player.exoPlayer.clearMediaItems()
        }
        refreshMediaButtonCustomLayout()
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        refreshMediaButtonCustomLayout()
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
            buildPlayQueue(player) { songs, position ->
                queueStateHolder.submitQueue(songs, position)
                persistentStorage.saveState(true)
            }
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        Log.i(TAG, "Play requested=$playWhenReady, changeReason=$reason")
        if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
            player.exoPlayer.pauseAtEndOfMediaItems = false
            sleepTimer.consumePendingQuit()
            if (stopIndex == player.currentMediaItemIndex) {
                stopIndex = -1
            }
        }
    }

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
        Log.i(TAG, "Playback suppression reason=$playbackSuppressionReason")
    }

    override fun onAudioUnderrun(
        eventTime: AnalyticsListener.EventTime,
        bufferSize: Int,
        bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long
    ) {
        Log.w(TAG, "Audio underrun: bufferMs=$bufferSizeMs, sinceLastFeedMs=$elapsedSinceLastFeedMs")
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            widgets.refreshPosition()
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) {
            val currentDurationMs = player.mediaMetadata.durationMs ?: 0
            if (currentDurationMs > 0) {
                if (!player.currentTimeline.isEmpty) {
                    persistentStorage.saveState()
                }
            }
        }
        songPlayCountHelper.notifyPlayStateChanged(isPlaying)
        widgets.refresh()
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        widgets.refreshModes(shuffleModeEnabled, player.repeatMode)
        refreshMediaButtonCustomLayout()
        persistentStorage.saveState()
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        widgets.refreshModes(player.shuffleModeEnabled, repeatMode)
        refreshMediaButtonCustomLayout()
        persistentStorage.saveState()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val isPlaying = player.isPlaying
        if (replayGainProcessor.mode.isOn) submitReplayGain(mediaItem)

        serviceScope.launch(IO) {
            val newSong = repository.songByMediaItem(mediaItem, ignoreBlacklist = true)

            val previousSong = songPlayCountHelper.song
            val shouldBumpPlayCount = songPlayCountHelper.shouldBumpPlayCount()
            songPlayCountHelper.notifySongChanged(newSong, isPlaying)

            val enableHistory = preferences.getBoolean(ENABLE_HISTORY, true)
            if (enableHistory && newSong != Song.emptySong && !newSong.resolvedFromFile) {
                if (preferences.getBoolean(ENABLE_HISTORY, true)) {
                    repository.upsertSongInHistory(newSong)
                }
                if (NetworkFeature.Lastfm.NowPlaying.isAvailable) {
                    launch { repository.updateNowPlaying(ScrobblingService.Lastfm, newSong) }
                }
                if (NetworkFeature.ListenBrainz.NowPlaying.isAvailable) {
                    launch { repository.updateNowPlaying(ScrobblingService.ListenBrainz, newSong) }
                }
            }
            if (enableHistory && previousSong != Song.emptySong && !previousSong.resolvedFromFile) {
                val timestampMillis = System.currentTimeMillis()
                val timestampSeconds = (timestampMillis / 1000)
                if (shouldBumpPlayCount) {
                    repository.insertOrIncrementPlayCount(
                        song = previousSong,
                        timePlayed = timestampMillis
                    )
                    if (NetworkFeature.Lastfm.Scrobbling.isAvailable) {
                        launch { repository.scrobble(ScrobblingService.Lastfm, previousSong, timestampSeconds) }
                    }
                    if (NetworkFeature.ListenBrainz.Scrobbling.isAvailable) {
                        launch { repository.scrobble(ScrobblingService.ListenBrainz, previousSong, timestampSeconds) }
                    }
                } else if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    repository.insertOrIncrementSkipCount(previousSong)
                }
            }
        }

        if (player.currentMediaItemIndex == stopIndex) {
            player.exoPlayer.pauseAtEndOfMediaItems = true
        }

        persistentStorage.saveState()
        widgets.refresh()
    }

    private fun submitReplayGain(currentItem: MediaItem? = player.currentMediaItem) {
        val uri = currentItem?.contentUri ?: return
        serviceScope.launch(IO) {
            replayGainProcessor.submitGain(uri, ReplayGainTagExtractor.getReplayGain(uri))
        }
    }

    /** Warms the next item's tags so the audio processor can peek instead of reading files. */
    private fun prefetchNextReplayGain() {
        if (!replayGainProcessor.mode.isOn) return
        val nextIndex = player.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET) return
        val uri = player.getMediaItemAt(nextIndex).contentUri ?: return
        if (ReplayGainTagExtractor.peek(uri) != null) return

        prefetchGainJob?.cancel()
        prefetchGainJob = serviceScope.launch(IO) { ReplayGainTagExtractor.getReplayGain(uri) }
    }

    override fun onPlayerError(error: PlaybackException) {
        Log.w(TAG, "Playback error: ${error.errorCodeName}")
        val nextMediaIndex = player.nextMediaItemIndex
        if (nextMediaIndex != C.INDEX_UNSET &&
            errorRecoveryRetryCount < MAX_RETRY_COUNT_AFTER_ERROR) {
            errorRecoveryRetryCount++
            player.seekToNextMediaItem()
            player.prepare()
        }
        showToast(getString(R.string.playback_error_code, error.errorCodeName))
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) ||
            events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
            events.contains(Player.EVENT_TIMELINE_CHANGED)) {
            if (player.isPlaying) errorRecoveryRetryCount = 0
            cancelSleepTimerFadeOut()
        }
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) &&
            !events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            updateEqualizerSessionState(player.isPlaying)
        }
        if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED)) {
            queueStateHolder.submitRepeatMode(player.repeatMode)
        }
        if (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
            queueStateHolder.submitShuffleMode(player.shuffleModeEnabled)
            if (!events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                dispatchPlayQueue(player)
                if (player.shuffleModeEnabled && persistentStorage.restorationState.isRestored) {
                    val exoPlayer = this.player.exoPlayer
                    // Keep the staged start index while the queue is empty.
                    if (exoPlayer.mediaItemCount > 0) {
                        exoPlayer.applyRandomShuffleOrder()
                    }
                }
            }
        }
        if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
            events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
            val isStructuralChange = events.contains(Player.EVENT_TIMELINE_CHANGED) &&
                    player.currentTimeline.windowCount != queueStateHolder.queueSize
            if (!isStructuralChange) {
                queueStateHolder.setPlayerIndex(player.currentMediaItemIndex)
            }
        }
        if (events.containsAny(
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED
            )) {
            prefetchNextReplayGain()
            invalidateQueueBrowser()
        }
        if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) invalidateQueueBrowser()
    }

    /*
    override fun onTracksChanged(tracks: Tracks) {
        var sampleRate = -1
        var channelCount = -1
        for (group in tracks.groups) {
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    if (group.isTrackSelected(i)) {
                        val format = group.getTrackFormat(i)
                        sampleRate = format.sampleRate
                        channelCount = format.channelCount
                        break
                    }
                }
            }
        }
        audioOutputObserver.updatePlaybackFormat(sampleRate, channelCount)
    }
     */

    override fun onSharedPreferenceChanged(preferences: SharedPreferences, key: String?) {
        if (key == IGNORE_MEDIA_STORE || key == USE_FOLDER_ART || key == PREFERRED_IMAGE_SIZE) {
            invalidatePlaybackArtwork()
        }
        when (key) {
            QUEUE_NEXT_MODE -> {
                player.setSequentialTimelineEnabled(sequentialTimeline)
            }

            ENABLE_HISTORY -> {
                if (!preferences.getBoolean(key, true)) {
                    serviceScope.launch(IO) {
                        repository.clearSongHistory()
                        repository.clearPlayCount()
                    }
                }
            }

            IGNORE_AUDIO_FOCUS -> {
                player.setAudioAttributes(player.audioAttributes, handleAudioFocus)
            }

            REWIND_WITH_BACK -> {
                player.exoPlayer.setMaxSeekToPreviousPositionMs(maxSeekToPreviousMs)
            }

            SEEK_INTERVAL -> {
                player.exoPlayer.setSeekBackIncrementMs(seekInterval)
                player.exoPlayer.setSeekForwardIncrementMs(seekInterval)
            }
        }
    }

    private fun toggleShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    private fun cycleRepeat() {
        player.repeatMode = nextRepeatMode(player.repeatMode)
    }

    /** A command issued before the saved state lands has nothing to act on */
    private suspend fun awaitRestoration() = suspendCancellableCoroutine { continuation ->
        persistentStorage.waitForRestoration { continuation.resume(Unit) }
    }

    /** The write is debounced */
    private suspend fun awaitSavedState() {
        persistentStorage.saveState()
        persistentStorage.awaitPendingSave()
    }

    private fun modesBundle() = Bundle().apply {
        putBoolean(Playback.EXTRA_SHUFFLE_MODE, player.shuffleModeEnabled)
        putInt(Playback.EXTRA_REPEAT_MODE, player.repeatMode)
    }

    private fun invalidatePlaybackArtwork() {
        PlaybackArtworkStore.invalidate()
        artworkPreloader.invalidate()
        carLyricsPlayer.refreshArtwork()
        invalidateQueueBrowser()
    }

    private fun invalidateQueueBrowser() {
        if (!::carQueueBrowser.isInitialized) return
        carQueueBrowser.invalidate()
        if (queueBrowserParents.isEmpty() || queueBrowserUpdateJob?.isActive == true) return
        queueBrowserUpdateJob = serviceScope.launch {
            delay(32)
            val session = mediaSession ?: return@launch
            val iterator = queueBrowserParents.iterator()
            while (iterator.hasNext()) {
                val parentId = iterator.next()
                if (session.getSubscribedControllers(parentId).isEmpty()) {
                    iterator.remove()
                } else {
                    carQueueBrowser.changedChildren(parentId)?.let { children ->
                        session.notifyChildrenChanged(parentId, children.size, null)
                    }
                }
            }
        }
    }

    private suspend fun toggleFavorite() {
        withContext(IO) {
            val song = queueStateHolder.currentSong.first()
            if (song != Song.emptySong) repository.toggleFavorite(song)
        }

        widgets.refresh()
        refreshMediaButtonCustomLayout()
        mediaSession?.broadcastCustomCommand(
            SessionCommand(Playback.EVENT_FAVORITE_CONTENT_CHANGED, Bundle.EMPTY),
            Bundle.EMPTY
        )
    }

    /** Only the fields that genuinely come from the player; the rest is [WidgetDataSource]'s. */
    private suspend fun buildPlaybackState(needs: Set<WidgetData>): PlaybackState {
        val id = player.currentMediaItem?.mediaId?.toLongOrNull()
            ?: return PlaybackState()

        val base = PlaybackState(
            isPlaying = player.isPlaying,
            songId = id,
            positionMs = currentPositionMs,
            durationMs = currentDurationMs,
            isShuffleMode = player.shuffleModeEnabled,
            repeatMode = player.repeatMode
        )
        return withContext(IO) { WidgetDataSource.enrich(this@PlaybackService, base, needs) }
    }

    private fun dispatchPlayQueue(player: Player) {
        buildPlayQueue(player) { songs, position ->
            queueStateHolder.submitQueue(songs, position)
        }
    }

    private fun buildPlayQueue(
        player: Player,
        onCompletion: (List<QueueSong>, QueuePosition) -> Unit
    ) {
        if (isInTimelineUpdate.load()) return

        generateQueueJob?.cancel()
        generateQueueJob = serviceScope.launch {
            delay(QUEUE_DEBOUNCE.milliseconds)

            val timeline = player.currentTimeline
            if (timeline.isEmpty) {
                onCompletion(emptyList(), QueuePosition.Undefined)
                return@launch
            }

            val shuffleModeEnabled = player.shuffleModeEnabled
            val currentMediaItemIndex = player.currentMediaItemIndex

            val snapshot = player.captureQueueSnapshot(
                timeline = timeline,
                currentMediaItemIndex = currentMediaItemIndex,
                shuffleMode = shuffleModeEnabled
            )
            val position = snapshot.createPosition()

            val (songs, missingMediaItems) = withContext(IO) {
                repository.songsByMediaItems(snapshot.mediaItems, ignoreBlacklist = true)
                    .let { (songs, mediaItems) -> snapshot.deriveQueueSongs(songs) to mediaItems }
            }

            val missingIds = missingMediaItems.mapTo(mutableSetOf()) { it.mediaId }
            withContext(Main) {
                if (missingIds.isNotEmpty() &&
                    isInTimelineUpdate.compareAndSet(false, newValue = true)) {
                    player.removeMediaItemsById(missingIds)
                }

                if (isInTimelineUpdate.exchange(false)) {
                    // The queue structure changed due to the removal of some elements,
                    // so the last snapshot is no longer valid; what remains now is to
                    // force a new capture to ensure consistency.
                    buildPlayQueue(player, onCompletion)
                    return@withContext
                }

                onCompletion(
                    songs,
                    position.copy(
                        current = position.getPositionForIndex(player.currentMediaItemIndex)
                    )
                )
            }
        }
    }

    private fun createSessionActivityIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun createNotificationChannel() {
        var notificationChannel = nm.getNotificationChannel(CHANNEL_ID)
        if (notificationChannel == null) {
            notificationChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.playing_notification_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.playing_notification_description)
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.O_MR1) {
                    setShowBadge(false)
                }
            }
            nm.createNotificationChannel(notificationChannel)
        }
    }

    private fun refreshMediaButtonCustomLayout() {
        mediaSession?.let { session ->
            session.connectedControllers.forEach { controllerInfo ->
                if (session.isRemoteController(controllerInfo)) {
                    updateMediaButtonPreferences(session, controllerInfo)
                }
            }
        }
    }

    private fun updateMediaButtonPreferences(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ) {
        val isLegacyCarBridge = session.isMediaNotificationController(controller) &&
                carBridgeEstablished
        val isCarLyricsController = BuildConfig.CAR_LYRICS_OVERLAY_ENABLED &&
                (session.isCarController(controller) || isLegacyCarBridge)
        val buttonLayout = buildList {
            if (isCarLyricsController) {
                // Keep these preferences through transient empty timelines; some hosts cache removal.
                add(carLyricsTitleCommand)
                add(carLyricsArtworkCommand)
            }
            if (!player.currentTimeline.isEmpty) {
                add(repeatCommand)
                add(shuffleCommand)
            }
        }
        if (publishedButtonLayouts[controller] != buttonLayout) {
            publishedButtonLayouts[controller] = buttonLayout
            session.setMediaButtonPreferences(controller, buttonLayout)
        }
    }

    private fun launchMusicFadeOut(durationMs: Long = 1000) {
        cancelSleepTimerFadeOut()

        fadeOutAnimator = ValueAnimator.ofFloat(player.volume, 0f).apply {
            duration = durationMs
            addUpdateListener { animation ->
                player.volume = animation.animatedValue as Float
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(animation: Animator) {
                    restorePlayerVolume()
                }

                override fun onAnimationEnd(animation: Animator) {
                    player.pause()
                    restorePlayerVolume()
                }
            })
        }
        fadeOutAnimator?.start()
    }

    private fun cancelSleepTimerFadeOut() {
        fadeOutAnimator?.cancel()
        fadeOutAnimator = null

        restorePlayerVolume()
    }

    private fun restorePlayerVolume() {
        player.volume = equalizerManager.volumeState.value.currentVolume
    }

    private fun prepareEqualizerAndSoundSettings() {
        serviceScope.launch {
            equalizerManager.initializeEqualizer()
        }
        serviceScope.launch {
            equalizerManager.volumeState.collect { volume ->
                cancelSleepTimerFadeOut()
                player.volume = volume.currentVolume
            }
        }
        serviceScope.launch {
            // Turning ReplayGain on must also affect the track already playing.
            equalizerManager.replayGainState.map { it.mode }.distinctUntilChanged()
                .collect { mode -> if (mode.isOn) submitReplayGain() }
        }
        serviceScope.launch {
            combine(equalizerManager.audioOffload, equalizerManager.tempoState) { enabled, tempo ->
                enabled to needsOffloadSpeedSupport(tempo.speed, tempo.actualPitch)
            }.distinctUntilChanged().collect { (audioOffloadingEnabled, needsSpeedSupport) ->
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setAudioOffloadPreferences(
                        AudioOffloadPreferences.Builder()
                            .setAudioOffloadMode(
                                if (audioOffloadingEnabled)
                                    AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
                                else AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
                            )
                            .setIsSpeedChangeSupportRequired(needsSpeedSupport)
                            .setIsGaplessSupportRequired(true)
                            .build()
                    )
                    .build()
            }
        }
        serviceScope.launch {
            equalizerManager.skipSilence.collect {
                player.exoPlayer.skipSilenceEnabled = it
            }
        }
        serviceScope.launch {
            equalizerManager.tempoState.collect {
                player.playbackParameters = PlaybackParameters(it.speed, it.actualPitch)
            }
        }
        serviceScope.launch {
            audioOutputObserver.systemVolumeState.collect { systemVolume ->
                if (pauseOnZeroVolume && persistentStorage.restorationState.isRestored) {
                    // don't handle volume changes until our player is fully restored
                    if (isPlaying && systemVolume.currentVolume <= 0f) {
                        player.pause()
                        pausedByZeroVolume = true
                    } else if (pausedByZeroVolume && systemVolume.currentVolume >= 0.1f) {
                        player.play()
                        pausedByZeroVolume = false
                    }
                }
            }
        }
    }

    private fun updateEqualizerSessionState(isPlaying: Boolean) {
        eqStateHandler.removeCallbacksAndMessages(null)
        uiHandler.removeCallbacks(headsetClickRunnable)
        if (isPlaying) {
            equalizerManager.setSessionIsActive(true)
        } else {
            eqStateHandler.postDelayed(500) {
                equalizerManager.setSessionIsActive(false)
            }
        }
    }

    private fun registerReceivers() {
        if (!bluetoothConnectedRegistered) {
            ContextCompat.registerReceiver(this, bluetoothReceiver, bluetoothConnectedIntentFilter,
                ContextCompat.RECEIVER_EXPORTED)
            bluetoothConnectedRegistered = true
        }

        if (!headsetReceiverRegistered) {
            ContextCompat.registerReceiver(this, headsetReceiver, headsetReceiverIntentFilter,
                ContextCompat.RECEIVER_EXPORTED)
            headsetReceiverRegistered = true
        }
    }

    private var bluetoothConnectedRegistered = false
    private val bluetoothConnectedIntentFilter = IntentFilter().apply {
        addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
    }
    private val bluetoothReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            when (intent?.action) {
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    when (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
                        BluetoothA2dp.STATE_CONNECTED -> if (Preferences.isResumeOnConnect(true)) {
                            player.play()
                        }
                        BluetoothA2dp.STATE_DISCONNECTED -> if (Preferences.isPauseOnDisconnect(true)) {
                            player.pause()
                        }
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED ->
                    if (context.isBluetoothA2dpConnected() && Preferences.isResumeOnConnect(true)) {
                        player.play()
                    }
                BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                    if (context.isBluetoothA2dpDisconnected() && Preferences.isPauseOnDisconnect(true)) {
                        player.pause()
                    }
            }
        }
    }

    private var receivedHeadsetConnected = false
    private var headsetReceiverRegistered = false
    private val headsetReceiverIntentFilter = IntentFilter(Intent.ACTION_HEADSET_PLUG)
    private val headsetReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (Intent.ACTION_HEADSET_PLUG == intent.action && !isInitialStickyBroadcast) {
                when (intent.getIntExtra("state", -1)) {
                    0 -> if (Preferences.isPauseOnDisconnect(false)) {
                        player.pause()
                    }
                    // Check whether the current song is empty which means the playing queue hasn't restored yet
                    1 -> if (Preferences.isResumeOnConnect(false)) {
                        if (player.currentMediaItem != null) {
                            player.play()
                        } else {
                            receivedHeadsetConnected = true
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val PACKAGE_NAME = "com.mardous.booming"

        const val ACTION_PLAY_SONG = "$PACKAGE_NAME.action.ACTION_PLAY_SONG"
        const val EXTRA_SONG_ID = "$PACKAGE_NAME.extra.SONG_ID"
        const val EXTRA_SONG_SOURCE = "$PACKAGE_NAME.extra.SONG_SOURCE"

        private const val NOTIFICATION_ID = 1
        private const val CHANNEL_ID = "playing_notification"

        private const val TAG = "PlaybackService"
        private const val CAR_LYRICS_TITLE_MODE = "car_lyrics_title_mode"
        private const val CAR_LYRICS_ARTWORK_MODE = "car_lyrics_artwork_mode"

        private const val MAX_RETRY_COUNT_AFTER_ERROR = 3

        private const val REWIND_INSTEAD_PREVIOUS_MILLIS = 5000L

        private const val FOREGROUND_SERVICE_TIMEOUT = (60 * 1000) * 2L
    }
}
