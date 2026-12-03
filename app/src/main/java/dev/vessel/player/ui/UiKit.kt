package dev.vessel.player.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.Window
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import dev.vessel.player.databinding.ItemSheetOptionBinding
import dev.vessel.player.databinding.SheetOptionsBinding
import dev.vessel.player.theme.ThemeSpec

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

    sheet.setContentView(binding.root)
    sheet.show()
}
