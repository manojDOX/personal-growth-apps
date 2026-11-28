package com.selfapps.guardlock.lock

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import com.selfapps.guardlock.service.GuardDeviceAdmin
import com.selfapps.guardlock.service.Hardening
import com.selfapps.guardlock.service.LockAccessibilityService
import com.selfapps.guardlock.usage.UsageCollector

/** Health checks for everything the lock depends on. */
object Perms {
    data class Snapshot(
        val accessibility: Boolean,
        val batteryExempt: Boolean,
        val deviceAdmin: Boolean,
        val usageAccess: Boolean,
        /** WRITE_SECURE_SETTINGS granted over USB: needed for grayscale and the user-switcher block. */
        val secureSettings: Boolean,
        /** Device-owner mode: Android itself blocks new users, profiles, safe mode and uninstall. */
        val hardened: Boolean,
    ) {
        val allGood get() = accessibility && batteryExempt && deviceAdmin && usageAccess && secureSettings
    }

    fun snapshot(ctx: Context) = Snapshot(
        accessibility = accessibilityOn(ctx),
        batteryExempt = batteryExempt(ctx),
        deviceAdmin = deviceAdmin(ctx),
        usageAccess = UsageCollector.hasAccess(ctx),
        secureSettings = SystemGuard.canWrite(ctx),
        hardened = Hardening.isDeviceOwner(ctx),
    )

    fun accessibilityOn(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(
            ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val me = ComponentName(ctx, LockAccessibilityService::class.java)
        return enabled.split(':').mapNotNull { ComponentName.unflattenFromString(it) }.any { it == me }
    }

    fun batteryExempt(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(ctx.packageName) == true

    fun deviceAdmin(ctx: Context): Boolean =
        ctx.getSystemService(DevicePolicyManager::class.java)
            ?.isAdminActive(ComponentName(ctx, GuardDeviceAdmin::class.java)) == true
}
