package com.selfapps.guardlock.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.selfapps.guardlock.data.Prefs
import com.selfapps.guardlock.lock.LockEngine
import com.selfapps.guardlock.lock.Perms
import com.selfapps.guardlock.lock.SystemGuard
import com.selfapps.guardlock.ui.LockActivity

/**
 * The one always-on part of GuardLock. Android keeps it alive and restarts it after a reboot,
 * so no foreground service, no notification and no polling are needed.
 *
 * It does four jobs:
 *  1. Cover a locked app: hide it first (Home), then show [LockActivity].
 *  2. Keep grayscale on and the user switcher off ([SystemGuard]). A settings observer reverts
 *     any change within milliseconds.
 *  3. Close the Settings screens that add users/guests/profiles.
 *  4. Close GuardLock's own Force stop / Uninstall / Accessibility-off pages in Settings.
 *     (Unless a "Settings" unlock was earned. See [com.selfapps.guardlock.lock.Unlock].)
 *
 * About the race: a lock that is drawn after the app opens leaves a tiny gap to tap a button.
 * So (a) the app is sent Home before the lock screen is drawn, (b) while Settings/System UI is on
 * screen we also listen to content changes and scan at once (no delay), and (c) the settings
 * that matter are also guarded by the observer, which does not depend on what is on screen.
 * Only device-owner mode ([Hardening]) removes the gap completely.
 *
 * Battery: window events only. Content-change events are switched on only while Settings or
 * System UI is in front, and off again when anything else is.
 */
class LockAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var currentPkg: String? = null
    private var lastLaunch = 0L
    private var lastScan = 0L
    private var lastToast = 0L
    private var contentEvents = false

    private val refresh = Runnable { refresh() }
    private val rescan = Runnable { scanNow() }
    private val onChanged: () -> Unit = { handler.post(refresh) }

    private val settingsObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            SystemGuard.enforce(this@LockAccessibilityService)
        }
    }

    override fun onServiceConnected() {
        instance = this
        Prefs.keepAccessibility = true
        LockEngine.addListener(onChanged)
        SystemGuard.watchedUris().forEach {
            contentResolver.registerContentObserver(it, false, settingsObserver)
        }
        refresh()
        // If we were just switched back on, the screen in front may already be a Settings page.
        // Right after connecting the window is often not readable yet, so look a few times.
        handler.removeCallbacks(rescan)
        longArrayOf(250, 600, 1200, 2500).forEach { handler.postDelayed(rescan, it) }
    }

    /** Re-apply everything that depends on rules or time. Runs on change, and once per expiry. */
    private fun refresh() {
        SystemGuard.enforce(this)
        currentPkg?.let { check(it) }
        handler.removeCallbacks(refresh)
        // An "open for 5 min" window ends: look again exactly then.
        LockEngine.nextExpiryMs()?.let { handler.postDelayed(refresh, it + 50) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        // Some brands put the device admin page outside the Settings package.
        val watched = pkg == SETTINGS || pkg == SYSTEM_UI ||
            event.className?.contains("DeviceAdmin") == true

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (watched) scanNow()
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        setContentEvents(watched)
        if (watched) {
            scanNow()
            // The page is often still empty when the window opens. Look again once it has drawn.
            handler.removeCallbacks(rescan)
            handler.postDelayed(rescan, 150)
            handler.postDelayed(rescan, 500)
        }

        // Notification shade / keyboard windows appear over the real app; don't treat them as
        // "the app the user is in", or we'd stop watching the app underneath.
        if (isTransient(pkg)) return
        currentPkg = pkg
        if (pkg != packageName) check(pkg)
    }

    private fun setContentEvents(on: Boolean) {
        if (on == contentEvents) return
        val info = serviceInfo ?: return
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            (if (on) AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED else 0)
        serviceInfo = info
        contentEvents = on
    }

    // ---------- 1. locked apps ----------

    private fun check(pkg: String) {
        if (pkg == packageName || !LockEngine.isBlocked(pkg)) return
        // Hide the app first. HOME takes effect before our own screen is drawn.
        performGlobalAction(GLOBAL_ACTION_HOME)
        val now = SystemClock.elapsedRealtime()
        if (now - lastLaunch < 600) return // debounce bursts of window events
        lastLaunch = now
        startActivity(
            Intent(this, LockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(LockActivity.EXTRA_PKG, pkg)
        )
    }

    // ---------- 3 + 4. Settings screens ----------

    private fun scanNow() {
        if (!Prefs.protectUsers && !Prefs.protectSettings) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastScan < 80) {
            // Don't drop it: a screen that finished loading in this gap would never be checked.
            handler.postDelayed(rescan, 100)
            return
        }
        lastScan = now

        val root = rootInActiveWindow ?: return
        val texts = HashSet<String>()
        try {
            collect(root, texts, 0)
        } finally {
            @Suppress("DEPRECATION") root.recycle()
        }

        val addUser = Prefs.protectUsers && texts.any { it in USER_CREATION_TEXTS }
        // The "turn off device admin?" dialog carries our own warning text. This catches it if
        // it is reopened from Recents.
        val warning = GuardDeviceAdmin.DISABLE_WARNING.lowercase()
        // Once GuardLock is a device admin, the whole "Device admin apps" area is off limits:
        // that list, the page for one admin, and Settings search results that show them.
        // (Before that, setup must still be able to open the activation page.)
        val adminArea = texts.any { it.contains("device admin") } && Perms.deviceAdmin(this)
        val tamper = settingsGuarded() && (
            adminArea ||
                texts.any { it.contains(warning) } ||
                texts.any { it.contains("guardlock") } &&
                texts.any { it in DANGER_TEXTS || it.startsWith("deactivate") }
            )
        if (!addUser && !tamper) return

        leave(if (tamper) SETTINGS_LOCKED else "Adding users or profiles is blocked by GuardLock")
    }

    private fun settingsGuarded() = Prefs.protectSettings && !LockEngine.isOpen(LockEngine.SETTINGS)

    private fun leave(msg: String) {
        performGlobalAction(GLOBAL_ACTION_HOME)
        val now = SystemClock.elapsedRealtime()
        if (now - lastToast > 3000) {
            lastToast = now
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
    }

    /** All visible texts and descriptions on screen, lower case. */
    private fun collect(node: AccessibilityNodeInfo, out: MutableSet<String>, depth: Int) {
        if (depth > 30 || out.size > 600) return
        node.text?.toString()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        node.contentDescription?.toString()?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, out, depth + 1)
            @Suppress("DEPRECATION") child.recycle()
        }
    }

    private fun isTransient(pkg: String): Boolean {
        if (pkg == SYSTEM_UI) return true
        val imm = getSystemService(InputMethodManager::class.java) ?: return false
        return imm.enabledInputMethodList.any { it.packageName == pkg }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        LockEngine.removeListener(onChanged)
        contentResolver.unregisterContentObserver(settingsObserver)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        /** The running service, or null. Lets [GuardDeviceAdmin] ask it to leave a screen. */
        @Volatile
        private var instance: LockAccessibilityService? = null

        fun adminDisableRequested() {
            instance?.run { if (settingsGuarded()) leave(SETTINGS_LOCKED) }
        }

        private const val SETTINGS = "com.android.settings"
        private const val SYSTEM_UI = "com.android.systemui"
        private const val SETTINGS_LOCKED = "GuardLock settings are locked. Request access in the app."

        // Exact on-screen texts that only appear on the "add a user / guest / profile" screens.
        // ("Multiple users" is left out on purpose: it is also a normal row on the System page.)
        private val USER_CREATION_TEXTS = setOf(
            "allow multiple users",
            "add user",
            "add guest",
            "add new user",
            "add user or profile",
            "add profile",
            "add a user",
            "new user",
            "create new user",
        )

        // Buttons/switches that appear on the page of ONE app only when you can stop or remove it.
        // Combined with the text "guardlock" on the same screen. Any "deactivate..." counts too.
        private val DANGER_TEXTS = setOf(
            "force stop",
            "uninstall",
            "disable",
            "use guardlock",
            "use service",
        )
    }
}
