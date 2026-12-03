package dev.vessel.player.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import dev.vessel.player.R
import dev.vessel.player.VesselApp
import dev.vessel.player.data.Db
import dev.vessel.player.databinding.ActivityPlayerBinding
import dev.vessel.player.player.PlaybackService
import dev.vessel.player.player.VlcEngine
import dev.vessel.player.theme.ThemeSpec
import dev.vessel.player.theme.ThemeStore
import dev.vessel.player.util.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var engine: VlcEngine
    private var playingListener: ((Boolean) -> Unit)? = null
    private lateinit var db: Db
    private var uri: Uri? = null
    private var durationMs = 0L
    private var userSeeking = false
    private var queue: ArrayList<Uri> = ArrayList()
    private val queueTitles = HashMap<String, String>()
    private var queueIndex = 0
    private val handler = Handler(Looper.getMainLooper())
    private var sleepAt = 0L

    private val speeds = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.75f)
    private var speedIndex = 0

    private val aspects = arrayOf<Pair<String, String?>>(
        "Fit" to null,
        "16:9" to "16:9",
        "4:3" to "4:3",
        "Fill" to "1:1",
    )
    private var aspectIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        db = Db(this)
        engine = (application as VesselApp).engine
        engine.attach(binding.video)
        applyTheme()
        setupGestures()

        val playState: (Boolean) -> Unit = { playing ->
            if (playing) binding.play.text = getString(R.string.pause) else binding.play.text = getString(R.string.play)
        }
        playingListener = playState
        engine.addPlayingListener(playState)
        engine.onEnded = { playNext() }
        engine.onTime = { time, length ->
            durationMs = length
            binding.gestures.durationMs = length
            binding.time.text = format(time)
            if (!userSeeking) {
                binding.seek.max = (length / 1000).toInt().coerceAtLeast(1)
                binding.seek.progress = (time / 1000).toInt()
            }
        }

        binding.seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: android.widget.SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) binding.time.text = format(progress * 1000L)
            }

            override fun onStartTrackingTouch(bar: android.widget.SeekBar) {
                userSeeking = true
            }

            override fun onStopTrackingTouch(bar: android.widget.SeekBar) {
                engine.seekTo(bar.progress * 1000L)
                userSeeking = false
            }
        })

        binding.play.setOnClickListener {
            sleepAt = 0
            engine.togglePlay()
        }
        binding.back.setOnClickListener { finish() }
        binding.speed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            engine.setSpeed(speeds[speedIndex])
            binding.speed.text = getString(R.string.speed_value, speeds[speedIndex])
        }
        binding.aspect.setOnClickListener { cycleAspect() }
        binding.audio.setOnClickListener { pickTrack(audio = true) }
        binding.subs.setOnClickListener { pickTrack(audio = false) }
        binding.pip.setOnClickListener { enterPip() }
        binding.next.setOnClickListener { playNext() }
        binding.prev.setOnClickListener { playPrev() }
        binding.sleep.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle(R.string.sleep)
                .setItems(arrayOf("15m", "30m", "45m", "60m", "90m", "120m")) { _, which ->
                    armSleep(TimeUnit.MINUTES.toMillis(15L * (which + 1)))
                }
                .show()
        }
        if (Build.VERSION.SDK_INT < 26) binding.pip.visibility = android.view.View.GONE
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        openIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntent(intent)
    }

    private fun openIntent(intent: Intent) {
        savePosition()
        val newUri = IntentCompat.getParcelableExtra(intent, EXTRA_URI, Uri::class.java) ?: intent.data
        durationMs = 0
        binding.seek.progress = 0
        binding.time.text = format(0)

        if (newUri == null) {
            uri = null
            setTitle("")
            return
        }

        val items = (intent.getParcelableArrayListExtra<Uri>(EXTRA_QUEUE) ?: arrayListOf(newUri))
            .filterNotNull()
        queue.clear()
        queue.addAll(items)

        queueTitles.clear()
        intent.getStringArrayListExtra(EXTRA_QUEUE_TITLES)?.forEachIndexed { index, title ->
            items.getOrNull(index)?.let { if (title.isNotBlank()) queueTitles[it.toString()] = title }
        }
        intent.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }?.let {
            queueTitles.putIfAbsent(newUri.toString(), it)
        }

        openAt(items.indexOf(newUri).takeIf { it >= 0 } ?: 0)
    }

    private fun applyTheme() {
        val theme = ThemeStore(this).load()
        binding.root.setBackgroundColor(theme.bg)
        binding.title.setTextColor(theme.text)
        binding.time.setTextColor(theme.textDim)
        listOf(binding.back, binding.play, binding.speed, binding.audio, binding.subs, binding.aspect, binding.pip, binding.next, binding.prev)
            .forEach { it.setTextColor(theme.text) }
        binding.seek.progressTintList = ColorStateList.valueOf(theme.seekbar)
        binding.seek.progressBackgroundTintList = ColorStateList.valueOf(theme.seekbarBuffer)
        binding.seek.thumbTintList = ColorStateList.valueOf(theme.seekbar)
        binding.gestures.gestures = theme.gestures
        applyButtonOrder(theme)
    }

    private fun applyButtonOrder(theme: ThemeSpec) {
        val known = mapOf(
            "close" to binding.back,
            "play" to binding.play,
            "speed" to binding.speed,
            "audio" to binding.audio,
            "subs" to binding.subs,
            "aspect" to binding.aspect,
            "pip" to binding.pip,
            "next" to binding.next,
            "prev" to binding.prev,
            "sleep" to binding.sleep,
        )
        binding.buttons.removeAllViews()
        theme.buttons.forEach { name -> known[name]?.let { binding.buttons.addView(it) } }
    }

    private fun cycleAspect() {
        aspectIndex = (aspectIndex + 1) % aspects.size
        engine.setAspect(aspects[aspectIndex].second)
        binding.aspect.text = aspects[aspectIndex].first
    }

    private fun setupGestures() {
        binding.gestures.onAction = { handleAction(it) }
        binding.gestures.onToggleControls = {
            val show = binding.controls.visibility != View.VISIBLE
            binding.controls.visibility = if (show) View.VISIBLE else View.GONE
            binding.title.visibility = if (show) View.VISIBLE else View.GONE
        }
        binding.gestures.onSeekRelative = { fraction ->
            if (durationMs > 0) {
                val target = (engine.player.time + (durationMs * fraction).toLong()).coerceIn(0, durationMs)
                engine.seekTo(target)
            }
        }
        binding.gestures.onVolumeDelta = { delta ->
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val step = (delta * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).toInt()
            if (step != 0) {
                am.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (step > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI,
                )
            }
        }
        binding.gestures.onBrightnessDelta = { delta ->
            val lp = window.attributes
            val current = if (lp.screenBrightness >= 0f) lp.screenBrightness else 0.5f
            lp.screenBrightness = (current + delta).coerceIn(0.02f, 1f)
            window.attributes = lp
        }
    }

    private fun handleAction(action: String) {
        when (action) {
            "play_pause" -> engine.togglePlay()
            "seek_fwd_10" -> seekBy(10_000)
            "seek_fwd_30" -> seekBy(30_000)
            "seek_back_10" -> seekBy(-10_000)
            "seek_back_30" -> seekBy(-30_000)
            "speed_1x" -> {
                speedIndex = 0
                engine.setSpeed(1f)
                binding.speed.text = getString(R.string.speed_value, 1f)
            }
            "speed_2x" -> {
                engine.setSpeed(2f)
                binding.speed.text = getString(R.string.speed_value, 2f)
            }
            "aspect" -> cycleAspect()
            "pip", "fullscreen" -> enterPip()
            "audio_track" -> pickTrack(audio = true)
            "subtitle_track" -> pickTrack(audio = false)
            "next" -> playNext()
            "prev" -> playPrev()
        }
    }

    private fun playNext() {
        if (queueIndex + 1 <= queue.lastIndex) openAt(queueIndex + 1)
    }

    private fun playPrev() {
        if (queueIndex > 0) openAt(queueIndex - 1)
    }

    private fun openAt(index: Int) {
        val target = queue.getOrNull(index) ?: return
        queueIndex = index
        uri = target
        durationMs = 0
        binding.seek.progress = 0
        binding.time.text = format(0)
        showTitle(target)
        engine.open(this, target, db.position(target.toString()))
        PlaybackService.start(this)
    }

    /** Content URIs end in a numeric id, so resolve the real display name instead. */
    private fun showTitle(target: Uri) {
        val known = queueTitles[target.toString()]
        if (known != null) {
            setTitle(known)
        } else if (target.scheme == "content") {
            setTitle("")
            resolveTitle(target)
        } else {
            setTitle(target.lastPathSegment.orEmpty())
        }
    }

    private fun setTitle(text: String) {
        binding.title.text = text
        engine.title = text
    }

    private fun resolveTitle(target: Uri) {
        lifecycleScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver
                        .query(target, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                }.getOrNull()
            }
            if (!name.isNullOrBlank() && uri == target && queueTitles[target.toString()] == null) {
                queueTitles[target.toString()] = name
                setTitle(name)
            }
        }
    }

    private fun seekBy(delta: Long) {
        val target = (engine.player.time + delta).coerceIn(0, maxOf(durationMs, 0))
        engine.seekTo(target)
    }

    private fun armSleep(ms: Long) {
        sleepAt = SystemClock.elapsedRealtime() + ms
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            engine.stop()
            stopService(Intent(this, PlaybackService::class.java))
            finish()
        }, ms)
    }

    private fun pickTrack(audio: Boolean) {
        val tracks = if (audio) engine.audioTracks() else engine.subtitleTracks()
        if (tracks.isEmpty()) {
            Toast.makeText(
                this,
                if (audio) R.string.no_audio_tracks else R.string.no_subtitle_tracks,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val labels = tracks.map { it.name ?: "Track ${it.id}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (audio) R.string.audio_track else R.string.subtitle_track)
            .setItems(labels) { _, which ->
                if (audio) engine.setAudioTrack(tracks[which].id) else engine.setSubtitleTrack(tracks[which].id)
            }
            .show()
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26) {
            enterPictureInPictureMode(PictureInPictureParams.Builder().build())
        }
    }

    private fun savePosition() {
        val current = uri?.toString() ?: return
        val pos = engine.player.time
        if (durationMs > 0 && pos > durationMs - 5000) {
            db.clear(current)
        } else if (pos > 5000) {
            db.save(current, pos, durationMs)
        }
    }

    private fun format(ms: Long): String = formatDuration(ms)

    override fun onPause() {
        super.onPause()
        savePosition()
    }

    override fun onDestroy() {
        savePosition()
        playingListener?.let { engine.removePlayingListener(it) }
        if (isFinishing) {
            engine.stop()
            stopService(Intent(this, PlaybackService::class.java))
        }
        engine.detach()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URI = "uri"
        private const val EXTRA_TITLE = "title"

        fun start(
            context: Context,
            uri: Uri,
            title: String?,
            queue: List<Uri>? = null,
            titles: List<String>? = null,
        ) {
            val intent = Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_URI, uri)
                .putExtra(EXTRA_TITLE, title)
            if (queue != null) intent.putExtra(EXTRA_QUEUE, ArrayList(queue))
            if (titles != null) intent.putStringArrayListExtra(EXTRA_QUEUE_TITLES, ArrayList(titles))
            context.startActivity(intent)
        }

        private const val EXTRA_QUEUE = "queue"
        private const val EXTRA_QUEUE_TITLES = "queueTitles"
    }
}
