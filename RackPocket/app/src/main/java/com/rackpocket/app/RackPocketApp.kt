package com.rackpocket.app

import android.app.Application
import com.rackpocket.app.core.store.Prefs
import com.rackpocket.app.core.store.ProfileStore

class RackPocketApp : Application() {
    lateinit var profiles: ProfileStore
        private set
    lateinit var prefs: Prefs
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        profiles = ProfileStore(this)
        prefs = Prefs(this)
    }

    companion object {
        lateinit var instance: RackPocketApp
            private set
    }
}

/** App-wide singletons, reachable from connectors and screens alike. */
object Rack {
    val profiles: ProfileStore get() = RackPocketApp.instance.profiles
    val prefs: Prefs get() = RackPocketApp.instance.prefs
}

/** External links shown in Settings. */
object Links {
    const val SOURCE = "https://github.com/ResolutaOpenSource/homelab-project"

    /** Support page. While blank, the support entry stays hidden. */
    const val SUPPORT = ""
}
