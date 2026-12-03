package dev.vessel.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import dev.vessel.player.R
import dev.vessel.player.data.LibraryRepo
import dev.vessel.player.data.MediaItem
import dev.vessel.player.databinding.ActivityLibraryBinding
import dev.vessel.player.theme.ThemeSpec
import dev.vessel.player.theme.ThemeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLibraryBinding
    private lateinit var adapter: MediaAdapter
    private var videos = true
    private var theme = ThemeSpec()
    private var items = ArrayList<MediaItem>()
    private var loadJob: Job? = null

    private val askPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        renderPermissionState()
        load()
    }

    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { PlayerActivity.start(this, it, null) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = MediaAdapter(lifecycleScope) { item ->
            PlayerActivity.start(
                this,
                item.uri,
                item.title,
                items.map { it.uri },
                items.map { it.title },
            )
        }
        binding.grid.adapter = adapter

        binding.videos.setOnClickListener { switchTo(videos = true) }
        binding.audio.setOnClickListener { switchTo(videos = false) }
        binding.open.setOnClickListener { openFile.launch(arrayOf("video/*", "audio/*")) }
        binding.settings.setOnClickListener { SettingsActivity.start(this) }
        binding.grant.setOnClickListener { requestOrOpenSettings() }

        applyTheme()
        renderPermissionState()
        if (hasAnyAccess()) load() else askForAccess()
    }

    private fun switchTo(videos: Boolean) {
        if (this.videos == videos) return
        this.videos = videos
        styleTabs()
        if (hasAnyAccess()) load() else renderPermissionState()
    }

    private fun applyTheme() {
        theme = ThemeStore(this).load()
        binding.root.setBackgroundColor(theme.bg)
        binding.title.setTextColor(theme.text)
        binding.title.textSize = 20f * theme.fontScale
        binding.status.setTextColor(theme.textDim)
        binding.status.textSize = 13f * theme.fontScale
        binding.permissionTitle.setTextColor(theme.text)
        binding.permissionBody.setTextColor(theme.textDim)
        binding.grant.setTextColor(theme.onPrimary)
        binding.grant.backgroundTintList = ColorStateList.valueOf(theme.primary)
        binding.progress.indeterminateTintList = ColorStateList.valueOf(theme.primary)

        val manager = binding.grid.layoutManager as? GridLayoutManager
        if (manager?.spanCount != theme.columns) {
            binding.grid.layoutManager = GridLayoutManager(this, theme.columns)
        }
        styleTabs()
        adapter.setTheme(theme)
    }

    private fun styleTabs() {
        styleChip(binding.videos, videos)
        styleChip(binding.audio, !videos)
        styleFlat(binding.open)
        styleFlat(binding.settings)
    }

    private fun styleChip(view: TextView, active: Boolean) {
        view.setTextColor(if (active) theme.onPrimary else theme.text)
        view.textSize = 13f * theme.fontScale
        view.background = pill(if (active) theme.primary else theme.surface)
    }

    private fun styleFlat(view: TextView) {
        view.setTextColor(theme.primary)
        view.textSize = 13f * theme.fontScale
        view.background = pill(theme.surface)
    }

    private fun pill(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 18f * resources.displayMetrics.density
        setColor(color)
    }

    private fun corePermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    private fun permissionsToRequest(): Array<String> =
        if (Build.VERSION.SDK_INT >= 34) {
            corePermissions() + Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        } else {
            corePermissions()
        }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** Full access, or Android 14+ "selected photos" access which is enough to browse. */
    private fun hasAnyAccess(): Boolean {
        if (corePermissions().all(::granted)) return true
        return Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    }

    private fun canAskAgain(): Boolean {
        val asked = getPreferences(MODE_PRIVATE).getBoolean(PREF_ASKED, false)
        return !asked || permissionsToRequest().any { shouldShowRequestPermissionRationale(it) }
    }

    private fun askForAccess() {
        if (!canAskAgain()) return
        getPreferences(MODE_PRIVATE).edit().putBoolean(PREF_ASKED, true).apply()
        askPermissions.launch(permissionsToRequest())
    }

    private fun requestOrOpenSettings() {
        if (hasAnyAccess()) {
            load()
            return
        }
        if (canAskAgain()) {
            askForAccess()
        } else {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null),
                )
            )
        }
    }

    private fun renderPermissionState() {
        val allowed = hasAnyAccess()
        binding.permissionPanel.visibility = if (allowed) View.GONE else View.VISIBLE
        binding.grid.visibility = if (allowed) View.VISIBLE else View.GONE
        binding.status.visibility = if (allowed) View.VISIBLE else View.GONE
        binding.grant.text = getString(if (canAskAgain()) R.string.grant_access else R.string.open_settings)
        if (!allowed) binding.progress.visibility = View.GONE
    }

    private fun load(silent: Boolean = false) {
        if (!hasAnyAccess()) {
            renderPermissionState()
            return
        }
        renderPermissionState()
        loadJob?.cancel()
        if (!silent) binding.progress.visibility = View.VISIBLE

        loadJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repo = LibraryRepo(contentResolver)
                    if (videos) repo.videos() else repo.audio()
                }
            }
            binding.progress.visibility = View.GONE

            result.onSuccess { loaded ->
                items = ArrayList(loaded)
                adapter.submitList(loaded)
                binding.status.text = when {
                    loaded.isEmpty() ->
                        getString(if (videos) R.string.library_empty_videos else R.string.library_empty_audio)
                    else ->
                        getString(if (videos) R.string.library_count_videos else R.string.library_count_audio, loaded.size)
                }
            }.onFailure {
                binding.status.text = getString(R.string.library_audio_blocked)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyTheme()
        renderPermissionState()
        if (hasAnyAccess()) load(silent = true)
    }

    companion object {
        private const val PREF_ASKED = "asked_for_permissions"
    }
}
