package dev.vessel.player.theme

enum class Zone(val key: String) { LEFT("left"), CENTER("center"), RIGHT("right") }

enum class Gesture {
    TAP, DOUBLE_TAP, LONG_PRESS, DRAG_H, DRAG_V, SWIPE_UP, SWIPE_DOWN
}

/** Maps a touch zone + gesture to an action name from theme.json. */
object GestureResolver {

    const val NONE = "none"

    val actions = listOf(
        NONE,
        "seek", "seek_fwd_10", "seek_fwd_30", "seek_back_10", "seek_back_30",
        "play_pause", "volume", "brightness", "speed_1x", "speed_2x",
        "subtitle_track", "audio_track", "aspect", "pip", "fullscreen",
        "lock", "next", "prev",
    )

    fun resolve(map: Map<String, String>, zone: Zone, gesture: Gesture): String {
        val keys = when (gesture) {
            Gesture.TAP -> listOf("tap_${zone.key}", "tap")
            Gesture.DOUBLE_TAP -> listOf("doubletap_${zone.key}", "doubletap")
            Gesture.LONG_PRESS -> listOf("longpress_${zone.key}", "longpress")
            Gesture.DRAG_H -> listOf("drag_horizontal")
            Gesture.DRAG_V -> listOf("${zone.key}.drag_vertical", "drag_vertical")
            Gesture.SWIPE_UP -> listOf("swipe_up")
            Gesture.SWIPE_DOWN -> listOf("swipe_down")
        }
        return keys.firstNotNullOfOrNull { map[it]?.takeIf { a -> a != NONE } } ?: NONE
    }
}
