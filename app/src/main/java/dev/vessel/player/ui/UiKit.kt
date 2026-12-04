package dev.vessel.player.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import dev.vessel.player.databinding.ItemActionTileBinding
import dev.vessel.player.databinding.ItemSheetOptionBinding
import dev.vessel.player.databinding.SheetActionsBinding
import dev.vessel.player.databinding.SheetInfoBinding
import dev.vessel.player.databinding.SheetOptionsBinding
import dev.vessel.player.theme.ThemeSpec

/** One tile in the player's "more tools" sheet. */
data class ActionTile(
    val label: String,
    val iconRes: Int,
    val onClick: () -> Unit,
)

fun Context.dp(value: Float): Float = value * resources.displayMetrics.density

fun Context.dpInt(value: Float): Int = dp(value).toInt()

/** Small drawing helpers shared by the three screens. */
object UiKit {

    fun rounded(color: Int, radiusPx: Float, strokeColor: Int? = null, strokeWidthPx: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(color)
            if (strokeColor != null && strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
        }

    fun roundedTop(color: Int, radiusPx: Float, strokeColor: Int? = null, strokeWidthPx: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f)
            setColor(color)
            if (strokeColor != null && strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
        }

    fun circle(color: Int, strokeColor: Int? = null, strokeWidthPx: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            if (strokeColor != null && strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
        }

    /** A slightly lighter surface, derived from the active theme. */
    fun elevated(theme: ThemeSpec, amount: Float = 0.07f): Int =
        ColorUtils.blendARGB(theme.surface, theme.text, amount)

    fun outline(theme: ThemeSpec): Int = ColorUtils.setAlphaComponent(theme.text, 0x26)

    fun muted(theme: ThemeSpec, alpha: Int = 0x33): Int =
        ColorUtils.setAlphaComponent(theme.text, alpha)

    fun primaryMuted(theme: ThemeSpec, alpha: Int = 0x33): Int =
        ColorUtils.setAlphaComponent(theme.primary, alpha)

    fun paintBar(window: Window) {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    fun tint(view: android.widget.ImageView, color: Int) {
        view.imageTintList = ColorStateList.valueOf(color)
    }

    fun mutedBackground(theme: ThemeSpec, alpha: Int = 0x1A): Int =
        ColorUtils.setAlphaComponent(theme.text, alpha)
}

/** Edge-to-edge with transparent system bars. */
fun AppCompatActivity.enableEdgeToEdge() {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    UiKit.paintBar(window)
}

/** Bottom sheet with a title and a list of selectable rows, styled from the active theme. */
fun AppCompatActivity.showOptionSheet(
    theme: ThemeSpec,
    title: String,
    options: List<String>,
    selectedIndex: Int = -1,
    onPick: (Int) -> Unit,
) {
    val sheet = BottomSheetDialog(this)
    val binding = SheetOptionsBinding.inflate(layoutInflater)
    binding.sheetRoot.background = UiKit.roundedTop(
        UiKit.elevated(theme, 0.10f),
        dp(28f),
    )
    binding.sheetTitle.text = title
    binding.sheetTitle.setTextColor(theme.text)
    binding.sheetTitle.textSize = 19f * theme.fontScale
    binding.sheetList.removeAllViews()

    options.forEachIndexed { index, label ->
        val row = ItemSheetOptionBinding.inflate(layoutInflater, binding.sheetList, false)
        val selected = index == selectedIndex
        row.optionText.text = label
        row.optionText.setTextColor(theme.text)
        row.optionText.textSize = 15f * theme.fontScale
        row.optionCheck.visibility = if (selected) View.VISIBLE else View.INVISIBLE
        row.optionCheck.imageTintList = ColorStateList.valueOf(theme.primary)
        row.root.background = if (selected) {
            UiKit.rounded(UiKit.primaryMuted(theme, 0x2E), dp(14f))
        } else {
            null
        }
        row.root.setOnClickListener {
            sheet.dismiss()
            onPick(index)
        }
        binding.sheetList.addView(row.root)
    }

    val desired = options.size * dpInt(52f) + dpInt(8f)
    val maxHeight = (resources.displayMetrics.heightPixels - dpInt(220f))
        .coerceAtLeast(dpInt(120f))
    binding.sheetScroll.layoutParams = binding.sheetScroll.layoutParams.apply {
        height = minOf(desired, maxHeight)
    }

    sheet.behavior.skipCollapsed = true
    sheet.setContentView(binding.root)
    sheet.show()
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
}

/** A grid of icon tiles, modelled on mpvRx's player tools sheet. */
fun AppCompatActivity.showActionSheet(
    theme: ThemeSpec,
    title: String,
    actions: List<ActionTile>,
) {
    val sheet = BottomSheetDialog(this)
    val binding = SheetActionsBinding.inflate(layoutInflater)
    binding.sheetRoot.background = UiKit.roundedTop(UiKit.elevated(theme, 0.10f), dp(28f))
    binding.sheetTitle.text = title
    binding.sheetTitle.setTextColor(theme.text)
    binding.sheetTitle.textSize = 19f * theme.fontScale
    binding.actionGrid.removeAllViews()
    sheet.behavior.skipCollapsed = true

    actions.chunked(4).forEach { chunk ->
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dpInt(6f) }
        }
        chunk.forEach { action ->
            val tile = ItemActionTileBinding.inflate(layoutInflater, row, false)
            tile.icon.setImageResource(action.iconRes)
            tile.icon.imageTintList = ColorStateList.valueOf(theme.text)
            tile.label.text = action.label
            tile.label.setTextColor(theme.textDim)
            tile.label.textSize = 11f * theme.fontScale
            tile.root.background = UiKit.rounded(
                ColorUtils.setAlphaComponent(theme.surface, 0xCC),
                dp(16f),
                UiKit.outline(theme),
                dpInt(1f),
            )
            tile.root.setOnClickListener {
                sheet.dismiss()
                action.onClick()
            }
            row.addView(
                tile.root,
                LinearLayout.LayoutParams(0, dpInt(86f), 1f).apply {
                    marginStart = dpInt(3f)
                    marginEnd = dpInt(3f)
                },
            )
        }
        repeat(4 - chunk.size) {
            row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        }
        binding.actionGrid.addView(row)
    }

    val rows = (actions.size + 3) / 4
    val desired = rows * dpInt(92f) + dpInt(8f)
    val maxHeight = (resources.displayMetrics.heightPixels - dpInt(180f))
        .coerceAtLeast(dpInt(160f))
    binding.actionScroll.layoutParams = binding.actionScroll.layoutParams.apply {
        height = minOf(desired, maxHeight)
    }

    sheet.behavior.skipCollapsed = true
    sheet.setContentView(binding.root)
    sheet.show()
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
}

/** Read-only text sheet used by media info and other diagnostics. */
fun AppCompatActivity.showTextSheet(theme: ThemeSpec, title: String, text: String) {
    val sheet = BottomSheetDialog(this)
    val binding = SheetInfoBinding.inflate(layoutInflater)
    binding.sheetRoot.background = UiKit.roundedTop(UiKit.elevated(theme, 0.10f), dp(28f))
    binding.infoTitle.text = title
    binding.infoTitle.setTextColor(theme.text)
    binding.infoTitle.textSize = 19f * theme.fontScale
    binding.infoText.text = text
    binding.infoText.setTextColor(theme.text)
    binding.infoText.textSize = 13f * theme.fontScale
    sheet.behavior.skipCollapsed = true
    sheet.setContentView(binding.root)
    sheet.show()
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
}
