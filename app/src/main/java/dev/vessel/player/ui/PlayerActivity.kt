package dev.vessel.player.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import dev.vessel.player.R
import dev.vessel.player.data.Db
import dev.vessel.player.databinding.ActivityPlayerBinding
import dev.vessel.player.player.VlcEngine
import dev.vessel.player.theme.ThemeStore

class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var engine: VlcEngine
    private lateinit var db: Db
    private var uri: Uri? = null
    private var durationMs = 0L
    private var userSeeking = false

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
        engine = VlcEngine(this)
        engine.attach(binding.video)
        applyTheme()

        engine.onPlaying = { playing -> binding.play.text = getString(if (playing) R.string.pause else R.string.play) }
        engine.onTime = { time, length ->
            durationMs = length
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

        binding.play.setOnClickListener { engine.togglePlay() }
        binding.back.setOnClickListener { finish() }
        binding.speed.setOnClickListener {
            speedIndex = (speedIndex + 1) % speeds.size
            engine.setSpeed(speeds[speedIndex])
            binding.speed.text = getString(R.string.speed_value, speeds[speedIndex])
        }
        binding.aspect.setOnClickListener {
            aspectIndex = (aspectIndex + 1) % aspects.size
            engine.setAspect(aspects[aspectIndex].second)
            binding.aspect.text = aspects[aspectIndex].first
        }
        binding.audio.setOnClickListener { pickTrack(audio = true) }
        binding.subs.setOnClickListener { pickTrack(audio = false) }
        binding.pip.setOnClickListener { enterPip() }
        if (Build.VERSION.SDK_INT < 26) binding.pip.visibility = android.view.View.GONE

        openIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntent(intent)
    }

    private fun openIntent(intent: Intent) {        savePosition()
        val newUri = IntentCompat.getParcelableExtra(intent, EXTRA_URI, Uri::class.java) ?: intent.data
        uri = newUri
        durationMs = 0
        binding.title.text = intent.getStringExtra(EXTRA_TITLE) ?: newUri?.lastPathSegment.orEmpty()
        binding.seek.progress = 0
        binding.time.text = format(0)
        newUri?.let { engine.open(this, it, db.position(it.toString())) }
    }

    private fun applyTheme() {
        val theme = ThemeStore(this).load()
        binding.root.setBackgroundColor(theme.bg)
        binding.title.setTextColor(theme.text)
        binding.time.setTextColor(theme.textDim)
        listOf(binding.back, binding.play, binding.speed, binding.audio, binding.subs, binding.aspect, binding.pip)
            .forEach { it.setTextColor(theme.text) }
        binding.seek.progressTintList = ColorStateList.valueOf(theme.seekbar)
        binding.seek.progressBackgroundTintList = ColorStateList.valueOf(theme.seekbarBuffer)
        binding.seek.thumbTintList = ColorStateList.valueOf(theme.seekbar)
    }

    private fun pickTrack(audio: Boolean) {
        val tracks = if (audio) engine.audioTracks() else engine.subtitleTracks()
        if (tracks.isEmpty()) return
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

    private fun format(ms: Long): String {
        val totalSeconds = ms / 1000
        return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }

    override fun onPause() {
        super.onPause()
        savePosition()
    }

    override fun onDestroy() {
        savePosition()
        engine.release()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URI = "uri"
        private const val EXTRA_TITLE = "title"

        fun start(context: Context, uri: Uri, title: String?) {
            context.startActivity(
                Intent(context, PlayerActivity::class.java)
                    .putExtra(EXTRA_URI, uri)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }
}
