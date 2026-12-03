package dev.vessel.player.theme

import org.json.JSONArray
import org.json.JSONObject

/** One theme.json. Missing keys fall back to defaults, so old configs never break. */
data class ThemeSpec(
    val name: String = "Midnight Glass",
    val bg: Int = 0xFF0B0B10.toInt(),
    val surface: Int = 0xFF16161D.toInt(),
    val primary: Int = 0xFFC7B0FF.toInt(),
    val onPrimary: Int = 0xFF1D1B20.toInt(),
    val text: Int = 0xFFF3EEF9.toInt(),
    val textDim: Int = 0xFFA8A2B8.toInt(),
    val seekbar: Int = 0xFFC7B0FF.toInt(),
    val seekbarBuffer: Int = 0xFF3A3546.toInt(),
    val scrim: Int = 0xE60B0B10.toInt(),
    val fontScale: Float = 1f,
    val columns: Int = 2,
    val showTitles: Boolean = true,
    val cornerRadius: Int = 16,
    val buttons: List<String> = DEFAULT_BUTTONS,
    val gestures: Map<String, String> = DEFAULT_GESTURES,
) {
    fun toJson(): String {
        val colors = JSONObject()
            .put("bg", hex(bg))
            .put("surface", hex(surface))
            .put("primary", hex(primary))
            .put("onPrimary", hex(onPrimary))
            .put("text", hex(text))
            .put("textDim", hex(textDim))
            .put("seekbar", hex(seekbar))
            .put("seekbarBuffer", hex(seekbarBuffer))
            .put("scrim", hex(scrim))

        val layout = JSONObject()
            .put("columns", columns)
            .put("showTitles", showTitles)
            .put("cornerRadius", cornerRadius)

        val gestureObj = JSONObject()
        gestures.forEach { (k, v) -> gestureObj.put(k, v) }

        return JSONObject()
            .put("meta", JSONObject().put("name", name).put("version", 1))
            .put("colors", colors)
            .put("type", JSONObject().put("scale", fontScale.toDouble()))
            .put("layout", layout)
            .put("buttons", JSONArray(buttons))
            .put("gestures", gestureObj)
            .toString(2)
    }

    companion object {
        val DEFAULT_BUTTONS = listOf("close", "play", "next", "prev", "speed", "audio", "subs", "aspect", "pip", "sleep")
        val DEFAULT_GESTURES = linkedMapOf(
            "drag_horizontal" to "seek",
            "left.drag_vertical" to "brightness",
            "right.drag_vertical" to "volume",
            "doubletap_left" to "seek_back_10",
            "doubletap_right" to "seek_fwd_10",
            "doubletap_center" to "play_pause",
            "longpress" to "speed_2x",
            "swipe_up" to "next",
            "swipe_down" to "prev",
        )

        fun parse(json: String): ThemeSpec {
            val root = JSONObject(json)
            val d = ThemeSpec()
            val meta = root.optJSONObject("meta")
            val colors = root.optJSONObject("colors")
            val type = root.optJSONObject("type")
            val layout = root.optJSONObject("layout")
            val gestures = root.optJSONObject("gestures")

            return ThemeSpec(
                name = meta?.optString("name", d.name) ?: d.name,
                bg = colors?.color("bg", d.bg) ?: d.bg,
                surface = colors?.color("surface", d.surface) ?: d.surface,
                primary = colors?.color("primary", d.primary) ?: d.primary,
                onPrimary = colors?.color("onPrimary", d.onPrimary) ?: d.onPrimary,
                text = colors?.color("text", d.text) ?: d.text,
                textDim = colors?.color("textDim", d.textDim) ?: d.textDim,
                seekbar = colors?.color("seekbar", d.seekbar) ?: d.seekbar,
                seekbarBuffer = colors?.color("seekbarBuffer", d.seekbarBuffer) ?: d.seekbarBuffer,
                scrim = colors?.color("scrim", d.scrim) ?: d.scrim,
                fontScale = type?.optDouble("scale", d.fontScale.toDouble())?.toFloat() ?: d.fontScale,
                columns = layout?.optInt("columns", d.columns)?.coerceIn(2, 6) ?: d.columns,
                showTitles = layout?.optBoolean("showTitles", d.showTitles) ?: d.showTitles,
                cornerRadius = layout?.optInt("cornerRadius", d.cornerRadius) ?: d.cornerRadius,
                buttons = root.optJSONArray("buttons")?.toStringList() ?: d.buttons,
                gestures = gestures?.toStringMap() ?: d.gestures,
            )
        }

        private fun hex(c: Int) = "#%08X".format(c)

        private fun JSONObject.color(key: String, def: Int): Int =
            parseHex(optString(key)) ?: def

        private fun parseHex(s: String): Int? {
            val v = s.trim().removePrefix("#")
            val hex = when (v.length) {
                6 -> "FF$v"
                8 -> v
                else -> return null
            }
            return hex.toLongOrNull(16)?.toInt()
        }

        private fun JSONArray.toStringList(): List<String> =
            (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotEmpty() } }

        private fun JSONObject.toStringMap(): Map<String, String> =
            keys().asSequence().associateWith { optString(it) }.filterValues { it.isNotEmpty() }
    }
}

/** Built-in presets. Picking one is the starting point for a custom skin. */
object Themes {
    val midnight = ThemeSpec()

    val amoled = ThemeSpec(
        name = "AMOLED Pure",
        bg = 0xFF000000.toInt(),
        surface = 0xFF09090B.toInt(),
        primary = 0xFFD0BCFF.toInt(),
        onPrimary = 0xFF1C1B1F.toInt(),
        text = 0xFFF7F7FA.toInt(),
        textDim = 0xFF8E8E96.toInt(),
        seekbar = 0xFFD0BCFF.toInt(),
        seekbarBuffer = 0xFF2A2A30.toInt(),
        scrim = 0xE6000000.toInt(),
        columns = 2,
        cornerRadius = 4,
    )

    val classic = ThemeSpec(
        name = "Classic Dark",
        bg = 0xFF0F1115.toInt(),
        surface = 0xFF191D24.toInt(),
        primary = 0xFF67D4F5.toInt(),
        onPrimary = 0xFF00212B.toInt(),
        text = 0xFFE8EEF5.toInt(),
        textDim = 0xFF93A1B3.toInt(),
        seekbar = 0xFF67D4F5.toInt(),
        seekbarBuffer = 0xFF2C333F.toInt(),
        columns = 3,
        cornerRadius = 12,
    )

    val tokyo = ThemeSpec(
        name = "Tokyo Night",
        bg = 0xFF1A1B26.toInt(),
        surface = 0xFF24283B.toInt(),
        primary = 0xFF7AA2F7.toInt(),
        onPrimary = 0xFF16161E.toInt(),
        text = 0xFFC0CAF5.toInt(),
        textDim = 0xFF7A83A8.toInt(),
        seekbar = 0xFF7AA2F7.toInt(),
        seekbarBuffer = 0xFF3B4261.toInt(),
        scrim = 0xE61A1B26.toInt(),
        columns = 3,
        cornerRadius = 14,
    )

    val nord = ThemeSpec(
        name = "Nord",
        bg = 0xFF2E3440.toInt(),
        surface = 0xFF3B4252.toInt(),
        primary = 0xFF88C0D0.toInt(),
        onPrimary = 0xFF2E3440.toInt(),
        text = 0xFFECEFF4.toInt(),
        textDim = 0xFFA3ABB8.toInt(),
        seekbar = 0xFF88C0D0.toInt(),
        seekbarBuffer = 0xFF4C566A.toInt(),
        scrim = 0xE62E3440.toInt(),
        columns = 3,
        cornerRadius = 10,
    )

    val rosePine = ThemeSpec(
        name = "Rosé Pine",
        bg = 0xFF191724.toInt(),
        surface = 0xFF1F1D2E.toInt(),
        primary = 0xFFEBBCBA.toInt(),
        onPrimary = 0xFF191724.toInt(),
        text = 0xFFE0DEF4.toInt(),
        textDim = 0xFF908CAA.toInt(),
        seekbar = 0xFFEBBCBA.toInt(),
        seekbarBuffer = 0xFF403D52.toInt(),
        scrim = 0xE6191724.toInt(),
        columns = 2,
        cornerRadius = 18,
    )

    val gruvbox = ThemeSpec(
        name = "Gruvbox",
        bg = 0xFF1D2021.toInt(),
        surface = 0xFF282828.toInt(),
        primary = 0xFFFABD2F.toInt(),
        onPrimary = 0xFF1D2021.toInt(),
        text = 0xFFEBDBB2.toInt(),
        textDim = 0xFFA89984.toInt(),
        seekbar = 0xFFFABD2F.toInt(),
        seekbarBuffer = 0xFF3C3836.toInt(),
        scrim = 0xE61D2021.toInt(),
        columns = 3,
        cornerRadius = 8,
    )

    val presets = listOf(midnight, amoled, classic, tokyo, nord, rosePine, gruvbox)
}
