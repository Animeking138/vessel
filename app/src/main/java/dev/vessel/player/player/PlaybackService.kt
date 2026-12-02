package dev.vessel.player.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media.app.NotificationCompat.MediaStyle
import dev.vessel.player.R
import dev.vessel.player.VesselApp
import dev.vessel.player.ui.LibraryActivity

/** Keeps playback alive with a foreground notification + MediaSession (lockscreen, headset, screen off). */
class PlaybackService : Service() {

    private lateinit var engine: VlcEngine
    private lateinit var session: MediaSessionCompat
    private var playing = false

    private val stateListener: (Boolean) -> Unit = { isPlaying ->
        playing = isPlaying
        updateSession()
        if (::session.isInitialized) notifyState()
    }

    override fun onCreate() {
        super.onCreate()
        engine = (application as VesselApp).engine
        session = MediaSessionCompat(this, "vessel").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    engine.player.play()
                }

                override fun onPause() {
                    engine.player.pause()
                }

                override fun onSeekTo(pos: Long) {
                    engine.seekTo(pos)
                }

                override fun onStop() {
                    engine.player.stop()
                    stopSelf()
                }
            })
            isActive = true
        }
        engine.addPlayingListener(stateListener)

        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
        }
        ServiceCompat.startForeground(
            this, NOTIF_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
        updateSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> engine.player.play()
            ACTION_PAUSE -> engine.player.pause()
            ACTION_STOP -> {
                engine.player.stop()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        engine.removePlayingListener(stateListener)
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun updateSession() {
        if (!::session.isInitialized) return
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_SEEK_TO or PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    engine.player.time, 1f,
                )
                .build()
        )
    }

    private fun notifyState() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val toggleIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleAction = if (playing) ACTION_PAUSE else ACTION_PLAY
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, LibraryActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(engine.title ?: getString(R.string.app_name))
            .setContentIntent(open)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(toggleIcon, getString(if (playing) R.string.pause else R.string.play), command(toggleAction))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.close), command(ACTION_STOP))
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
    }

    private fun command(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(), Intent(this, PlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIF_ID = 1
        private const val ACTION_PLAY = "dev.vessel.player.PLAY"
        private const val ACTION_PAUSE = "dev.vessel.player.PAUSE"
        private const val ACTION_STOP = "dev.vessel.player.STOP"

        fun start(context: Context) {
            val intent = Intent(context, PlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }
    }
}
