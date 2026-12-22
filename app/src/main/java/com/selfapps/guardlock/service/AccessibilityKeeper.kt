package com.selfapps.guardlock.service

import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.selfapps.guardlock.data.Prefs
import com.selfapps.guardlock.lock.LockEngine
import com.selfapps.guardlock.lock.Perms
import com.selfapps.guardlock.lock.SystemGuard

/**
 * Puts GuardLock's Accessibility switch back if it is cleared behind our back.
 *
 * Seen on an iQOO phone: the system sometimes empties the list of enabled accessibility services
 * when Settings opens. With the switch gone the lock service stops, nothing watches the Settings
 * screens, and the device admin can be turned off. This watches that one setting and restores it
 * at once, so the service is back before the page can be used.
 *
 * Rules:
 *  - Only after the service has run once ([Prefs.keepAccessibility]). Before that, setup is the user's.
 *  - Needs WRITE_SECURE_SETTINGS (the USB command in the README).
 *  - Not while a Settings unlock is open. Turning the service off then is the intended way out.
 *  - At most 5 fixes a minute, so it can never fight the phone in a loop.
 */
object AccessibilityKeeper {
    private var observer: ContentObserver? = null
    private val recent = mutableListOf<Long>()

    fun start(ctx: Context) {
        if (observer != null) return
        val app = ctx.applicationContext
        val o = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = restoreIfCleared(app)
        }
        observer = o
        app.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, o
        )
    }

    private fun restoreIfCleared(ctx: Context) {
        if (!Prefs.keepAccessibility || !Prefs.protectSettings) return
        if (Perms.accessibilityOn(ctx)) return
        if (LockEngine.isOpen(LockEngine.SETTINGS)) {
            Prefs.keepAccessibility = false // switched off on purpose, during an unlocked window
            return
        }
        if (!SystemGuard.canWrite(ctx)) return

        val now = SystemClock.elapsedRealtime()
        recent.removeAll { now - it > 60_000 }
        if (recent.size >= 5) return
        recent.add(now)

        val cr = ctx.contentResolver
        val key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val me = ComponentName(ctx, LockAccessibilityService::class.java).flattenToString()
        runCatching {
            val others = Settings.Secure.getString(cr, key).orEmpty().split(':').filter { it.isNotBlank() }
            if (me !in others) Settings.Secure.putString(cr, key, (others + me).joinToString(":"))
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }
    }
}
