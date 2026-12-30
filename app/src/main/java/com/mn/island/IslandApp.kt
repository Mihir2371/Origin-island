package com.mn.island

import android.app.Application

class IslandApp : Application() {
    override fun onCreate() {
        super.onCreate()
        IslandPrefs.init(this)
        IslandPrefs.addListener { snapshot ->
            IslandStateBus.onPrefsChanged(snapshot)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            IconCache.clear()
            GlassDrawableFactory.clearCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        IconCache.clear()
        GlassDrawableFactory.clearCache()
    }
}
