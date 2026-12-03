package dev.vessel.player

import android.app.Application
import dev.vessel.player.player.VlcEngine

class VesselApp : Application() {

    private val initLock = Any()

    @Volatile
    private var engineRef: VlcEngine? = null

    /**
     * libVLC loads ~30 MB of native code, so it is built on a background thread at startup
     * instead of blocking the first frame of the library. The first caller waits if needed.
     */
    val engine: VlcEngine
        get() {
            engineRef?.let { return it }
            synchronized(initLock) {
                return engineRef ?: VlcEngine(this).also { engineRef = it }
            }
        }

    override fun onCreate() {
        super.onCreate()
        // Swallow a failed background init; the first caller then builds it on its own thread.
        Thread({ runCatching { engine } }, "vessel-engine-init").start()
    }
}
