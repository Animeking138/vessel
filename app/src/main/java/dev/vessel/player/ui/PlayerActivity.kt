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
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

class PlayerActivity : AppCompatActivity() {

    private data class AspectOption(val labelRes: Int, val value: String?)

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
    private var queue: ArrayList<Uri> = ArrayList()
    private val queueTitles = HashMap<String, String>()
    private var queueIndex = 0
    private var speed = 1f
    private var aspectIndex = 0
    private var sleepMinutes = 0

    private val handler = Handler(Looper.getMainLooper())
    private var hideRunnable: Runnable? = null
    private var hudRunnable: Runnable? = null
    private var sleepRunnable: Runnable? = null

    private val controlViews = LinkedHashMap<String, View>()

    private val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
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
        controlViews["close"] = iconButton(R.drawable.ic_close, R.string.close) { finish() }
        controlViews["play"] = iconButton(R.drawable.ic_play_arrow, R.string.play) {
            engine.togglePlay()
        }
        controlViews["next"] = iconButton(R.drawable.ic_skip_next, R.string.next) { playNext() }
        controlViews["prev"] = iconButton(R.drawable.ic_skip_previous, R.string.prev) { playPrev() }
        controlViews["speed"] = pillButton(speedLabel(speed)) { showSpeedSheet() }
        controlViews["audio"] = iconButton(R.drawable.ic_audiotrack, R.string.audio_track) {
            showAudioSheet()
        }
        controlViews["subs"] = iconButton(R.drawable.ic_subtitles, R.string.subtitle_track) {
            showSubtitleSheet()
        }
        controlViews["aspect"] = pillButton(getString(R.string.aspect_fit)) { showAspectSheet() }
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
            layoutParams = LinearLayout.LayoutParams(dpInt(44f), dpInt(44f)).apply {
                marginStart = dpInt(2f)
                marginEnd = dpInt(2f)
            }
            background = ContextCompat.getDrawable(this@PlayerActivity, R.drawable.bg_control_circle)
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dpInt(11f), dpInt(11f), dpInt(11f), dpInt(11f))
            contentDescription = getString(descriptionRes)
            setOnClickListener {
                keepControlsVisible()
                onClick()
            }
        }

    private fun pillButton(text: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dpInt(44f),
            ).apply {
                marginStart = dpInt(2f)
                marginEnd = dpInt(2f)
            }
            this.text = text
            gravity = android.view.Gravity.CENTER
            minWidth = dpInt(56f)
            setPadding(dpInt(12f), 0, dpInt(12f), 0)
            textSize = 12f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setOnClickListener {
                keepControlsVisible()
                onClick()
            }
        }

    private fun applyButtonOrder() {
        binding.buttons.removeAllViews()
        theme.buttons.forEach { name ->
            controlViews[name]?.let { binding.buttons.addView(it) }
        }
    }

    private fun setupEngine() {
        val playState: (Boolean) -> Unit = { bindPlaying(it) }
        playingListener = playState
        engine.addPlayingListener(playState)
        engine.onEnded = { playNext() }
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
            updateSubtitle()
        }
    }

    private fun setupControls() {
        binding.back.setOnClickListener { finish() }
        binding.more.setOnClickListener { showMoreSheet() }
        binding.playCenter.setOnClickListener {
            keepControlsVisible()
            engine.togglePlay()
        }
        binding.replay.setOnClickListener { seekBy(-10_000) }
        binding.forward.setOnClickListener { seekBy(10_000) }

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
            if (controlsVisible) setControlsVisible(false) else setControlsVisible(true)
        }
        binding.gestures.onSeekRelative = { fraction ->
            if (durationMs > 0) {
                val target = (engine.player.time + (durationMs * fraction).toLong())
                    .coerceIn(0, durationMs)
                engine.seekTo(target)
                showHud(R.drawable.ic_forward_10, format(target))
            }
        }
        binding.gestures.onVolumeDelta = { delta ->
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
                showHud(R.drawable.ic_volume_up, getString(R.string.hud_volume, percent))
            }
        }
        binding.gestures.onBrightnessDelta = { delta ->
            val lp = window.attributes
            val current = if (lp.screenBrightness >= 0f) lp.screenBrightness else 0.5f
            val target = (current - delta).coerceIn(0.02f, 1f)
            lp.screenBrightness = target
            window.attributes = lp
            showHud(
                R.drawable.ic_brightness_6,
                getString(R.string.hud_brightness, (target * 100).roundToInt()),
            )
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

        binding.playCenter.background = UiKit.circle(theme.primary)
        binding.playCenter.imageTintList = ColorStateList.valueOf(theme.onPrimary)

        listOf(binding.back, binding.more, binding.replay, binding.forward).forEach {
            it.imageTintList = ColorStateList.valueOf(theme.text)
        }

        controlViews.forEach { (_, view) ->
            when (view) {
                is ImageButton -> view.imageTintList = ColorStateList.valueOf(theme.text)
                is TextView -> {
                    view.setTextColor(theme.text)
                    view.background = UiKit.rounded(theme.surface, dp(18f))
                }
            }
        }

        UiKit.tint(binding.hudIcon, theme.text)
        binding.hudText.setTextColor(theme.text)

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
            cancelHide()
            setControlsVisible(true)
        }
    }

    private fun setControlsVisible(visible: Boolean) {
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
        if (!controlsVisible) setControlsVisible(true) else scheduleHide()
    }

    private fun scheduleHide() {
        cancelHide()
        if (!playing || userSeeking) return
        hideRunnable = Runnable { setControlsVisible(false) }.also {
            handler.postDelayed(it, 4_000)
        }
    }

    private fun cancelHide() {
        hideRunnable?.let { handler.removeCallbacks(it) }
        hideRunnable = null
    }

    private fun showHud(iconRes: Int, text: String) {
        binding.hud.visibility = View.VISIBLE
        binding.hudIcon.setImageResource(iconRes)
        UiKit.tint(binding.hudIcon, theme.text)
        binding.hudText.text = text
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
            "lock" -> toast(getString(R.string.controls_locked))
        }
    }

    private fun showMoreSheet() {
        val options = listOf(
            getString(R.string.audio_track),
            getString(R.string.subtitle_track),
            getString(R.string.playback_speed),
            getString(R.string.aspect_ratio),
            getString(R.string.sleep_timer),
            getString(R.string.pip),
            getString(R.string.theme_settings),
        )
        showOptionSheet(theme, getString(R.string.playback_options), options) { which ->
            when (which) {
                0 -> showAudioSheet()
                1 -> showSubtitleSheet()
                2 -> showSpeedSheet()
                3 -> showAspectSheet()
                4 -> showSleepSheet()
                5 -> enterPip()
                6 -> SettingsActivity.start(this)
            }
        }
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

    private fun playNext() {
        if (queueIndex + 1 <= queue.lastIndex) openAt(queueIndex + 1)
    }

    private fun playPrev() {
        if (queueIndex > 0) openAt(queueIndex - 1)
    }

    private fun openIntent(intent: Intent) {
        savePosition()
        val newUri = IntentCompat.getParcelableExtra(intent, EXTRA_URI, Uri::class.java) ?: intent.data
        durationMs = 0
        binding.seek.valueTo = 1f
        binding.seek.value = 0f
        binding.timeCurrent.text = format(0)
        binding.timeTotal.text = format(0)

        if (newUri == null) {
            uri = null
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

    private fun openAt(index: Int) {
        val target = queue.getOrNull(index) ?: return
        queueIndex = index
        uri = target
        durationMs = 0
        binding.seek.valueTo = 1f
        binding.seek.value = 0f
        binding.timeCurrent.text = format(0)
        binding.timeTotal.text = format(0)
        showTitle(target)
        updateSubtitle()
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
