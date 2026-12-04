package dev.vessel.player.player

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

/** Thin wrapper: owns libVLC, opens URIs through a file descriptor, exposes only what the UI needs. */
class VlcEngine(context: Context) {

    private val libVlc = LibVLC(context, arrayListOf("--no-drop-late-frames", "--no-skip-frames"))
    val player = MediaPlayer(libVlc)

    private var pfd: ParcelFileDescriptor? = null

    /** Kept alive so the player UI can read track metadata and live playback stats. */
    private var currentMedia: Media? = null

    /** Resume seek is deferred until the demuxer is playing; seeking earlier stalls libVLC. */
    private var pendingSeekMs = -1L
    private var openedAt = 0L

    var currentUri: Uri? = null
    var title: String? = null
    var onTime: ((timeMs: Long, lengthMs: Long) -> Unit)? = null
    var onEnded: (() -> Unit)? = null
    var onBuffering: ((percent: Float) -> Unit)? = null
    var onError: ((String?) -> Unit)? = null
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
                    onBuffering?.invoke(0f)
                    notifyPlaying(true)
                }

                MediaPlayer.Event.Paused,
                MediaPlayer.Event.Stopped,
                -> notifyPlaying(false)

                MediaPlayer.Event.Buffering -> onBuffering?.invoke(event.getBuffering())

                MediaPlayer.Event.EncounteredError -> {
                    onBuffering?.invoke(0f)
                    notifyPlaying(false)
                    onError?.invoke("This file could not be played")
                }

                MediaPlayer.Event.EndReached -> {
                    pendingSeekMs = -1L
                    onBuffering?.invoke(0f)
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
        currentMedia?.release()
        currentMedia = null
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
        currentMedia = media
        player.media = media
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

    // ── Tracks ────────────────────────────────────────────────────────────────

    // libVLC returns null for the track arrays until a media with tracks is loaded.
    fun audioTracks(): Array<MediaPlayer.TrackDescription> =
        player.audioTracks ?: emptyArray()

    fun subtitleTracks(): Array<MediaPlayer.TrackDescription> =
        player.spuTracks ?: emptyArray()

    fun videoTracks(): Array<MediaPlayer.TrackDescription> =
        player.videoTracks ?: emptyArray()

    val currentAudioTrack: Int get() = player.audioTrack
    val currentSubtitleTrack: Int get() = player.spuTrack
    val currentVideoTrack: Int get() = player.videoTrack

    fun setAudioTrack(id: Int) {
        player.audioTrack = id
    }

    fun setSubtitleTrack(id: Int) {
        player.spuTrack = id
    }

    fun setVideoTrack(id: Int) {
        player.setVideoTrack(id)
    }

    fun setVideoTrackEnabled(enabled: Boolean) {
        player.setVideoTrackEnabled(enabled)
    }

    // ── Chapters & titles ─────────────────────────────────────────────────────

    data class ChapterInfo(
        val index: Int,
        val name: String,
        val startMs: Long,
        val durationMs: Long,
    )

    fun chapters(): List<ChapterInfo> =
        runCatching { player.getChapters(-1) }.getOrNull()
            ?.mapIndexed { index, chapter ->
                ChapterInfo(index, chapter.name ?: "", chapter.timeOffset, chapter.duration)
            }
            .orEmpty()

    val currentChapter: Int get() = player.chapter

    fun setChapter(index: Int) {
        player.chapter = index
    }

    fun nextChapter(): Boolean = player.nextChapter() >= 0

    fun previousChapter(): Boolean = player.previousChapter() >= 0

    fun titles(): Array<MediaPlayer.Title> =
        runCatching { player.titles }.getOrNull() ?: emptyArray()

    val currentTitle: Int get() = player.title

    fun setTitle(index: Int) {
        player.title = index
    }

    // ── Timing, zoom & audio ──────────────────────────────────────────────────

    /** Audio delay in milliseconds (libVLC stores microseconds). */
    var audioDelayMs: Long
        get() = runCatching { player.getAudioDelay() / 1_000L }.getOrDefault(0L)
        set(value) {
            player.setAudioDelay(value * 1_000L)
        }

    /** Subtitle delay in milliseconds (libVLC stores microseconds). */
    var subtitleDelayMs: Long
        get() = runCatching { player.getSpuDelay() / 1_000L }.getOrDefault(0L)
        set(value) {
            player.setSpuDelay(value * 1_000L)
        }

    /** 0 = automatic/fit, 1 = 1:1, >1 zooms into the frame. */
    var videoScale: Float
        get() = runCatching { player.scale }.getOrDefault(0f)
        set(value) {
            player.scale = value
        }

    var volume: Int
        get() = runCatching { player.volume }.getOrDefault(100)
        set(value) {
            player.volume = value.coerceIn(0, 200)
        }

    // ── Metadata, stats & equalizer ───────────────────────────────────────────

    fun mediaTracks(): List<IMedia.Track> {
        val media = currentMedia ?: return emptyList()
        return runCatching {
            (0 until media.trackCount).mapNotNull { media.getTrack(it) }
        }.getOrDefault(emptyList())
    }

    fun mediaStats(): IMedia.Stats? = runCatching { currentMedia?.getStats() }.getOrNull()

    fun mediaDurationMs(): Long = runCatching { currentMedia?.duration ?: 0L }.getOrDefault(0L)

    fun equalizerPresetCount(): Int = MediaPlayer.Equalizer.getPresetCount()

    fun equalizerPresetName(index: Int): String =
        MediaPlayer.Equalizer.getPresetName(index) ?: "Preset ${index + 1}"

    fun applyEqualizerPreset(index: Int) {
        val equalizer = if (index < 0) null else MediaPlayer.Equalizer.createFromPreset(index)
        player.setEqualizer(equalizer)
    }

    fun release() {
        player.detachViews()
        player.release()
        libVlc.release()
        currentMedia?.release()
        currentMedia = null
        closeFd()
    }

    private fun closeFd() {
        runCatching { pfd?.close() }
        pfd = null
    }

    companion object {
        private const val TAG = "Vessel"
    }
}
