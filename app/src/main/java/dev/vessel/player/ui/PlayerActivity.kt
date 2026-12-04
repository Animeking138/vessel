package dev.vessel.player.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.slider.Slider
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
import org.videolan.libvlc.interfaces.IMedia
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class PlayerActivity : AppCompatActivity() {

    private data class AspectOption(val labelRes: Int, val value: String?)

    private enum class LoopMode { OFF, ALL, ONE }

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var engine: VlcEngine
    private lateinit var db: Db
    private var theme = ThemeSpec()
    private var playingListener: ((Boolean) -> Unit)? = null

    private var uri: Uri? = null
    private var durationMs = 0L
    private var userSeeking = false
    private var playing = false
    private var controlsVisible = true
    private var locked = false
    private var queue: ArrayList<Uri> = ArrayList()
    private val queueTitles = HashMap<String, String>()
    private var queueIndex = 0
    private var speed = 1f
    private var aspectIndex = 0
    private var sleepMinutes = 0
    private var loopMode = LoopMode.OFF
    private var shuffle = false
    private var audioDelayMs = 0L
    private var subtitleDelayMs = 0L
    private var zoom = 0f
    private var volumeBoost = 100
    private var equalizerIndex = -1
    private var abStart = -1L
    private var abEnd = -1L
    private var chapterList: List<VlcEngine.ChapterInfo> = emptyList()
    private var lastChapterIndex = -2

    private val handler = Handler(Looper.getMainLooper())
    private var hideRunnable: Runnable? = null
    private var hudRunnable: Runnable? = null
    private var sleepRunnable: Runnable? = null

    private val controlViews = LinkedHashMap<String, View>()

    private val speeds = floatArrayOf(
        0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 4f,
    )
    private val aspects = listOf(
        AspectOption(R.string.aspect_fit, null),
        AspectOption(R.string.aspect_169, "16:9"),
        AspectOption(R.string.aspect_43, "4:3"),
        AspectOption(R.string.aspect_fill, "1:1"),
        AspectOption(R.string.aspect_stretch, "2.35:1"),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        theme = ThemeStore(this).load()
        db = Db(this)
        engine = (application as VesselApp).engine
        engine.attach(binding.video)

        buildControls()
        applyTheme()
        applyButtonOrder()
        applyInsets()
        setupGestures()
        setupControls()
        setupEngine()

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                1,
            )
        }

        setControlsVisible(true)
        openIntent(intent)
    }

    private fun applyInsets() {
        val baseTop = binding.topBar.paddingTop
        val baseBottom = binding.bottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.topBar.setPadding(
                binding.topBar.paddingLeft,
                baseTop + bars.top,
                binding.topBar.paddingRight,
                binding.topBar.paddingBottom,
            )
            binding.bottomBar.setPadding(
                binding.bottomBar.paddingLeft,
                binding.bottomBar.paddingTop,
                binding.bottomBar.paddingRight,
                baseBottom + bars.bottom,
            )
            insets
        }
    }

    private fun buildControls() {
        controlViews["speed"] = pillButton(speedLabel(speed)) { showSpeedSheet() }
        controlViews["chapters"] = iconButton(R.drawable.ic_chapters, R.string.chapters) {
            showChaptersSheet()
        }
        controlViews["audio"] = iconButton(R.drawable.ic_audiotrack, R.string.audio_track) {
            showAudioSheet()
        }
        controlViews["subs"] = iconButton(R.drawable.ic_subtitles, R.string.subtitle_track) {
            showSubtitleSheet()
        }
        controlViews["aspect"] = pillButton(getString(R.string.aspect_fit)) { showAspectSheet() }
        controlViews["loop"] = iconButton(R.drawable.ic_repeat, R.string.loop) { cycleLoop() }
        controlViews["pip"] = iconButton(R.drawable.ic_picture_in_picture_alt, R.string.pip) {
            enterPip()
        }
        controlViews["sleep"] = iconButton(R.drawable.ic_timer, R.string.sleep) {
            showSleepSheet()
        }
        if (Build.VERSION.SDK_INT < 26) {
            controlViews["pip"]?.visibility = View.GONE
        }
    }

    private fun iconButton(iconRes: Int, descriptionRes: Int, onClick: () -> Unit): ImageButton =
        ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dpInt(42f), 1f).apply {
                marginStart = dpInt(3f)
                marginEnd = dpInt(3f)
            }
            background = ContextCompat.getDrawable(this@PlayerActivity, R.drawable.bg_control_circle)
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dpInt(10f), dpInt(10f), dpInt(10f), dpInt(10f))
            contentDescription = getString(descriptionRes)
            setOnClickListener {
                keepControlsVisible()
                onClick()
            }
        }

    private fun pillButton(text: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dpInt(42f), 1f).apply {
                marginStart = dpInt(3f)
                marginEnd = dpInt(3f)
            }
            this.text = text
            gravity = android.view.Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            minimumWidth = 0
            setPadding(dpInt(6f), 0, dpInt(6f), 0)
            textSize = 11f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setOnClickListener {
                keepControlsVisible()
                onClick()
            }
        }

    private fun applyButtonOrder() {
        binding.buttons.removeAllViews()
        binding.buttonsSecondRow.removeAllViews()
        // Transport buttons live in the centre cluster; skip legacy duplicates from old themes.
        val centreOnly = setOf("prev", "next", "play", "close")
        val names = theme.buttons.filterNot { it in centreOnly }
            .filter { controlViews.containsKey(it) }
        val narrow = resources.configuration.screenWidthDp < 600 && names.size > 4
        if (narrow) {
            val chunk = (names.size + 1) / 2
            names.chunked(chunk).forEachIndexed { index, rowNames ->
                val row = if (index == 0) binding.buttons else binding.buttonsSecondRow
                rowNames.forEach { name -> controlViews[name]?.let { row.addView(it) } }
            }
            binding.buttonsSecondRow.visibility = View.VISIBLE
        } else {
            names.forEach { name -> controlViews[name]?.let { binding.buttons.addView(it) } }
            binding.buttonsSecondRow.visibility = View.GONE
        }
    }

    private fun setupEngine() {
        val playState: (Boolean) -> Unit = { isPlaying ->
            bindPlaying(isPlaying)
            if (isPlaying) {
                handler.postDelayed({ refreshChapters() }, 450)
                // Some of these reset when libVLC swaps media; reassert on every start.
                engine.setSpeed(speed)
                engine.audioDelayMs = audioDelayMs
                engine.subtitleDelayMs = subtitleDelayMs
                engine.videoScale = zoom
                engine.volume = volumeBoost
            }
        }
        playingListener = playState
        engine.addPlayingListener(playState)
        engine.onEnded = { handlePlaybackEnded() }
        engine.onBuffering = { bindBuffering(it) }
        engine.onError = { message ->
            toast(message ?: getString(R.string.playback_error))
        }
        engine.onTime = { time, length ->
            durationMs = length
            binding.gestures.durationMs = length
            binding.timeCurrent.text = format(time)
            binding.timeTotal.text = format(length)
            if (!userSeeking) {
                val valueTo = (length / 1000f).coerceAtLeast(1f)
                if (binding.seek.valueTo != valueTo) binding.seek.valueTo = valueTo
                binding.seek.value = (time / 1000f).coerceIn(0f, binding.seek.valueTo)
            }
            updateChapterLabel(time)
            if (abStart >= 0 && abEnd > abStart && time >= abEnd) {
                engine.seekTo(abStart)
            }
            updateSubtitle()
        }
    }

    private fun setupControls() {
        binding.back.setOnClickListener { finish() }
        binding.more.setOnClickListener {
            keepControlsVisible()
            showMoreSheet()
        }
        binding.playCenter.setOnClickListener {
            keepControlsVisible()
            engine.togglePlay()
        }
        binding.centerPrev.setOnClickListener { playPrev() }
        binding.centerNext.setOnClickListener { playNext() }
        binding.replay.setOnClickListener { seekBy(-10_000) }
        binding.forward.setOnClickListener { seekBy(10_000) }
        binding.lockButton.setOnClickListener { unlockControls() }

        binding.seek.addOnChangeListener { _, value, fromUser ->
            if (fromUser) binding.timeCurrent.text = format((value * 1000).toLong())
        }
        binding.seek.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {
                userSeeking = true
                cancelHide()
            }

            override fun onStopTrackingTouch(slider: Slider) {
                engine.seekTo((slider.value * 1000).toLong())
                userSeeking = false
                scheduleHide()
            }
        })
    }

    private fun setupGestures() {
        binding.gestures.onAction = { handleAction(it) }
        binding.gestures.onToggleControls = {
            if (locked) {
                showHud(R.drawable.ic_lock, getString(R.string.controls_locked_long))
            } else if (controlsVisible) {
                setControlsVisible(false)
            } else {
                setControlsVisible(true)
            }
        }
        binding.gestures.onSeekRelative = { fraction ->
            if (!locked && durationMs > 0) {
                val target = (engine.player.time + (durationMs * fraction).toLong())
                    .coerceIn(0, durationMs)
                engine.seekTo(target)
                showHud(R.drawable.ic_forward_10, format(target))
            }
        }
        binding.gestures.onVolumeDelta = { delta ->
            if (!locked) {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val step = (delta * max).roundToInt()
                if (step != 0) {
                    am.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        if (step > 0) AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE,
                        0,
                    )
                    val percent = (am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max).roundToInt()
                    showHud(R.drawable.ic_volume_up, getString(R.string.hud_volume, percent), percent)
                }
            }
        }
        binding.gestures.onBrightnessDelta = { delta ->
            if (!locked) {
                val lp = window.attributes
                val current = if (lp.screenBrightness >= 0f) lp.screenBrightness else 0.5f
                val target = (current - delta).coerceIn(0.02f, 1f)
                lp.screenBrightness = target
                window.attributes = lp
                val percent = (target * 100).roundToInt()
                showHud(R.drawable.ic_brightness_6, getString(R.string.hud_brightness, percent), percent)
            }
        }
    }

    private fun applyTheme() {
        binding.root.setBackgroundColor(theme.bg)

        binding.titleBlock.background = UiKit.rounded(
            ColorUtils.setAlphaComponent(theme.surface, 0xE6),
            dp(18f),
        )
        binding.title.setTextColor(theme.text)
        binding.title.textSize = 15f * theme.fontScale
        binding.subtitle.setTextColor(theme.textDim)
        binding.subtitle.textSize = 11f * theme.fontScale

        binding.bottomBar.background = UiKit.rounded(
            ColorUtils.setAlphaComponent(theme.surface, 0xD9),
            dp(26f),
            UiKit.outline(theme),
            dpInt(1f),
        )
        binding.chapterLabel.setTextColor(theme.textDim)
        binding.chapterLabel.textSize = 11f * theme.fontScale

        binding.playCenter.background = UiKit.circle(theme.primary)
        binding.playCenter.imageTintList = ColorStateList.valueOf(theme.onPrimary)

        listOf(
            binding.back,
            binding.more,
            binding.replay,
            binding.forward,
            binding.centerPrev,
            binding.centerNext,
            binding.lockButton,
        ).forEach {
            it.imageTintList = ColorStateList.valueOf(theme.text)
        }

        controlViews.forEach { (name, view) ->
            when (view) {
                is ImageButton -> view.imageTintList = ColorStateList.valueOf(
                    if (name == "loop" && loopMode != LoopMode.OFF) theme.primary else theme.text
                )

                is TextView -> {
                    view.setTextColor(theme.text)
                    view.textSize = 11f * theme.fontScale
                    view.background = UiKit.rounded(UiKit.elevated(theme, 0.16f), dp(21f))
                }
            }
        }

        binding.buffering.indeterminateTintList = ColorStateList.valueOf(theme.primary)

        UiKit.tint(binding.hudIcon, theme.text)
        binding.hudText.setTextColor(theme.text)
        binding.hudProgress.progressTintList = ColorStateList.valueOf(theme.primary)
        binding.hudProgress.progressBackgroundTintList =
            ColorStateList.valueOf(UiKit.muted(theme, 0x44))

        binding.timeCurrent.setTextColor(theme.text)
        binding.timeTotal.setTextColor(theme.textDim)
        binding.timeCurrent.textSize = 12f * theme.fontScale
        binding.timeTotal.textSize = 12f * theme.fontScale

        binding.seek.setTrackActiveTintList(ColorStateList.valueOf(theme.seekbar))
        binding.seek.setTrackInactiveTintList(ColorStateList.valueOf(theme.seekbarBuffer))
        binding.seek.setThumbTintList(ColorStateList.valueOf(theme.seekbar))
        binding.seek.setHaloTintList(ColorStateList.valueOf(UiKit.primaryMuted(theme, 0x22)))
        binding.seek.setTrackHeight(dpInt(4f))
        binding.seek.setThumbRadius(dpInt(8f))

        binding.gestures.gestures = theme.gestures
    }

    private fun bindPlaying(isPlaying: Boolean) {
        playing = isPlaying
        val icon = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow
        val label = getString(if (isPlaying) R.string.pause else R.string.play)

        binding.playCenter.setImageResource(icon)
        binding.playCenter.contentDescription = label
        (controlViews["play"] as? ImageButton)?.let {
            it.setImageResource(icon)
            it.contentDescription = label
        }

        if (isPlaying) {
            scheduleHide()
        } else {
            binding.buffering.visibility = View.GONE
            cancelHide()
            setControlsVisible(true)
        }
    }

    private fun bindBuffering(percent: Float) {
        binding.buffering.visibility = when {
            percent > 0f && percent < 100f -> View.VISIBLE
            else -> View.GONE
        }
    }

    private fun setControlsVisible(visible: Boolean) {
        if (locked && visible) return
        controlsVisible = visible
        val target = if (visible) 1f else 0f
        val views = listOf(
            binding.topScrim,
            binding.topBar,
            binding.bottomScrim,
            binding.bottomBar,
            binding.centerControls,
        )
        views.forEach { view ->
            view.animate().cancel()
            if (visible) view.visibility = View.VISIBLE
            view.animate()
                .alpha(target)
                .setDuration(180)
                .withEndAction {
                    if (!visible) view.visibility = View.GONE
                }
                .start()
        }
        if (visible) scheduleHide() else cancelHide()
    }

    private fun keepControlsVisible() {
        if (locked) return
        if (!controlsVisible) setControlsVisible(true) else scheduleHide()
    }

    private fun scheduleHide() {
        cancelHide()
        if (!playing || userSeeking || locked) return
        hideRunnable = Runnable { setControlsVisible(false) }.also {
            handler.postDelayed(it, 4_000)
        }
    }

    private fun cancelHide() {
        hideRunnable?.let { handler.removeCallbacks(it) }
        hideRunnable = null
    }

    private fun showHud(iconRes: Int, text: String, progress: Int? = null) {
        binding.hud.visibility = View.VISIBLE
        binding.hudIcon.setImageResource(iconRes)
        UiKit.tint(binding.hudIcon, theme.text)
        binding.hudText.text = text
        binding.hudProgress.visibility = if (progress == null) View.GONE else View.VISIBLE
        if (progress != null) {
            binding.hudProgress.progress = progress.coerceIn(0, 100)
        }
        binding.hud.alpha = 0f
        binding.hud.animate().cancel()
        binding.hud.animate().alpha(1f).setDuration(120).start()

        hudRunnable?.let { handler.removeCallbacks(it) }
        hudRunnable = Runnable {
            binding.hud.animate()
                .alpha(0f)
                .setDuration(200)
                .withEndAction { binding.hud.visibility = View.GONE }
                .start()
        }.also { handler.postDelayed(it, 1_000) }
    }

    private fun handleAction(action: String) {
        if (locked) {
            showHud(R.drawable.ic_lock, getString(R.string.controls_locked_long))
            return
        }
        when (action) {
            "play_pause" -> engine.togglePlay()
            "seek_fwd_10" -> seekBy(10_000)
            "seek_fwd_30" -> seekBy(30_000)
            "seek_back_10" -> seekBy(-10_000)
            "seek_back_30" -> seekBy(-30_000)
            "speed_1x" -> setSpeed(1f)
            "speed_2x" -> setSpeed(2f)
            "aspect" -> cycleAspect()
            "pip", "fullscreen" -> enterPip()
            "audio_track" -> showAudioSheet()
            "subtitle_track" -> showSubtitleSheet()
            "next" -> playNext()
            "prev" -> playPrev()
            "chapter_next" -> skipChapter(true)
            "chapter_prev" -> skipChapter(false)
            "loop" -> cycleLoop()
            "shuffle" -> toggleShuffle()
            "info" -> showMediaInfoSheet()
            "lock" -> lockControls()
        }
    }

    private fun showMoreSheet() {
        val actions = mutableListOf(
            ActionTile(getString(R.string.chapters), R.drawable.ic_chapters) { showChaptersSheet() },
            ActionTile(getString(R.string.playlist), R.drawable.ic_playlist_play) {
                showPlaylistSheet()
            },
            ActionTile(getString(R.string.playback_speed), R.drawable.ic_speed) {
                showSpeedSheet()
            },
            ActionTile(getString(R.string.aspect_ratio), R.drawable.ic_aspect_ratio) {
                showAspectSheet()
            },
            ActionTile(getString(R.string.audio_delay), R.drawable.ic_access_time) {
                showDelaySheet(audio = true)
            },
            ActionTile(getString(R.string.subtitle_delay), R.drawable.ic_subtitles) {
                showDelaySheet(audio = false)
            },
            ActionTile(getString(R.string.video_zoom), R.drawable.ic_zoom_in) {
                showZoomSheet()
            },
            ActionTile(getString(R.string.equalizer), R.drawable.ic_equalizer) {
                showEqualizerSheet()
            },
            ActionTile(getString(R.string.volume_boost), R.drawable.ic_volume_up) {
                showVolumeSheet()
            },
            ActionTile(getString(R.string.loop), R.drawable.ic_repeat) { showLoopSheet() },
            ActionTile(getString(R.string.shuffle), R.drawable.ic_shuffle) { toggleShuffle() },
            ActionTile(getString(R.string.ab_loop), R.drawable.ic_replay_10) { showAbSheet() },
            ActionTile(getString(R.string.media_info), R.drawable.ic_info) {
                showMediaInfoSheet()
            },
            ActionTile(getString(R.string.sleep_timer), R.drawable.ic_timer) { showSleepSheet() },
            ActionTile(getString(R.string.lock_controls), R.drawable.ic_lock) { lockControls() },
            ActionTile(getString(R.string.theme_settings), R.drawable.ic_settings) {
                SettingsActivity.start(this)
            },
        )
        if (Build.VERSION.SDK_INT >= 26) {
            actions.add(14, ActionTile(getString(R.string.pip), R.drawable.ic_picture_in_picture_alt) {
                enterPip()
            })
        }
        showActionSheet(theme, getString(R.string.more_actions), actions)
    }

    private fun showSpeedSheet() {
        val labels = speeds.map { speedLabel(it) }
        val selected = speeds.indexOfFirst { abs(it - speed) < 0.01f }.coerceAtLeast(0)
        showOptionSheet(theme, getString(R.string.playback_speed), labels, selected) { which ->
            setSpeed(speeds[which])
        }
    }

    private fun showAspectSheet() {
        val labels = aspects.map { getString(it.labelRes) }
        showOptionSheet(theme, getString(R.string.aspect_ratio), labels, aspectIndex) { which ->
            aspectIndex = which
            engine.setAspect(aspects[which].value)
            (controlViews["aspect"] as? TextView)?.text = getString(aspects[which].labelRes)
        }
    }

    private fun showChaptersSheet() {
        if (chapterList.isEmpty()) refreshChapters()
        if (chapterList.isEmpty()) {
            toast(getString(R.string.no_chapters))
            return
        }
        val labels = chapterList.map { chapter ->
            val name = chapter.name.ifBlank { format(chapter.startMs) }
            "${getString(R.string.chapter_number, chapter.index + 1)}  $name"
        }
        val selected = chapterList.indexOfFirst { it.index == engine.currentChapter }.coerceAtLeast(0)
        showOptionSheet(theme, getString(R.string.chapters), labels, selected) { which ->
            val chapter = chapterList[which]
            engine.setChapter(chapter.index)
            showHud(R.drawable.ic_chapters, labels[which])
        }
    }

    private fun showPlaylistSheet() {
        if (queue.size <= 1) {
            toast(getString(R.string.playlist_empty))
            return
        }
        val labels = queue.mapIndexed { index, item ->
            val name = queueTitles[item.toString()] ?: item.lastPathSegment
                ?: getString(R.string.track_default, index + 1)
            "${index + 1}. $name"
        }
        showOptionSheet(theme, getString(R.string.playlist), labels, queueIndex) { which ->
            openAt(which)
        }
    }

    private fun showDelaySheet(audio: Boolean) {
        val current = if (audio) audioDelayMs else subtitleDelayMs
        val values = listOf(
            -2000L, -1000L, -500L, -250L, -100L, 0L, 100L, 250L, 500L, 1000L, 2000L,
        )
        val labels = values.map {
            if (it == 0L) getString(R.string.delay_default) else getString(R.string.delay_ms, it)
        }
        val selected = values.indexOf(current).coerceAtLeast(0)
        val title = getString(if (audio) R.string.audio_delay else R.string.subtitle_delay)
        showOptionSheet(theme, title, labels, selected) { which ->
            val value = values[which]
            if (audio) {
                audioDelayMs = value
                engine.audioDelayMs = value
            } else {
                subtitleDelayMs = value
                engine.subtitleDelayMs = value
            }
            showHud(R.drawable.ic_access_time, labels[which])
        }
    }

    private fun showZoomSheet() {
        val values = listOf(0f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)
        val labels = values.map {
            if (it == 0f) getString(R.string.zoom_fit)
            else getString(R.string.zoom_percent, (it * 100).roundToInt())
        }
        val selected = values.indexOfFirst { abs(it - zoom) < 0.01f }.coerceAtLeast(0)
        showOptionSheet(theme, getString(R.string.video_zoom), labels, selected) { which ->
            zoom = values[which]
            engine.videoScale = zoom
            showHud(R.drawable.ic_zoom_in, labels[which])
        }
    }

    private fun showVolumeSheet() {
        val values = listOf(100, 125, 150, 175, 200)
        val labels = values.map { getString(R.string.volume_percent, it) }
        val selected = values.indexOf(volumeBoost).coerceAtLeast(0)
        showOptionSheet(theme, getString(R.string.volume_boost), labels, selected) { which ->
            volumeBoost = values[which]
            engine.volume = volumeBoost
            showHud(R.drawable.ic_volume_up, labels[which], volumeBoost.coerceIn(0, 100))
        }
    }

    private fun showEqualizerSheet() {
        val count = runCatching { engine.equalizerPresetCount() }.getOrDefault(0)
        if (count <= 0) {
            toast(getString(R.string.equalizer_off))
            return
        }
        val labels = listOf(getString(R.string.equalizer_off)) +
            (0 until count).map { engine.equalizerPresetName(it) }
        val selected = (equalizerIndex + 1).coerceIn(0, labels.lastIndex)
        showOptionSheet(theme, getString(R.string.equalizer), labels, selected) { which ->
            equalizerIndex = which - 1
            engine.applyEqualizerPreset(equalizerIndex)
            showHud(R.drawable.ic_equalizer, labels[which])
        }
    }

    private fun showLoopSheet() {
        val labels = listOf(
            getString(R.string.loop_off),
            getString(R.string.loop_all),
            getString(R.string.loop_one),
        )
        val selected = when (loopMode) {
            LoopMode.OFF -> 0
            LoopMode.ALL -> 1
            LoopMode.ONE -> 2
        }
        showOptionSheet(theme, getString(R.string.loop), labels, selected) { which ->
            setLoopMode(
                when (which) {
                    1 -> LoopMode.ALL
                    2 -> LoopMode.ONE
                    else -> LoopMode.OFF
                },
            )
        }
    }

    private fun cycleLoop() {
        setLoopMode(
            when (loopMode) {
                LoopMode.OFF -> LoopMode.ALL
                LoopMode.ALL -> LoopMode.ONE
                LoopMode.ONE -> LoopMode.OFF
            },
        )
    }

    private fun setLoopMode(mode: LoopMode) {
        loopMode = mode
        val icon = if (mode == LoopMode.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat
        val label = getString(
            when (mode) {
                LoopMode.OFF -> R.string.loop_off
                LoopMode.ALL -> R.string.loop_all
                LoopMode.ONE -> R.string.loop_one
            },
        )
        (controlViews["loop"] as? ImageButton)?.let {
            it.setImageResource(icon)
            it.imageTintList = ColorStateList.valueOf(
                if (mode == LoopMode.OFF) theme.text else theme.primary
            )
        }
        showHud(icon, label)
    }

    private fun toggleShuffle() {
        shuffle = !shuffle
        showHud(
            R.drawable.ic_shuffle,
            getString(if (shuffle) R.string.shuffle_on else R.string.shuffle_off),
        )
    }

    private fun showAbSheet() {
        val labels = listOf(
            getString(R.string.ab_set_a),
            getString(R.string.ab_set_b),
            getString(R.string.ab_clear),
        )
        showOptionSheet(theme, getString(R.string.ab_loop), labels) { which ->
            when (which) {
                0 -> {
                    abStart = engine.player.time
                    abEnd = -1L
                    showHud(R.drawable.ic_replay_10, getString(R.string.ab_a_set))
                }

                1 -> {
                    val point = engine.player.time
                    when {
                        abStart < 0 -> toast(getString(R.string.ab_need_a))
                        point <= abStart -> toast(getString(R.string.ab_b_after_a))
                        else -> {
                            abEnd = point
                            showHud(R.drawable.ic_replay_10, getString(R.string.ab_b_set))
                        }
                    }
                }

                else -> {
                    abStart = -1L
                    abEnd = -1L
                    showHud(R.drawable.ic_replay_10, getString(R.string.ab_cleared))
                }
            }
        }
    }

    private fun showMediaInfoSheet() {
        val info = StringBuilder()
        val total = if (durationMs > 0) durationMs else engine.mediaDurationMs()
        info.append(getString(R.string.info_duration)).append(": ").append(format(total)).append("\n\n")

        info.append(getString(R.string.info_tracks)).append('\n')
        val tracks = engine.mediaTracks()
        if (tracks.isEmpty()) {
            info.append("  ").append(getString(R.string.info_none)).append('\n')
        } else {
            tracks.forEach { track ->
                info.append("  ").append(trackLine(track)).append('\n')
            }
        }

        info.append('\n').append(getString(R.string.info_playback)).append('\n')
        val stats = engine.mediaStats()
        if (stats == null) {
            info.append("  ").append(getString(R.string.info_unknown)).append('\n')
        } else {
            info.append("  ").append(getString(R.string.info_input_bitrate)).append(": ")
                .append(rate(stats.inputBitrate)).append('\n')
            info.append("  ").append(getString(R.string.info_demux_bitrate)).append(": ")
                .append(rate(stats.demuxBitrate)).append('\n')
            info.append("  ").append(getString(R.string.info_decoded_video)).append(": ")
                .append(stats.decodedVideo).append('\n')
            info.append("  ").append(getString(R.string.info_displayed_frames)).append(": ")
                .append(stats.displayedPictures).append('\n')
            info.append("  ").append(getString(R.string.info_lost_frames)).append(": ")
                .append(stats.lostPictures).append('\n')
            info.append("  ").append(getString(R.string.info_read_bytes)).append(": ")
                .append(Formatter.formatFileSize(this, stats.readBytes.toLong())).append('\n')
        }
        showTextSheet(theme, getString(R.string.media_info), info.toString())
    }

    private fun trackLine(track: IMedia.Track): String {
        val parts = mutableListOf<String>()
        parts += getString(
            when (track.type) {
                IMedia.Track.Type.Video -> R.string.track_video
                IMedia.Track.Type.Audio -> R.string.track_audio
                IMedia.Track.Type.Text -> R.string.track_subtitle
                else -> R.string.track_other
            },
        )
        track.codec?.takeIf { it.isNotBlank() }?.let { parts += it }

        if (track is IMedia.VideoTrack) {
            if (track.width > 0 && track.height > 0) {
                parts += "${track.width}×${track.height}"
            }
            if (track.frameRateDen > 0) {
                parts += String.format(
                    Locale.US,
                    "%.2f fps",
                    track.frameRateNum.toFloat() / track.frameRateDen,
                )
            }
        }
        if (track is IMedia.AudioTrack) {
            if (track.channels > 0) parts += "${track.channels} ch"
            if (track.rate > 0) parts += "${track.rate} Hz"
        }
        track.language?.takeIf { it.isNotBlank() && it != "und" }?.let { parts += it }
        if (track.bitrate > 0) parts += rate(track.bitrate.toFloat())

        return parts.joinToString(" · ")
    }

    private fun rate(bytesPerSecond: Float): String = when {
        bytesPerSecond <= 0f -> getString(R.string.info_unknown)
        bytesPerSecond >= 1_000_000f -> String.format(Locale.US, "%.1f MB/s", bytesPerSecond / 1_000_000f)
        else -> String.format(Locale.US, "%.0f kB/s", bytesPerSecond / 1_000f)
    }

    private fun showSleepSheet() {
        val minutes = listOf(0, 15, 30, 45, 60, 90, 120)
        val labels = minutes.map {
            if (it == 0) getString(R.string.sleep_off) else getString(R.string.sleep_minutes, it)
        }
        val selected = minutes.indexOf(sleepMinutes).coerceAtLeast(0)
        showOptionSheet(theme, getString(R.string.sleep_timer), labels, selected) { which ->
            armSleep(minutes[which])
        }
    }

    private fun showAudioSheet() {
        val tracks = engine.audioTracks()
        if (tracks.isEmpty()) {
            toast(getString(R.string.no_audio_tracks))
            return
        }
        val selected = tracks.indexOfFirst { it.id == engine.currentAudioTrack }.coerceAtLeast(0)
        val labels = tracks.map { it.name ?: getString(R.string.track_default, it.id) }
        showOptionSheet(theme, getString(R.string.audio_track), labels, selected) { which ->
            engine.setAudioTrack(tracks[which].id)
            showHud(R.drawable.ic_audiotrack, labels[which])
        }
    }

    private fun showSubtitleSheet() {
        val tracks = engine.subtitleTracks()
        if (tracks.isEmpty()) {
            toast(getString(R.string.no_subtitle_tracks))
            return
        }
        val selected = if (engine.currentSubtitleTrack <= 0) {
            0
        } else {
            (tracks.indexOfFirst { it.id == engine.currentSubtitleTrack } + 1).coerceAtLeast(0)
        }
        val labels = listOf(getString(R.string.track_off)) +
            tracks.map { it.name ?: getString(R.string.track_default, it.id) }
        showOptionSheet(theme, getString(R.string.subtitle_track), labels, selected) { which ->
            engine.setSubtitleTrack(if (which == 0) -1 else tracks[which - 1].id)
            showHud(R.drawable.ic_subtitles, labels[which])
        }
    }

    private fun setSpeed(value: Float) {
        speed = value
        engine.setSpeed(value)
        (controlViews["speed"] as? TextView)?.text = speedLabel(value)
        showHud(R.drawable.ic_speed, getString(R.string.hud_speed, speedLabel(value)))
    }

    private fun cycleAspect() {
        aspectIndex = (aspectIndex + 1) % aspects.size
        engine.setAspect(aspects[aspectIndex].value)
        (controlViews["aspect"] as? TextView)?.text = getString(aspects[aspectIndex].labelRes)
    }

    private fun skipChapter(next: Boolean) {
        if (chapterList.isEmpty()) refreshChapters()
        if (chapterList.isEmpty()) {
            toast(getString(R.string.no_chapters))
            return
        }
        if (next) engine.nextChapter() else engine.previousChapter()
        handler.postDelayed({ refreshChapters() }, 250)
    }

    private fun refreshChapters() {
        chapterList = engine.chapters()
        lastChapterIndex = -2
        updateChapterLabel(engine.player.time)
    }

    private fun updateChapterLabel(timeMs: Long) {
        if (chapterList.isEmpty()) {
            binding.chapterLabel.visibility = View.GONE
            return
        }
        val index = chapterList.indexOfLast { it.startMs <= timeMs }
        if (index == lastChapterIndex) return
        lastChapterIndex = index
        if (index < 0) {
            binding.chapterLabel.visibility = View.GONE
            return
        }
        val chapter = chapterList[index]
        binding.chapterLabel.text = if (chapter.name.isBlank()) {
            getString(R.string.chapter_number, chapter.index + 1)
        } else {
            getString(R.string.chapter_current, chapter.index + 1, chapter.name)
        }
        binding.chapterLabel.visibility = View.VISIBLE
    }

    private fun armSleep(minutes: Int) {
        sleepRunnable?.let { handler.removeCallbacks(it) }
        sleepRunnable = null
        sleepMinutes = minutes
        if (minutes <= 0) {
            showHud(R.drawable.ic_timer, getString(R.string.sleep_cancelled))
            return
        }
        showHud(R.drawable.ic_timer, getString(R.string.sleep_set, minutes))
        sleepRunnable = Runnable {
            engine.stop()
            stopService(Intent(this, PlaybackService::class.java))
            finish()
        }.also {
            handler.postDelayed(it, TimeUnit.MINUTES.toMillis(minutes.toLong()))
        }
    }

    private fun seekBy(delta: Long) {
        val length = if (durationMs > 0) durationMs else engine.player.length
        if (length <= 0) return
        val target = (engine.player.time + delta).coerceIn(0, length)
        engine.seekTo(target)
        val seconds = (abs(delta) / 1000).toInt()
        val signed = if (delta >= 0) seconds else -seconds
        showHud(
            if (delta >= 0) R.drawable.ic_forward_10 else R.drawable.ic_replay_10,
            getString(R.string.hud_seek_delta, signed),
        )
        keepControlsVisible()
    }

    private fun updateSubtitle() {
        val parts = mutableListOf<String>()
        if (queue.size > 1) {
            parts += getString(R.string.queue_position, queueIndex + 1, queue.size)
        }
        if (durationMs > 0) parts += format(durationMs)
        binding.subtitle.text = parts.joinToString("  ·  ")
        binding.subtitle.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun handlePlaybackEnded() {
        uri?.let { db.clear(it.toString()) }
        when {
            loopMode == LoopMode.ONE -> openAt(queueIndex, 0L)

            shuffle && queue.size > 1 -> openAt(randomQueueIndex())
            loopMode == LoopMode.ALL && queue.isNotEmpty() -> openAt((queueIndex + 1) % queue.size)
            queueIndex < queue.lastIndex -> openAt(queueIndex + 1)
            else -> setControlsVisible(true)
        }
    }

    private fun playNext() {
        when {
            shuffle && queue.size > 1 -> openAt(randomQueueIndex())
            queueIndex < queue.lastIndex -> openAt(queueIndex + 1)
            loopMode == LoopMode.ALL && queue.isNotEmpty() -> openAt(0)
        }
    }

    private fun playPrev() {
        when {
            queueIndex > 0 -> openAt(queueIndex - 1)
            loopMode == LoopMode.ALL && queue.isNotEmpty() -> openAt(queue.lastIndex)
        }
    }

    private fun randomQueueIndex(): Int {
        val candidates = queue.indices.filter { it != queueIndex }
        return if (candidates.isEmpty()) queueIndex else candidates.random()
    }

    private fun openIntent(intent: Intent) {
        val newUri = IntentCompat.getParcelableExtra(intent, EXTRA_URI, Uri::class.java) ?: intent.data

        if (newUri == null) {
            savePosition()
            uri = null
            durationMs = 0
            binding.seek.valueTo = 1f
            binding.seek.value = 0f
            binding.timeCurrent.text = format(0)
            binding.timeTotal.text = format(0)
            setTitle("")
            updateSubtitle()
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

    private fun openAt(index: Int, startMs: Long? = null) {
        val target = queue.getOrNull(index) ?: return
        savePosition()
        queueIndex = index
        uri = target
        durationMs = 0
        chapterList = emptyList()
        lastChapterIndex = -2
        abStart = -1L
        abEnd = -1L
        binding.chapterLabel.visibility = View.GONE
        binding.seek.valueTo = 1f
        binding.seek.value = 0f
        binding.timeCurrent.text = format(0)
        binding.timeTotal.text = format(0)
        showTitle(target)
        updateSubtitle()
        engine.open(this, target, startMs ?: db.position(target.toString()))
        engine.setSpeed(speed)
        engine.audioDelayMs = audioDelayMs
        engine.subtitleDelayMs = subtitleDelayMs
        engine.videoScale = zoom
        engine.volume = volumeBoost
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
        binding.title.text = text.ifBlank { getString(R.string.app_name) }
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

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26) {
            enterPictureInPictureMode(PictureInPictureParams.Builder().build())
        }
    }

    private fun lockControls() {
        locked = true
        cancelHide()
        setControlsVisible(false)
        binding.lockButton.visibility = View.VISIBLE
        binding.lockButton.alpha = 0f
        binding.lockButton.animate().alpha(1f).setDuration(160).start()
        showHud(R.drawable.ic_lock, getString(R.string.controls_locked_long))
    }

    private fun unlockControls() {
        locked = false
        binding.lockButton.animate().alpha(0f).setDuration(120)
            .withEndAction { binding.lockButton.visibility = View.GONE }
            .start()
        setControlsVisible(true)
        showHud(R.drawable.ic_lock_open, getString(R.string.controls_unlocked))
    }

    private fun savePosition() {
        val current = uri?.toString() ?: return
        val pos = engine.player.time
        if (durationMs > 0 && pos > durationMs - 5_000) {
            db.clear(current)
        } else if (pos > 5_000) {
            db.save(current, pos, durationMs)
        }
    }

    private fun speedLabel(value: Float): String = getString(R.string.speed_value, value)

    private fun format(ms: Long): String = formatDuration(ms)

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        setControlsVisible(true)
    }

    override fun onPause() {
        super.onPause()
        savePosition()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) setControlsVisible(false) else setControlsVisible(true)
    }

    override fun onDestroy() {
        savePosition()
        handler.removeCallbacksAndMessages(null)
        playingListener?.let { engine.removePlayingListener(it) }
        engine.onTime = null
        engine.onEnded = null
        engine.onBuffering = null
        engine.onError = null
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
        private const val EXTRA_QUEUE = "queue"
        private const val EXTRA_QUEUE_TITLES = "queueTitles"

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
    }
}
