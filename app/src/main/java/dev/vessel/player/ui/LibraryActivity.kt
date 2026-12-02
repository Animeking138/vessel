package dev.vessel.player.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import dev.vessel.player.R
import dev.vessel.player.data.LibraryRepo
import dev.vessel.player.data.MediaItem
import dev.vessel.player.databinding.ActivityLibraryBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLibraryBinding
    private lateinit var adapter: MediaAdapter
    private var videos = true

    private val askPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { load() }

    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { PlayerActivity.start(this, it, null) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = MediaAdapter(lifecycleScope) { PlayerActivity.start(this, it.uri, it.title) }
        binding.grid.layoutManager = GridLayoutManager(this, 3)
        binding.grid.adapter = adapter

        binding.videos.setOnClickListener { videos = true; load() }
        binding.audio.setOnClickListener { videos = false; load() }
        binding.open.setOnClickListener { openFile.launch(arrayOf("video/*", "audio/*")) }

        if (hasPermissions()) load() else askPermissions.launch(requiredPermissions())
    }

    private fun hasPermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }

    private fun load() {
        if (!hasPermissions()) return
        binding.status.text = null
        lifecycleScope.launch {
            val items: List<MediaItem> = withContext(Dispatchers.IO) {
                val repo = LibraryRepo(contentResolver)
                if (videos) repo.videos() else repo.audio()
            }
            adapter.submit(items)
            binding.status.text = if (items.isEmpty()) getString(R.string.library_empty) else null
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }
}
