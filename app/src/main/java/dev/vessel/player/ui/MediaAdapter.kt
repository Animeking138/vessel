package dev.vessel.player.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import dev.vessel.player.data.MediaItem
import dev.vessel.player.databinding.ItemMediaBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MediaAdapter(
    private val scope: CoroutineScope,
    private val onClick: (MediaItem) -> Unit,
) : RecyclerView.Adapter<MediaAdapter.Holder>() {

    private val items = ArrayList<MediaItem>()
    private val thumbs = LruCache<Long, Bitmap>(80)

    fun submit(list: List<MediaItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemMediaBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.binding.title.text = item.title
        holder.binding.thumb.tag = item.id
        holder.binding.thumb.setImageDrawable(null)
        holder.binding.thumb.setBackgroundColor(0xFF1C1C22.toInt())
        holder.binding.root.setOnClickListener { onClick(item) }

        val cached = thumbs.get(item.id)
        if (cached != null) {
            holder.binding.thumb.setImageBitmap(cached)
            return
        }
        val resolver = holder.binding.root.context.contentResolver
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { thumbnail(resolver, item) }
            if (bitmap != null) {
                thumbs.put(item.id, bitmap)
                if (holder.binding.thumb.tag == item.id) holder.binding.thumb.setImageBitmap(bitmap)
            }
        }
    }

    /** Platform thumbnail API on 29+, legacy MediaStore thumbs below. Audio has no still frame. */
    private fun thumbnail(resolver: ContentResolver, item: MediaItem): Bitmap? {
        if (!item.isVideo) return null
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.loadThumbnail(item.uri, Size(360, 202), null)
            } else {
                MediaStore.Video.Thumbnails.getThumbnail(
                    resolver, item.id, MediaStore.Video.Thumbnails.MINI_KIND, null
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    class Holder(val binding: ItemMediaBinding) : RecyclerView.ViewHolder(binding.root)
}
