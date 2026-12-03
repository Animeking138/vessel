package dev.vessel.player.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** Thin wrapper: owns libVLC, opens URIs through a file descriptor, exposes only what the UI needs. */
class VlcEngine(context: Context) {

    private val libVlc = LibVLC(context, arrayListOf("--no-drop-late-frames", "--no-skip-frames"))
    val player = MediaPlayer(libVlc)

    private var pfd: ParcelFileDescriptor? = null

    /** Resume seek is deferred until the demuxer is playing; seeking earlier stalls libVLC. */
    private var pendingSeekMs = -1L
    private var openedAt = 0L

    var currentUri: Uri? = null
    var title: String? = null
    var onTime: ((timeMs: Long, lengthMs: Long) -> Unit)? = null
    var onEnded: (() -> Unit)? = null
    private val playingListeners = mutableListOf<(Boolean) -> Unit>()

    fun addPlayingListener(listener: (Boolean) -> Unit) {
        playingListeners += listener
    }

    fun removePlayingListener(listener: (Boolean) -> Unit) {
        playingListeners -= listener
    }

    private fun notifyPlaying(playing: Boolean) {
        playingListeners.toList().forEach { it(playing) }
    }

    init {
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    logFirstFrame()
                    applyPendingSeek()
                    notifyPlaying(true)
                }

                MediaPlayer.Event.Paused,
                MediaPlayer.Event.Stopped,
                -> notifyPlaying(false)

                MediaPlayer.Event.EndReached -> {
                    pendingSeekMs = -1L
                    notifyPlaying(false)
                    onEnded?.invoke()
                }

                MediaPlayer.Event.TimeChanged -> {
                    applyPendingSeek()
                    onTime?.invoke(event.timeChanged, player.length)
                }
            }
        }
    }

    fun attach(video: VLCVideoLayout) {
        player.detachViews()
        player.attachViews(video, null, false, true)
    }

    fun detach() {
        player.detachViews()
    }

    fun stop() {
        pendingSeekMs = -1L
        player.stop()
    }

    /** libVLC cannot open content:// MRLs, so everything goes through an fd. */
    fun open(context: Context, uri: Uri, startMs: Long = 0) {
        closeFd()
        currentUri = uri
        pendingSeekMs = startMs
        openedAt = SystemClock.elapsedRealtime()
        Log.d(TAG, "open $uri")
        val media = if (uri.scheme == "content") {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return
            pfd = descriptor
            Media(libVlc, descriptor.fileDescriptor)
        } else {
            Media(libVlc, uri)
        }
        media.setHWDecoderEnabled(true, false)
        player.media = media
        media.release()
        player.play()
    }

    private fun logFirstFrame() {
        if (openedAt == 0L) return
        Log.d(TAG, "first frame after ${SystemClock.elapsedRealtime() - openedAt} ms")
        openedAt = 0L
    }

    private fun applyPendingSeek() {
        val target = pendingSeekMs
        if (target <= 0) return
        pendingSeekMs = -1L
        val length = player.length
        player.time = if (length > 0) target.coerceAtMost(length - 1_000) else target
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(ms: Long) {
        player.time = ms
    }

    fun setSpeed(rate: Float) {
        player.rate = rate
    }

    fun setAspect(aspect: String?) {
        player.aspectRatio = aspect
    }

    // libVLC returns null for the track arrays until a media with tracks is loaded.
    fun audioTracks(): Array<MediaPlayer.TrackDescription> = player.audioTracks ?: emptyArray<MediaPlayer.TrackDescription>()
    fun subtitleTracks(): Array<MediaPlayer.TrackDescription> = player.spuTracks ?: emptyArray<MediaPlayer.TrackDescription>()

    val currentAudioTrack: Int get() = player.audioTrack
    val currentSubtitleTrack: Int get() = player.spuTrack

    fun setAudioTrack(id: Int) {
        player.audioTrack = id
    }

    fun setSubtitleTrack(id: Int) {
        player.spuTrack = id
    }

    fun release() {
        player.detachViews()
        player.release()
        libVlc.release()
        closeFd()
    }

    private fun closeFd() {
        pfd?.close()
        pfd = null
    }

    companion object {
        private const val TAG = "Vessel"
    }
}
