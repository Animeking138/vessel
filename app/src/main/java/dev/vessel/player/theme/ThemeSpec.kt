package dev.vessel.player.theme

import org.json.JSONArray
import org.json.JSONObject

/** One theme.json. Missing keys fall back to defaults, so old configs never break. */
data class ThemeSpec(
    val name: String = "Midnight Glass",
    val bg: Int = 0xFF000000.toInt(),
    val surface: Int = 0xFF101014.toInt(),
    val primary: Int = 0xFF7C4DFF.toInt(),
    val onPrimary: Int = 0xFFFFFFFF.toInt(),
    val text: Int = 0xFFEDEDED.toInt(),
    val textDim: Int = 0xFF9A9AA5.toInt(),
    val seekbar: Int = 0xFF7C4DFF.toInt(),
    val seekbarBuffer: Int = 0xFF3A3A44.toInt(),
    val scrim: Int = 0xCC000000.toInt(),
    val fontScale: Float = 1f,
    val columns: Int = 3,
    val showTitles: Boolean = true,
    val cornerRadius: Int = 12,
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
        name = "AMOLED Minimal",
        bg = 0xFF000000.toInt(),
        surface = 0xFF000000.toInt(),
        primary = 0xFFFFFFFF.toInt(),
        onPrimary = 0xFF000000.toInt(),
        text = 0xFFFFFFFF.toInt(),
        textDim = 0xFF666666.toInt(),
        seekbar = 0xFFFFFFFF.toInt(),
        seekbarBuffer = 0xFF222222.toInt(),
        scrim = 0xE6000000.toInt(),
        columns = 2,
        cornerRadius = 0,
    )

    val classic = ThemeSpec(
        name = "Classic Dark",
        bg = 0xFF14161A.toInt(),
        surface = 0xFF1E222A.toInt(),
        primary = 0xFF4FC3F7.toInt(),
        onPrimary = 0xFF00131C.toInt(),
        text = 0xFFE6EAF0.toInt(),
        textDim = 0xFF8B95A5.toInt(),
        seekbar = 0xFF4FC3F7.toInt(),
        seekbarBuffer = 0xFF2C333F.toInt(),
        columns = 4,
        cornerRadius = 6,
    )

    val presets = listOf(midnight, amoled, classic)
}
