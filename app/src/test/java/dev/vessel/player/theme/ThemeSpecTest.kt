package dev.vessel.player.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSpecTest {

    @Test
    fun emptyJsonKeepsDefaults() {
        val spec = ThemeSpec.parse("{}")
        assertEquals(ThemeSpec().name, spec.name)
        assertEquals(ThemeSpec().columns, spec.columns)
        assertEquals(ThemeSpec.DEFAULT_GESTURES, spec.gestures)
    }

    @Test
    fun overridesColorsAndLayout() {
        val spec = ThemeSpec.parse(
            """{"colors":{"bg":"#FF112233","primary":"#00FF00"},
                "layout":{"columns":9,"showTitles":false},
                "type":{"scale":1.5}}"""
        )
        assertEquals(0xFF112233.toInt(), spec.bg)
        assertEquals(0xFF00FF00.toInt(), spec.primary)
        assertEquals(6, spec.columns) // clamped
        assertEquals(false, spec.showTitles)
        assertEquals(1.5f, spec.fontScale)
    }

    @Test
    fun brokenColorFallsBack() {
        val spec = ThemeSpec.parse("""{"colors":{"bg":"not-a-color"}}""")
        assertEquals(ThemeSpec().bg, spec.bg)
    }

    @Test
    fun jsonRoundTrip() {
        val original = Themes.classic
        val parsed = ThemeSpec.parse(original.toJson())
        assertEquals(original.name, parsed.name)
        assertEquals(original.bg, parsed.bg)
        assertEquals(original.seekbar, parsed.seekbar)
        assertEquals(original.columns, parsed.columns)
        assertEquals(original.buttons, parsed.buttons)
        assertEquals(original.gestures, parsed.gestures)
    }

    @Test
    fun partialButtonsListIsKept() {
        val spec = ThemeSpec.parse("""{"buttons":["play","subs"]}""")
        assertEquals(listOf("play", "subs"), spec.buttons)
    }
}

class GestureResolverTest {

    @Test
    fun defaultsResolve() {
        val map = ThemeSpec.DEFAULT_GESTURES
        assertEquals("volume", GestureResolver.resolve(map, Zone.RIGHT, Gesture.DRAG_V))
        assertEquals("brightness", GestureResolver.resolve(map, Zone.LEFT, Gesture.DRAG_V))
        assertEquals("seek", GestureResolver.resolve(map, Zone.CENTER, Gesture.DRAG_H))
        assertEquals("seek_fwd_10", GestureResolver.resolve(map, Zone.RIGHT, Gesture.DOUBLE_TAP))
        assertEquals("play_pause", GestureResolver.resolve(map, Zone.CENTER, Gesture.DOUBLE_TAP))
        assertEquals("seek_back_10", GestureResolver.resolve(map, Zone.LEFT, Gesture.DOUBLE_TAP))
    }

    @Test
    fun customMapWins() {
        val map = mapOf("doubletap_left" to "speed_2x", "tap" to "play_pause")
        assertEquals("speed_2x", GestureResolver.resolve(map, Zone.LEFT, Gesture.DOUBLE_TAP))
        assertEquals("play_pause", GestureResolver.resolve(map, Zone.RIGHT, Gesture.TAP))
    }

    @Test
    fun noneIsIgnored() {
        val map = mapOf("swipe_up" to "none")
        assertEquals("none", GestureResolver.resolve(map, Zone.CENTER, Gesture.SWIPE_UP))
    }

    @Test
    fun unknownActionIsReturnedVerbatim() {
        val map = mapOf("longpress" to "explode")
        assertEquals("explode", GestureResolver.resolve(map, Zone.CENTER, Gesture.LONG_PRESS))
        assertTrue(GestureResolver.actions.isNotEmpty())
    }
}
