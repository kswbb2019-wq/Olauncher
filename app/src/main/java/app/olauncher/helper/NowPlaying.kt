package app.olauncher.helper

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat

/**
 * Follows the media session that is playing (Spotify or any other player) and reports its
 * song and cover, or null when nothing with a cover plays. Needs notification access for
 * MediaNotificationListener.
 */
class NowPlaying(context: Context, private val onTrack: (Track?) -> Unit) {

    class Track(
        val cover: Bitmap,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        private val positionMs: Long,
        private val positionAt: Long,
        private val speed: Float,
    ) {
        val key get() = "$artist\n$title"

        // Where playback is now in ms, or -1 when the player does not say
        fun positionNow(): Long =
            if (positionMs < 0) -1
            else positionMs + ((SystemClock.elapsedRealtime() - positionAt) * speed).toLong()
    }

    private val context = context.applicationContext
    private val sessions = this.context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(this.context, MediaNotificationListener::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var controllers: List<MediaController> = emptyList()

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { follow(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = report()
        override fun onPlaybackStateChanged(state: PlaybackState?) = report()
        override fun onSessionDestroyed() = report()
    }

    fun start() {
        if (!hasAccess(context)) return onTrack(null)
        try {
            sessions?.addOnActiveSessionsChangedListener(sessionsChanged, listener, handler)
            follow(sessions?.getActiveSessions(listener).orEmpty())
        } catch (e: SecurityException) {
            onTrack(null)
        }
    }

    fun stop() {
        try {
            sessions?.removeOnActiveSessionsChangedListener(sessionsChanged)
        } catch (_: Exception) {
        }
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = emptyList()
    }

    private fun follow(active: List<MediaController>) {
        controllers.forEach { it.unregisterCallback(callback) }
        controllers = active
        controllers.forEach { it.registerCallback(callback, handler) }
        report()
    }

    // The first playing session's song, or nothing when no session with a cover is playing
    private fun report() {
        val playing = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val state = playing?.playbackState
        val metadata = playing?.metadata
        val cover = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (state == null || metadata == null || cover == null) return onTrack(null)
        onTrack(
            Track(
                cover = cover,
                title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
                artist = (metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
                    ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty(),
                album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
                durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
                positionMs = state.position,
                positionAt = state.lastPositionUpdateTime,
                speed = state.playbackSpeed,
            )
        )
    }

    companion object {
        fun hasAccess(context: Context) =
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
}
