package dev.vessel.player.theme

import android.content.Context
import java.io.File

/** Persists the active theme.json in the app's private files dir. */
class ThemeStore(private val context: Context) {

    private val file get() = File(context.filesDir, "theme.json")

    fun load(): ThemeSpec =
        if (file.exists()) {
            runCatching { ThemeSpec.parse(file.readText()) }.getOrDefault(ThemeSpec())
        } else {
            ThemeSpec()
        }

    fun save(spec: ThemeSpec) {
        runCatching { file.writeText(spec.toJson()) }
    }

    fun saveFromJson(json: String): ThemeSpec {
        val spec = ThemeSpec.parse(json) // throws on bad JSON; caller reports it
        file.writeText(spec.toJson())
        return spec
    }

    fun exportJson(spec: ThemeSpec): String = spec.toJson()
}
