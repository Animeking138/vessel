package dev.vessel.player.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** Thin wrapper: owns libVLC, opens URIs through a file descriptor, exposes only what the UI needs. */
class VlcEngine(context: Context) {

    private val libVlc = LibVLC(context, arrayListOf("--no-drop-late-frames", "--no-skip-frames"))
    val player = MediaPlayer(libVlc)

    private var pfd: ParcelFileDescriptor? = null

    var onPlaying: ((Boolean) -> Unit)? = null
    var onTime: ((timeMs: Long, lengthMs: Long) -> Unit)? = null

    init {
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> onPlaying?.invoke(true)
                MediaPlayer.Event.Paused,
                MediaPlayer.Event.Stopped,
                MediaPlayer.Event.EndReached,
                -> onPlaying?.invoke(false)

                MediaPlayer.Event.TimeChanged -> onTime?.invoke(event.timeChanged, player.length)
            }
        }
    }

    fun attach(video: VLCVideoLayout) {
        player.attachViews(video, null, false, true)
    }

    /** libVLC cannot open content:// MRLs, so everything goes through an fd. */
    fun open(context: Context, uri: Uri, startMs: Long = 0) {
        closeFd()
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
        if (startMs > 0) player.time = startMs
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

    fun audioTracks(): Array<MediaPlayer.TrackDescription> = player.audioTracks
    fun subtitleTracks(): Array<MediaPlayer.TrackDescription> = player.spuTracks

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
}
