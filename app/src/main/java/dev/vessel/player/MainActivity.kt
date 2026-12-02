package dev.vessel.player

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import android.widget.Button
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import dev.vessel.player.databinding.ActivityMainBinding
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** M0: pick any file and play it. Replaced by the real library + player in M1. */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var libVlc: LibVLC
    private lateinit var player: MediaPlayer
    private var pfdHolder: ParcelFileDescriptor? = null

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { play(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        videoLayout = binding.video

        libVlc = LibVLC(this, arrayListOf("--no-drop-late-frames", "--no-skip-frames"))
        player = MediaPlayer(libVlc).apply {
            attachViews(videoLayout, null, false, false)
        }

        binding.pick.setOnClickListener { pick.launch(arrayOf("video/*", "audio/*")) }

        if (intent.action == Intent.ACTION_VIEW) intent.data?.let { play(it) }
    }

    private fun play(uri: Uri) {
        // libVLC cannot open content:// MRLs directly; hand it the raw descriptor instead.
        val pfd = try {
            if (uri.scheme == "content") contentResolver.openFileDescriptor(uri, "r")
            else ParcelFileDescriptor.open(File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (e: Exception) {
            Log.e(TAG, "cannot open $uri", e)
            null
        } ?: return
        pfdHolder?.close()
        pfdHolder = pfd

        val media = Media(libVlc, pfd.fileDescriptor).apply { setHWDecoderEnabled(true, false) }
        player.media = media
        media.release()
        player.play()
    }

    override fun onDestroy() {
        player.detachViews()
        player.release()
        libVlc.release()
        pfdHolder?.close()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Vessel"
    }
}
