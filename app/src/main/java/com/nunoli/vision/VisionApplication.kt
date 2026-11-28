package com.nunoli.vision

import android.app.Application
import com.meta.wearable.dat.core.Wearables

class VisionApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Initialize Meta Wearables Device Access Toolkit safely
        runCatching { Wearables.initialize(this) }
    }
}
