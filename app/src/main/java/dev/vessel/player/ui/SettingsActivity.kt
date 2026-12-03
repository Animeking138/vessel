package dev.vessel.player.ui

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.slider.Slider
import dev.vessel.player.R
import dev.vessel.player.databinding.ActivitySettingsBinding
import dev.vessel.player.databinding.ItemSettingRowBinding
import dev.vessel.player.databinding.ItemThemePresetBinding
import dev.vessel.player.theme.GestureResolver
import dev.vessel.player.theme.ThemeSpec
import dev.vessel.player.theme.ThemeStore
import dev.vessel.player.theme.Themes
import kotlin.math.roundToInt

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var store: ThemeStore
    private var theme: ThemeSpec = ThemeSpec()

    private var headerTop = 0
    private var contentBottom = 0

    private val importTheme = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            theme = store.saveFromJson(text)
            render()
            toast(getString(R.string.theme_applied, theme.name))
        }.onFailure { toast(getString(R.string.import_failed)) }
    }

    private val exportTheme = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            contentResolver.openOutputStream(uri)!!.use { it.write(store.exportJson(theme).toByteArray()) }
            toast(getString(R.string.export_done))
        }.onFailure { toast(getString(R.string.import_failed)) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        store = ThemeStore(this)
        theme = store.load()

        headerTop = binding.header.paddingTop
        contentBottom = binding.content.paddingBottom

        binding.back.setOnClickListener { finish() }
        binding.importTheme.setOnClickListener { importTheme.launch(arrayOf("application/json", "text/*")) }
        binding.exportTheme.setOnClickListener { exportTheme.launch("theme.json") }

        binding.fontScale.valueFrom = 0.8f
        binding.fontScale.valueTo = 2f
        binding.fontScale.stepSize = 0.05f
        binding.fontScale.addOnChangeListener { _, value, fromUser ->
            binding.fontValue.text = "${(value * 100).roundToInt()}%"
            if (fromUser) theme = theme.copy(fontScale = value)
        }
        binding.fontScale.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) = Unit

            override fun onStopTrackingTouch(slider: Slider) {
                store.save(theme)
                render()
            }
        })

        applyInsets()
        render()
    }

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.header.setPaddingRelative(
                binding.header.paddingLeft,
                headerTop + bars.top,
                binding.header.paddingRight,
                binding.header.paddingBottom,
            )
            binding.content.setPadding(
                binding.content.paddingLeft,
                binding.content.paddingTop,
                binding.content.paddingRight,
                contentBottom + bars.bottom,
            )
            insets
        }
    }

    private fun render() {
        val scale = theme.fontScale
        binding.root.setBackgroundColor(theme.bg)

        binding.back.background = UiKit.circle(theme.surface)
        UiKit.tint(binding.back, theme.text)

        binding.title.setTextColor(theme.text)
        binding.title.textSize = 25f * scale
        binding.subtitle.text = theme.name
        binding.subtitle.setTextColor(theme.textDim)
        binding.subtitle.textSize = 12f * scale

        listOf(binding.themeLabel, binding.typeLabel, binding.gestureLabel).forEach {
            it.setTextColor(theme.primary)
            it.textSize = 11f * scale
        }

        binding.fontValue.setTextColor(theme.textDim)
        binding.fontValue.textSize = 14f * scale
        binding.fontScale.value = theme.fontScale.coerceIn(0.8f, 2f)
        binding.fontValue.text = "${(binding.fontScale.value * 100).roundToInt()}%"
        styleSlider()

        binding.importTheme.backgroundTintList = ColorStateList.valueOf(theme.primary)
        binding.importTheme.setTextColor(theme.onPrimary)
        binding.importTheme.textSize = 14f * scale

        binding.exportTheme.backgroundTintList = ColorStateList.valueOf(theme.surface)
        binding.exportTheme.setTextColor(theme.text)
        binding.exportTheme.strokeColor = ColorStateList.valueOf(UiKit.outline(theme))
        binding.exportTheme.strokeWidth = dpInt(1f)
        binding.exportTheme.textSize = 14f * scale

        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty()
        binding.version.text = getString(R.string.version_line, getString(R.string.app_name), version)
        binding.version.setTextColor(UiKit.muted(theme, 0x66))

        renderPresets(scale)
        renderGestures(scale)
    }

    private fun styleSlider() {
        binding.fontScale.setTrackActiveTintList(ColorStateList.valueOf(theme.primary))
        binding.fontScale.setTrackInactiveTintList(ColorStateList.valueOf(theme.seekbarBuffer))
        binding.fontScale.setThumbTintList(ColorStateList.valueOf(theme.primary))
        binding.fontScale.setHaloTintList(ColorStateList.valueOf(UiKit.primaryMuted(theme, 0x22)))
        binding.fontScale.setTrackHeight(dpInt(4f))
        binding.fontScale.setThumbRadius(dpInt(8f))
    }

    private fun renderPresets(scale: Float) {
        binding.presets.removeAllViews()
        Themes.presets.forEach { preset ->
            val row = ItemThemePresetBinding.inflate(layoutInflater, binding.presets, false)
            val active = preset.name == theme.name

            row.root.background = UiKit.rounded(
                if (active) UiKit.primaryMuted(theme, 0x24) else UiKit.elevated(theme, 0.05f),
                dp(18f),
                if (active) theme.primary else UiKit.outline(theme),
                dpInt(1f),
            )
            row.swatch.background = UiKit.rounded(preset.primary, dp(14f))
            row.swatch.imageTintList = ColorStateList.valueOf(preset.onPrimary)

            row.name.text = preset.name
            row.name.setTextColor(theme.text)
            row.name.textSize = 15f * scale
            row.summary.text = getString(
                R.string.theme_summary,
                preset.columns,
                getString(if (preset.cornerRadius == 0) R.string.sharp else R.string.rounded),
            )
            row.summary.setTextColor(theme.textDim)
            row.summary.textSize = 12f * scale

            row.check.visibility = if (active) View.VISIBLE else View.INVISIBLE
            row.check.imageTintList = ColorStateList.valueOf(theme.primary)

            row.root.setOnClickListener {
                theme = preset
                store.save(theme)
                render()
            }
            binding.presets.addView(row.root)
        }
    }

    private fun renderGestures(scale: Float) {
        binding.gestures.removeAllViews()
        theme.gestures.forEach { (gesture, action) ->
            val row = ItemSettingRowBinding.inflate(layoutInflater, binding.gestures, false)
            row.root.background = UiKit.rounded(UiKit.elevated(theme, 0.05f), dp(14f))
            row.title.text = gestureLabel(gesture)
            row.title.setTextColor(theme.text)
            row.title.textSize = 14f * scale
            row.value.text = actionLabel(action)
            row.value.setTextColor(theme.textDim)
            row.value.textSize = 12f * scale
            row.chevron.imageTintList = ColorStateList.valueOf(theme.textDim)
            row.root.setOnClickListener { chooseAction(gesture, action) }
            binding.gestures.addView(row.root)
        }
    }

    private fun chooseAction(gesture: String, current: String) {
        val actions = GestureResolver.actions
        val checked = actions.indexOf(current).coerceAtLeast(0)
        showOptionSheet(
            theme = theme,
            title = gestureLabel(gesture),
            options = actions.map { actionLabel(it) },
            selectedIndex = checked,
        ) { which ->
            theme = theme.copy(gestures = theme.gestures + (gesture to actions[which]))
            store.save(theme)
            render()
        }
    }

    private fun gestureLabel(key: String): String = when (key) {
        "drag_horizontal" -> getString(R.string.gesture_drag_horizontal)
        "drag_vertical" -> getString(R.string.gesture_drag_vertical)
        "left.drag_vertical" -> getString(R.string.gesture_left_drag_vertical)
        "right.drag_vertical" -> getString(R.string.gesture_right_drag_vertical)
        "doubletap_left" -> getString(R.string.gesture_doubletap_left)
        "doubletap_right" -> getString(R.string.gesture_doubletap_right)
        "doubletap_center" -> getString(R.string.gesture_doubletap_center)
        "tap" -> getString(R.string.gesture_tap)
        "longpress" -> getString(R.string.gesture_longpress)
        "swipe_up" -> getString(R.string.gesture_swipe_up)
        "swipe_down" -> getString(R.string.gesture_swipe_down)
        else -> key.replace('_', ' ').replace('.', ' ')
    }

    private fun actionLabel(action: String): String = when (action) {
        GestureResolver.NONE -> getString(R.string.action_none)
        "seek" -> getString(R.string.action_seek)
        "seek_fwd_10" -> getString(R.string.action_seek_fwd_10)
        "seek_fwd_30" -> getString(R.string.action_seek_fwd_30)
        "seek_back_10" -> getString(R.string.action_seek_back_10)
        "seek_back_30" -> getString(R.string.action_seek_back_30)
        "play_pause" -> getString(R.string.action_play_pause)
        "volume" -> getString(R.string.action_volume)
        "brightness" -> getString(R.string.action_brightness)
        "speed_1x" -> getString(R.string.action_speed_1x)
        "speed_2x" -> getString(R.string.action_speed_2x)
        "subtitle_track" -> getString(R.string.action_subtitle_track)
        "audio_track" -> getString(R.string.action_audio_track)
        "aspect" -> getString(R.string.action_aspect)
        "pip" -> getString(R.string.action_pip)
        "fullscreen" -> getString(R.string.action_fullscreen)
        "lock" -> getString(R.string.action_lock)
        "next" -> getString(R.string.action_next)
        "prev" -> getString(R.string.action_prev)
        else -> action.replace('_', ' ')
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
    }
}
