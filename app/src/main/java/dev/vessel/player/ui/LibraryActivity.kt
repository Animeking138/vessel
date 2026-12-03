package dev.vessel.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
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
    private var allItems = ArrayList<MediaItem>()
    private var items = ArrayList<MediaItem>()
    private var loadJob: Job? = null

    private var headerTop = 0
    private var gridBottom = 0
    private var emptyBottom = 0
    private var permissionBottom = 0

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
        enableEdgeToEdge()
        binding = ActivityLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        headerTop = binding.header.paddingTop
        gridBottom = binding.grid.paddingBottom
        emptyBottom = binding.emptyState.paddingBottom
        permissionBottom = binding.permissionPanel.paddingBottom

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
        binding.emptyOpen.setOnClickListener { openFile.launch(arrayOf("video/*", "audio/*")) }
        binding.settings.setOnClickListener { SettingsActivity.start(this) }
        binding.grant.setOnClickListener { requestOrOpenSettings() }
        binding.search.doAfterTextChanged { applyFilter(it?.toString().orEmpty()) }

        applyInsets()
        applyTheme()
        renderPermissionState()
        if (hasAnyAccess()) load() else askForAccess()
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
            binding.grid.setPadding(
                binding.grid.paddingLeft,
                binding.grid.paddingTop,
                binding.grid.paddingRight,
                gridBottom + bars.bottom,
            )
            binding.emptyState.setPadding(
                binding.emptyState.paddingLeft,
                binding.emptyState.paddingTop,
                binding.emptyState.paddingRight,
                emptyBottom + bars.bottom,
            )
            binding.permissionPanel.setPadding(
                binding.permissionPanel.paddingLeft,
                binding.permissionPanel.paddingTop,
                binding.permissionPanel.paddingRight,
                permissionBottom + bars.bottom,
            )
            insets
        }
    }

    private fun switchTo(videos: Boolean) {
        if (this.videos == videos) return
        this.videos = videos
        styleTabs()
        if (hasAnyAccess()) {
            allItems.clear()
            items.clear()
            adapter.submitList(emptyList())
            load()
        } else {
            renderPermissionState()
        }
    }

    private fun applyTheme() {
        theme = ThemeStore(this).load()
        val scale = theme.fontScale

        binding.root.setBackgroundColor(theme.bg)

        binding.logo.background = UiKit.circle(theme.primary)
        UiKit.tint(binding.logoIcon, theme.onPrimary)

        binding.title.setTextColor(theme.text)
        binding.title.textSize = 27f * scale
        binding.tagline.setTextColor(theme.textDim)
        binding.tagline.textSize = 12f * scale

        listOf(binding.open, binding.settings).forEach { button ->
            button.background = UiKit.circle(theme.surface)
            UiKit.tint(button, theme.text)
        }

        binding.tabs.background = UiKit.rounded(theme.surface, dp(22f))
        styleTabs()

        binding.searchBox.background = UiKit.rounded(theme.surface, dp(16f))
        UiKit.tint(binding.searchIcon, theme.textDim)
        binding.search.setTextColor(theme.text)
        binding.search.setHintTextColor(theme.textDim)
        binding.search.textSize = 14f * scale

        binding.progress.indeterminateTintList = ColorStateList.valueOf(theme.primary)

        binding.status.setTextColor(theme.textDim)
        binding.status.textSize = 13f * scale

        binding.emptyIconBox.background = UiKit.circle(theme.surface)
        UiKit.tint(binding.emptyIcon, theme.primary)
        binding.emptyTitle.setTextColor(theme.text)
        binding.emptyTitle.textSize = 20f * scale
        binding.emptyBody.setTextColor(theme.textDim)
        binding.emptyBody.textSize = 14f * scale
        binding.emptyOpen.backgroundTintList = ColorStateList.valueOf(theme.primary)
        binding.emptyOpen.setTextColor(theme.onPrimary)
        binding.emptyOpen.textSize = 14f * scale

        binding.permissionCard.background = UiKit.rounded(
            UiKit.elevated(theme, 0.08f),
            dp(26f),
            UiKit.outline(theme),
            dpInt(1f),
        )
        binding.permissionIconBox.background = UiKit.circle(theme.surface)
        UiKit.tint(binding.permissionIcon, theme.primary)
        binding.permissionTitle.setTextColor(theme.text)
        binding.permissionTitle.textSize = 20f * scale
        binding.permissionBody.setTextColor(theme.textDim)
        binding.permissionBody.textSize = 14f * scale
        binding.grant.backgroundTintList = ColorStateList.valueOf(theme.primary)
        binding.grant.setTextColor(theme.onPrimary)
        binding.grant.textSize = 14f * scale

        adapter.setTheme(theme)
        updateColumns()
    }

    private fun updateColumns() {
        val widthDp = resources.configuration.screenWidthDp
        val span = (widthDp / 190).coerceAtLeast(theme.columns).coerceIn(2, 6)
        val manager = binding.grid.layoutManager as? GridLayoutManager
        if (manager?.spanCount != span) {
            binding.grid.layoutManager = GridLayoutManager(this, span)
        }
    }

    private fun styleTabs() {
        styleChip(binding.videos, videos, R.drawable.ic_movie)
        styleChip(binding.audio, !videos, R.drawable.ic_music_note)
    }

    private fun styleChip(view: TextView, active: Boolean, icon: Int) {
        view.setTextColor(if (active) theme.onPrimary else theme.text)
        view.textSize = 13f * theme.fontScale
        view.background = if (active) UiKit.rounded(theme.primary, dp(18f)) else null
        view.setCompoundDrawablesWithIntrinsicBounds(icon, 0, 0, 0)
        view.compoundDrawableTintList = ColorStateList.valueOf(
            if (active) theme.onPrimary else theme.textDim
        )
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
        binding.searchBox.visibility = if (allowed) View.VISIBLE else View.GONE
        binding.grant.text = getString(if (canAskAgain()) R.string.grant_access else R.string.open_settings)
        if (allowed) {
            applyFilter()
        } else {
            binding.grid.visibility = View.GONE
            binding.emptyState.visibility = View.GONE
            binding.status.visibility = View.GONE
            binding.progress.visibility = View.GONE
        }
    }

    private fun applyFilter(raw: String = binding.search.text?.toString().orEmpty()) {
        val query = raw.trim()
        val filtered = if (query.isEmpty()) {
            ArrayList(allItems)
        } else {
            ArrayList(allItems.filter { it.title.contains(query, ignoreCase = true) })
        }
        items = filtered
        adapter.submitList(filtered)

        if (!hasAnyAccess()) return

        binding.status.visibility = if (allItems.isEmpty() && query.isEmpty()) View.GONE else View.VISIBLE
        binding.status.text = when {
            allItems.isEmpty() -> ""
            query.isNotEmpty() -> getString(R.string.library_count_filtered, filtered.size, allItems.size)
            else -> getString(
                if (videos) R.string.library_count_videos else R.string.library_count_audio,
                allItems.size,
            )
        }

        val showEmpty = filtered.isEmpty()
        binding.emptyState.visibility = if (showEmpty) View.VISIBLE else View.GONE
        binding.grid.visibility = if (showEmpty) View.GONE else View.VISIBLE

        if (showEmpty) {
            val searching = query.isNotEmpty()
            binding.emptyTitle.setText(
                when {
                    searching -> R.string.empty_search_title
                    videos -> R.string.empty_videos_title
                    else -> R.string.empty_audio_title
                }
            )
            binding.emptyBody.setText(
                when {
                    searching -> R.string.empty_search_body
                    videos -> R.string.empty_videos_body
                    else -> R.string.empty_audio_body
                }
            )
            binding.emptyOpen.visibility = if (searching) View.GONE else View.VISIBLE
            binding.emptyIcon.setImageResource(
                when {
                    searching -> R.drawable.ic_search
                    videos -> R.drawable.ic_movie
                    else -> R.drawable.ic_music_note
                }
            )
        }
    }

    private fun load(silent: Boolean = false) {
        if (!hasAnyAccess()) {
            renderPermissionState()
            return
        }
        loadJob?.cancel()
        if (!silent) {
            binding.progress.visibility = View.VISIBLE
            binding.emptyState.visibility = View.GONE
            binding.status.visibility = View.GONE
        }

        loadJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val repo = LibraryRepo(contentResolver)
                    if (videos) repo.videos() else repo.audio()
                }
            }
            binding.progress.visibility = View.GONE

            result.onSuccess { loaded ->
                allItems = ArrayList(loaded)
                applyFilter()
            }.onFailure {
                allItems.clear()
                items.clear()
                adapter.submitList(emptyList())
                binding.grid.visibility = View.GONE
                binding.emptyState.visibility = View.GONE
                binding.status.visibility = View.VISIBLE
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
