package com.selfapps.guardlock.lock

import android.os.SystemClock
import com.selfapps.guardlock.data.LockedApp
import com.selfapps.guardlock.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The single place that answers "is this blocked right now?".
 *
 * - The lock list is saved on the phone and loaded at start, so locks are back after a restart.
 * - Open windows ("open for 5 min") live in memory only and use the monotonic clock. A restart
 *   or a clock change cannot extend them, and a restart ends them (fail-closed).
 * - Special targets ([COLOR], [SETTINGS]) use the same open-window mechanism as apps.
 *
 * Listeners are told on every change, so the accessibility service reacts at once instead of
 * polling (a steady battery drain).
 */
object LockEngine {
    /** Target name for "colour allowed" (grayscale paused). */
    const val COLOR = "@color"

    /** Target name for "GuardLock's own Settings pages may be opened". */
    const val SETTINGS = "@settings"

    @Volatile
    private var locked: Map<String, String> = emptyMap() // pkg -> name
    private val openUntil = ConcurrentHashMap<String, Long>() // target -> elapsedRealtime deadline
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    private fun notifyChanged() = listeners.forEach { it() }

    fun load() {
        locked = fromJson(Prefs.lockedJson).associate { it.pkg to it.name }
    }

    fun apps(): List<LockedApp> =
        locked.map { LockedApp(it.key, it.value) }.sortedBy { it.name.lowercase() }

    /** Easy to lock: adding is instant and needs no approval. */
    fun add(items: List<LockedApp>) {
        locked = locked + items.associate { it.pkg to it.name }
        Prefs.lockedJson = toJson(apps())
        notifyChanged()
    }

    /** Hard to unlock: only [Unlock.submit] calls this, after the wait and the task. */
    fun remove(pkg: String) {
        locked = locked - pkg
        openUntil.remove(pkg)
        Prefs.lockedJson = toJson(apps())
        notifyChanged()
    }

    fun grantOpen(target: String, ms: Long) {
        openUntil[target] = SystemClock.elapsedRealtime() + ms
        notifyChanged()
    }

    fun isOpen(target: String): Boolean =
        (openUntil[target] ?: 0L) > SystemClock.elapsedRealtime()

    fun isBlocked(pkg: String): Boolean = pkg in locked && !isOpen(pkg)

    fun remainingMs(target: String): Long =
        ((openUntil[target] ?: 0L) - SystemClock.elapsedRealtime()).coerceAtLeast(0L)

    /** Ms until the soonest open window ends, or null if none is open. */
    fun nextExpiryMs(): Long? {
        val now = SystemClock.elapsedRealtime()
        return openUntil.values.map { it - now }.filter { it > 0 }.minOrNull()
    }

    fun label(pkg: String): String = locked[pkg] ?: pkg

    private fun toJson(apps: List<LockedApp>): String {
        val arr = JSONArray()
        apps.forEach { arr.put(JSONObject().put("pkg", it.pkg).put("name", it.name)) }
        return arr.toString()
    }

    private fun fromJson(s: String): List<LockedApp> = runCatching {
        val arr = JSONArray(s)
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            LockedApp(o.getString("pkg"), o.getString("name"))
        }
    }.getOrDefault(emptyList())
}
