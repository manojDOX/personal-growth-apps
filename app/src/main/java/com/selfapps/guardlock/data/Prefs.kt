package com.selfapps.guardlock.data

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings

/** Tiny synchronous store, readable from the accessibility service without any async hop. */
object Prefs {
    private lateinit var sp: SharedPreferences
    private lateinit var appCtx: Context

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        sp = appCtx.getSharedPreferences("guardlock", Context.MODE_PRIVATE)
    }

    /** Data layout version. Older layouts (guardian / Firebase) are wiped on upgrade. */
    var schema: Int
        get() = sp.getInt("schema", 0)
        set(value) {
            sp.edit().putInt("schema", value).apply()
        }

    /** Locked apps, as JSON. Survives reboot, so every lock is back before the user can act. */
    var lockedJson: String
        get() = sp.getString("locked", "[]") ?: "[]"
        set(value) {
            sp.edit().putString("locked", value).apply()
        }

    /** Pending unlock requests, as JSON. See [com.selfapps.guardlock.lock.Unlock]. */
    var pendingJson: String
        get() = sp.getString("pending", "{}") ?: "{}"
        set(value) {
            sp.edit().putString("pending", value).apply()
        }

    /** Keep the screen in grayscale. Turning this off for good needs an unlock request. */
    var grayscale: Boolean
        get() = sp.getBoolean("grayscale", true)
        set(value) {
            sp.edit().putBoolean("grayscale", value).apply()
        }

    /** Keep the multi-user switcher off and block the "add user" screens. */
    var protectUsers: Boolean
        get() = sp.getBoolean("protectUsers", true)
        set(value) {
            sp.edit().putBoolean("protectUsers", value).apply()
        }

    /** Block GuardLock's own Force stop / Uninstall / Accessibility-off pages in Settings. */
    var protectSettings: Boolean
        get() = sp.getBoolean("protectSettings", true)
        set(value) {
            sp.edit().putBoolean("protectSettings", value).apply()
        }

    /**
     * True once the lock service has run. From then on [com.selfapps.guardlock.service.AccessibilityKeeper]
     * puts the Accessibility switch back if the phone clears it. Cleared when it is turned off
     * during an unlocked Settings window.
     */
    var keepAccessibility: Boolean
        get() = sp.getBoolean("keepAccessibility", false)
        set(value) {
            sp.edit().putBoolean("keepAccessibility", value).apply()
        }

    /**
     * Counts phone restarts. A pending unlock request is cancelled by a restart, because after a
     * restart the monotonic clock starts again and we would have to trust the (changeable) wall clock.
     */
    val bootCount: Int
        get() = Settings.Global.getInt(appCtx.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun clear() {
        sp.edit().clear().apply()
    }
}
