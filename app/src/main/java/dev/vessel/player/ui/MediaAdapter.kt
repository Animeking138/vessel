package dev.vessel.player.ui

import android.content.ContentResolver
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import dev.vessel.player.R
import dev.vessel.player.data.MediaItem
import dev.vessel.player.databinding.ItemMediaBinding
import dev.vessel.player.theme.ThemeSpec
import dev.vessel.player.util.formatDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Grid tiles: rounded artwork, duration badge, title, and a themed placeholder. */
class MediaAdapter(
    private val scope: CoroutineScope,
    private val onClick: (MediaItem) -> Unit,
) : ListAdapter<MediaItem, MediaAdapter.Holder>(Diff) {

    private var theme = ThemeSpec()
    private val thumbs = LruCache<String, Bitmap>(64)

    fun setTheme(spec: ThemeSpec) {
        theme = spec
        if (itemCount > 0) notifyItemRangeChanged(0, itemCount)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemMediaBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class Holder(private val binding: ItemMediaBinding) : RecyclerView.ViewHolder(binding.root) {

        private val density = binding.root.resources.displayMetrics.density

        fun bind(item: MediaItem) {
            binding.thumbCard.radius = theme.cornerRadius * density
            binding.thumbCard.setCardBackgroundColor(theme.surface)
            binding.thumbCard.strokeWidth = 0
            binding.thumbCard.rippleColor = ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(theme.primary, 0x55)
            )
            binding.thumbFrame.ratio = if (item.isVideo) 16f / 9f else 1f
            binding.thumb.setBackgroundColor(theme.surface)
            binding.thumb.tag = item.uri.toString()

            binding.title.visibility = if (theme.showTitles) View.VISIBLE else View.GONE
            binding.title.text = item.title
            binding.title.setTextColor(theme.text)
            binding.title.textSize = 13f * theme.fontScale

            binding.duration.visibility = if (item.durationMs > 0) View.VISIBLE else View.GONE
            binding.duration.text = formatDuration(item.durationMs)
            binding.duration.setTextColor(theme.text)
            binding.duration.backgroundTintList = ColorStateList.valueOf(theme.scrim)
            binding.duration.textSize = 10f * theme.fontScale

            binding.thumbCard.setOnClickListener { onClick(item) }
            binding.root.setOnClickListener { onClick(item) }

            val cached = thumbs.get(item.uri.toString())
            if (cached != null) {
                showBitmap(cached)
            } else {
                showPlaceholder(item)
                if (item.isVideo) loadThumbnail(item)
            }
        }

        private fun showBitmap(bitmap: Bitmap) {
            binding.thumb.imageTintList = null
            binding.thumb.scaleType = ImageView.ScaleType.CENTER_CROP
            binding.thumb.setImageBitmap(bitmap)
        }

        private fun showPlaceholder(item: MediaItem) {
            binding.thumb.setImageResource(if (item.isVideo) R.drawable.ic_movie else R.drawable.ic_music_note)
            binding.thumb.scaleType = ImageView.ScaleType.CENTER
            binding.thumb.imageTintList = ColorStateList.valueOf(theme.textDim)
        }

        private fun loadThumbnail(item: MediaItem) {
            val token = item.uri.toString()
            val resolver = binding.root.context.contentResolver
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) { thumbnail(resolver, item) } ?: return@launch
                thumbs.put(token, bitmap)
                if (binding.thumb.tag == token) showBitmap(bitmap)
            }
        }
    }

    /** Platform thumbnail API on 29+, legacy MediaStore thumbs below. Audio has no still frame. */
    private fun thumbnail(resolver: ContentResolver, item: MediaItem): Bitmap? {
        if (!item.isVideo) return null
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.loadThumbnail(item.uri, Size(480, 270), null)
            } else {
                MediaStore.Video.Thumbnails.getThumbnail(
                    resolver, item.id, MediaStore.Video.Thumbnails.MINI_KIND, null
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    private object Diff : DiffUtil.ItemCallback<MediaItem>() {
        override fun areItemsTheSame(oldItem: MediaItem, newItem: MediaItem) = oldItem.uri == newItem.uri
        override fun areContentsTheSame(oldItem: MediaItem, newItem: MediaItem) = oldItem == newItem
    }
}
