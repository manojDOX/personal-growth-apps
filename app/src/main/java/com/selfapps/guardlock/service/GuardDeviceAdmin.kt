package com.selfapps.guardlock.service

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * Active device admins can't be uninstalled until the admin is deactivated first - a speed bump
 * against casual removal. As device owner this also switches on [Hardening].
 */
class GuardDeviceAdmin : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        Hardening.apply(context)
    }

    /**
     * Android calls this when "Deactivate" is tapped, whatever the phone brand calls that button,
     * and before the admin is actually turned off. We leave the screen so it cannot be confirmed.
     */
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        LockAccessibilityService.adminDisableRequested()
        return DISABLE_WARNING
    }

    companion object {
        /** Shown in the confirm dialog. The accessibility service also looks for it on screen. */
        const val DISABLE_WARNING = "Turning this off weakens the lock your friend set up."
    }
}
