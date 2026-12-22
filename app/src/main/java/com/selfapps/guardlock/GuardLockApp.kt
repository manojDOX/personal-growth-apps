package com.selfapps.guardlock

import android.app.Application
import com.selfapps.guardlock.data.Prefs
import com.selfapps.guardlock.lock.LockEngine
import com.selfapps.guardlock.service.AccessibilityKeeper
import com.selfapps.guardlock.service.Hardening

class GuardLockApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        if (Prefs.schema < SCHEMA) {
            Prefs.clear()
            Prefs.schema = SCHEMA
        }
        LockEngine.load()
        Hardening.apply(this)
        AccessibilityKeeper.start(this)
    }

    companion object {
        const val SCHEMA = 3
    }
}
