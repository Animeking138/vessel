package dev.vessel.player.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import dev.vessel.player.R
import dev.vessel.player.databinding.ActivitySettingsBinding
import dev.vessel.player.theme.GestureResolver
import dev.vessel.player.theme.ThemeSpec
import dev.vessel.player.theme.ThemeStore
import dev.vessel.player.theme.Themes

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var store: ThemeStore
    private var theme: ThemeSpec = ThemeSpec()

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
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        store = ThemeStore(this)
        theme = store.load()

        binding.importTheme.setOnClickListener { importTheme.launch(arrayOf("application/json", "text/*")) }
        binding.exportTheme.setOnClickListener { exportTheme.launch("theme.json") }

        binding.fontScale.max = 200
        binding.fontScale.progress = (theme.fontScale * 100).toInt()
        binding.fontScale.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: android.widget.SeekBar, progress: Int, fromUser: Boolean) {
                theme = theme.copy(fontScale = progress / 100f)
                store.save(theme)
            }

            override fun onStartTrackingTouch(bar: android.widget.SeekBar) {}

            override fun onStopTrackingTouch(bar: android.widget.SeekBar) {}
        })

        render()
    }

    private fun render() {
        binding.content.setBackgroundColor(theme.bg)
        binding.presets.removeAllViews()
        Themes.presets.forEach { preset ->
            val active = preset.name == theme.name
            val button = Button(this).apply {
                text = if (active) "● ${preset.name}" else "○ ${preset.name}"
                setTextColor(if (active) theme.primary else theme.text)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setBackgroundColor(theme.surface)
                setOnClickListener {
                    theme = preset
                    store.save(preset)
                    render()
                }
            }
            binding.presets.addView(button, rowParams())
        }

        binding.gestures.removeAllViews()
        theme.gestures.forEach { (gesture, action) ->
            val button = Button(this).apply {
                text = "$gesture: $action"
                setTextColor(theme.textDim)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setBackgroundColor(theme.surface)
                setOnClickListener { chooseAction(gesture, action) }
            }
            binding.gestures.addView(button, rowParams())
        }
    }

    private fun chooseAction(gesture: String, current: String) {
        val actions = GestureResolver.actions
        val checked = actions.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(gesture)
            .setSingleChoiceItems(actions.toTypedArray(), checked) { dialog, which ->
                theme = theme.copy(gestures = theme.gestures + (gesture to actions[which]))
                store.save(theme)
                render()
                dialog.dismiss()
            }
            .show()
    }

    private fun rowParams() = android.widget.LinearLayout.LayoutParams(
        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
    )

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, SettingsActivity::class.java))
        }
    }
}
