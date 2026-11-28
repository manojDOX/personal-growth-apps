package com.selfapps.guardlock.lock

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import com.selfapps.guardlock.data.Prefs

/**
 * Two system settings GuardLock keeps in a fixed state:
 *  - grayscale (Android's colour correction set to monochrome)
 *  - the multi-user switcher (kept OFF, so there is no quick way to hop into another user)
 *
 * Both need the special permission WRITE_SECURE_SETTINGS. A normal app cannot get it from a
 * dialog. You grant it once over USB (see README):
 *   adb shell pm grant com.selfapps.guardlock android.permission.WRITE_SECURE_SETTINGS
 * The grant survives app updates.
 *
 * The accessibility service watches these settings. If someone changes them, [enforce] puts
 * them back within milliseconds. That removes the "tiny gap" a lock screen alone leaves.
 */
object SystemGuard {
    private const val DALTONIZER_ENABLED = "accessibility_display_daltonizer_enabled"
    private const val DALTONIZER_MODE = "accessibility_display_daltonizer"
    private const val USER_SWITCHER = "user_switcher_enabled"

    fun canWrite(ctx: Context): Boolean =
        ctx.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    /** Settings to watch for changes. */
    fun watchedUris(): List<Uri> = listOf(
        Settings.Secure.getUriFor(DALTONIZER_ENABLED),
        Settings.Secure.getUriFor(DALTONIZER_MODE),
        Settings.Global.getUriFor(USER_SWITCHER),
    )

    fun grayscaleWanted(): Boolean = Prefs.grayscale && !LockEngine.isOpen(LockEngine.COLOR)

    /** Put every guarded setting into its wanted state. Safe to call often: writes only on change. */
    fun enforce(ctx: Context) {
        if (!canWrite(ctx)) return
        val cr = ctx.contentResolver
        runCatching {
            val wantGray = if (grayscaleWanted()) 1 else 0
            if (Settings.Secure.getInt(cr, DALTONIZER_MODE, -1) != 0 && wantGray == 1) {
                Settings.Secure.putInt(cr, DALTONIZER_MODE, 0) // 0 = monochromacy
            }
            if (Settings.Secure.getInt(cr, DALTONIZER_ENABLED, 0) != wantGray) {
                Settings.Secure.putInt(cr, DALTONIZER_ENABLED, wantGray)
            }
        }
        if (Prefs.protectUsers) {
            runCatching {
                if (Settings.Global.getInt(cr, USER_SWITCHER, 1) != 0) {
                    Settings.Global.putInt(cr, USER_SWITCHER, 0)
                }
            }
        }
    }
}
