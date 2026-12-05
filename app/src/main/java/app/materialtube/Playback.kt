package app.materialtube

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

object MusicControl {
    var next: (() -> Unit)? = null
    var prev: (() -> Unit)? = null
}

@OptIn(UnstableApi::class)
object PlayerHolder {
    private var videoExo: ExoPlayer? = null
    private var musicExo: ExoPlayer? = null
    private var controller: ListenableFuture<MediaController>? = null

    private fun build(c: Context, type: Int): ExoPlayer = ExoPlayer.Builder(c.applicationContext)
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 1_000, 2_000).build())
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(type).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build()

    @Synchronized
    fun video(c: Context): ExoPlayer = videoExo ?: build(c, C.AUDIO_CONTENT_TYPE_MOVIE).also { videoExo = it }

    @Synchronized
    fun music(c: Context): ExoPlayer = musicExo ?: build(c, C.AUDIO_CONTENT_TYPE_MUSIC).also { musicExo = it }

    fun current(): ExoPlayer? = musicExo

    @Synchronized
    fun connect(c: Context) {
        if (controller != null) return
        val ctx = c.applicationContext
        controller = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync()
    }

    @Synchronized
    fun release() {
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        MusicControl.next = null
        MusicControl.prev = null
        videoExo?.release()
        videoExo = null
        musicExo?.release()
        musicExo = null
    }
}

@OptIn(UnstableApi::class)
class QueuePlayer(player: Player) : ForwardingPlayer(player) {
    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
        .addAll(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
        ).build()

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
    override fun hasNextMediaItem(): Boolean = true
    override fun hasPreviousMediaItem(): Boolean = true
    override fun seekToNext() { MusicControl.next?.invoke() }
    override fun seekToNextMediaItem() { MusicControl.next?.invoke() }
    override fun seekToPrevious() { MusicControl.prev?.invoke() }
    override fun seekToPreviousMediaItem() { MusicControl.prev?.invoke() }
}

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val p = PlayerHolder.current() ?: run { stopSelf(); return }
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            android.app.PendingIntent.getActivity(this, 0, it, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        }
        session = MediaSession.Builder(this, QueuePlayer(p)).apply { open?.let { setSessionActivity(it) } }.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (PlayerHolder.current()?.playWhenReady != true) stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}
