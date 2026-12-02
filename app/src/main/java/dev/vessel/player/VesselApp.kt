package dev.vessel.player

import android.app.Application
import dev.vessel.player.player.VlcEngine

class VesselApp : Application() {
    lateinit var engine: VlcEngine
        private set

    override fun onCreate() {
        super.onCreate()
        engine = VlcEngine(this)
    }
}
