package de.rpjosh.rpout.android.shared.music

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController as AndroidMediaController
import android.media.session.MediaSessionManager as AndroidMediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import de.rpjosh.rpout.android.shared.services.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayOutputStream

class SessionManager(val context: Context, val logger: Logger) : MediaController {

    private var mediaSessionManager: AndroidMediaSessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as AndroidMediaSessionManager
    private var audioManager: AudioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var cachedArtworkBitmap: Bitmap? = null
    private var cachedArtworkBytes: ByteArray? = null

    private var activeController: AndroidMediaController? = null
    private var onPlayInfoChanged: ((PlayInfo?) -> Unit)? = null

    val playInfo = MutableStateFlow<PlayInfo?>(null)

    private val mediaCallback = object : AndroidMediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updatePlayInfo()
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            updatePlayInfo()
        }

        override fun onQueueChanged(queue: MutableList<android.media.session.MediaSession.QueueItem>?) {
            updatePlayInfo()
        }

        override fun onQueueTitleChanged(title: CharSequence?) {
            updatePlayInfo()
        }

        override fun onSessionDestroyed() {
            updateActiveController(emptyList())
        }
    }

    private val sessionsChangedListener = AndroidMediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateActiveController(controllers)
    }

    override fun register(
        onPlayInfoChanged: ((PlayInfo?) -> Unit),
    ) {
        this.onPlayInfoChanged = onPlayInfoChanged

        if (!MediaNotificationListenerService.checkAndRequestPermission(context)) {
            logger.log("w", "Notification listener permission is not granted. Opening settings...")
            return
        }

        try {
            val componentName = MediaNotificationListenerService.getComponentName(context)

            mediaSessionManager.addOnActiveSessionsChangedListener(sessionsChangedListener, componentName)
            val controllers = mediaSessionManager.getActiveSessions(componentName)

            updateActiveController(controllers)
        } catch (ex: SecurityException) {
            logger.log("w", ex, "Failed to register active sessions listener due to permissions")
        } catch (ex: Exception) {
            logger.log("e", ex, "Failed to register active sessions listener")
        }
    }

    override fun unregister() {
        try {
            activeController?.unregisterCallback(mediaCallback)
            activeController = null
            onPlayInfoChanged = null

            mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (ex: Exception) {
            logger.log("w", ex, "Error while unregistering SessionManager")
        }
    }

    /** Handles the change of active controllers*/
    private fun updateActiveController(controllers: List<AndroidMediaController>?) {
        logger.log("d", "Active controllers (${controllers?.size ?: 0}): ${controllers?.map { "${it.packageName} [state=${it.playbackState?.state}]" }}")

        val playingController = controllers?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val existingController = activeController?.packageName?.let { pkg -> controllers?.firstOrNull { it.packageName == pkg } }
        val targetController = playingController ?: existingController ?: controllers?.firstOrNull()

        if (activeController != targetController) {
            activeController?.unregisterCallback(mediaCallback)
            activeController = targetController
            activeController?.registerCallback(mediaCallback)

            val actions = activeController?.playbackState?.actions
            logger.log(
                "d", "Selected active controller: ${activeController?.packageName}. PLAY={0} | PAUSE={1} | NEXT={2}",
                actions?.and(PlaybackState.ACTION_PLAY) != 0L,
                actions?.and(PlaybackState.ACTION_PAUSE) != 0L,
                actions?.and(PlaybackState.ACTION_SKIP_TO_NEXT) != 0L
            )
        }

        updatePlayInfo()
    }

    private fun shouldShowPlayback(state: Int?): Boolean = when (state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_PAUSED,
        PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_FAST_FORWARDING,
        PlaybackState.STATE_REWINDING,
        PlaybackState.STATE_SKIPPING_TO_NEXT,
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true

        else -> false
    }

    fun updatePlayInfo() {
        val controller = activeController
        val state = controller?.playbackState

        val newInfo = if(controller == null || state == null || !shouldShowPlayback(state.state)) {
            null
        } else {
            val metadata = controller.metadata

            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: ""
            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_AUTHOR)
                ?: ""

            val artworkBitmap = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)

            val totalDuration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val currentDuration = state.position
            val currentDurationTimestamp = if (state.lastPositionUpdateTime > 0L) {
                System.currentTimeMillis() - (SystemClock.elapsedRealtime() - state.lastPositionUpdateTime)
            } else {
                System.currentTimeMillis()
            }

            Log.d("RPout-Logger", "PlayInfo updated: ${currentDuration / 1000}s/${totalDuration / 1000}s. Offset = ${System.currentTimeMillis() - currentDurationTimestamp}")

            PlayInfo(
                title = title,
                artist = artist,
                isPlaying = state.state == PlaybackState.STATE_PLAYING,
                artworkData = getArtworkBytes(artworkBitmap),
                totalDuration = totalDuration,
                currentDuration = currentDuration,
                currentDurationTimestamp = currentDurationTimestamp,
            )
        }

        playInfo.value = newInfo
        onPlayInfoChanged?.invoke(newInfo)
    }

    private fun getArtworkBytes(bitmap: Bitmap?): ByteArray? {
        if (bitmap == null) {
            cachedArtworkBitmap = null
            cachedArtworkBytes = null
            return null
        }

        if (bitmap === cachedArtworkBitmap) {
            return cachedArtworkBytes
        }

        val bytes = try {
            ByteArrayOutputStream().use { stream ->
                if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                    stream.toByteArray()
                } else {
                    null
                }
            }
        } catch (ex: Exception) {
            logger.log("w", ex, "Failed to encode artwork")
            null
        }

        cachedArtworkBitmap = bitmap
        cachedArtworkBytes = bytes

        return bytes
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val controller = activeController ?: return
        try {
            val now = SystemClock.uptimeMillis()

            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            controller.dispatchMediaButtonEvent(down)

            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
            controller.dispatchMediaButtonEvent(up)
        } catch (ex: Exception) {
            logger.log("w", ex, "Failed to dispatch media key $keyCode to ${controller.packageName}")
        }
    }

    override fun play() {
        val controller = activeController ?: return
        try {
            controller.transportControls.play()
        } catch (ex: Exception) {
            logger.log("w", ex, "transportControls.play failed, falling back to media key")
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
        }
    }

    override fun pause() {
        val controller = activeController ?: return
        try {
            controller.transportControls.pause()
        } catch (ex: Exception) {
            logger.log("w", ex, "transportControls.pause failed, falling back to media key")
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        }
    }

    override fun next() {
        val controller = activeController ?: return
        try {
            controller.transportControls.skipToNext()
        } catch (ex: Exception) {
            logger.log("w", ex, "transportControls.skipToNext failed, falling back to media key")
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    override fun previous() {
        val controller = activeController ?: return
        try {
            controller.transportControls.skipToPrevious()
        } catch (ex: Exception) {
            logger.log("w", ex, "transportControls.skipToPrevious failed, falling back to media key")
            dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
    }

    override fun changeVolume(offset: Int) {
        try {
            if (offset > 0) {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_VIBRATE)
            } else if (offset < 0) {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_VIBRATE)
            }
        } catch (ex: Exception) {
            logger.log("w", ex, "Error changing volume")
        }
    }
}
