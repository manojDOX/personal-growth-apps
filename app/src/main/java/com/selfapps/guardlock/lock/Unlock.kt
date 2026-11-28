package com.selfapps.guardlock.lock

import android.os.SystemClock
import com.selfapps.guardlock.data.Prefs
import org.json.JSONObject
import java.security.SecureRandom

/**
 * With no guardian, the only "key" is friction: wait, then do a task, then you get 5 minutes.
 *
 *   1. REQUEST  - starts a wait ([waitMs]). You can leave the screen. The wait keeps running.
 *   2. READY    - when the wait ends you get a random code to type exactly. You have [ANSWER_MS].
 *   3. DONE     - a right answer opens the app for [OPEN_MS], or removes the lock (for [Kind.REMOVE]).
 *
 * A wrong answer gives a new code. Missing the answer time cancels the request (wait again).
 * A phone restart cancels every request.
 */
object Unlock {
    enum class Kind { OPEN, REMOVE }

    const val OPEN_MS = 5 * 60_000L
    const val ANSWER_MS = 4 * 60_000L
    private const val CODE_LENGTH = 40

    // No 0/O/1/l/I so the code can be read on a small screen.
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"

    sealed interface State {
        data object None : State
        data class Waiting(val msLeft: Long) : State
        data class Ready(val code: String, val msLeft: Long) : State
    }

    private class Pending(val readyAt: Long, val boot: Int, val code: String)

    /** How long the wait is for this request. Longer for things that weaken the whole setup. */
    fun waitMs(target: String, kind: Kind): Long = when {
        kind == Kind.REMOVE -> 30 * 60_000L
        target == LockEngine.SETTINGS -> 30 * 60_000L
        target == LockEngine.COLOR -> 5 * 60_000L
        else -> 3 * 60_000L
    }

    private fun key(target: String, kind: Kind) = "$target#${kind.name}"

    private fun newCode(): String {
        val rnd = SecureRandom()
        return buildString { repeat(CODE_LENGTH) { append(ALPHABET[rnd.nextInt(ALPHABET.length)]) } }
    }

    @Synchronized
    fun request(target: String, kind: Kind) {
        if (get(target, kind) != null) return
        val all = load()
        all[key(target, kind)] = Pending(
            readyAt = SystemClock.elapsedRealtime() + waitMs(target, kind),
            boot = Prefs.bootCount,
            code = newCode(),
        )
        save(all)
    }

    @Synchronized
    fun cancel(target: String, kind: Kind) {
        val all = load()
        if (all.remove(key(target, kind)) != null) save(all)
    }

    @Synchronized
    fun state(target: String, kind: Kind): State {
        val p = get(target, kind) ?: return State.None
        val now = SystemClock.elapsedRealtime()
        return when {
            now < p.readyAt -> State.Waiting(p.readyAt - now)
            else -> State.Ready(p.code, p.readyAt + ANSWER_MS - now)
        }
    }

    /** Returns true and applies the result if [answer] matches the code. */
    @Synchronized
    fun submit(target: String, kind: Kind, answer: String): Boolean {
        val st = state(target, kind)
        if (st !is State.Ready) return false
        if (answer.trim() != st.code) {
            // Wrong: new code, same ready window. Typing from memory or guessing never works.
            val all = load()
            val old = all[key(target, kind)] ?: return false
            all[key(target, kind)] = Pending(old.readyAt, old.boot, newCode())
            save(all)
            return false
        }
        cancel(target, kind)
        apply(target, kind)
        return true
    }

    private fun apply(target: String, kind: Kind) {
        when {
            kind == Kind.OPEN -> LockEngine.grantOpen(target, OPEN_MS)
            target == LockEngine.COLOR -> {
                Prefs.grayscale = false
                LockEngine.grantOpen(target, 1) // wakes listeners so grayscale is re-checked now
            }
            target == LockEngine.SETTINGS -> Unit
            else -> LockEngine.remove(target)
        }
    }

    // ---------- storage ----------

    /** The pending request, or null. Drops it if it expired or a restart happened. */
    private fun get(target: String, kind: Kind): Pending? {
        val all = load()
        val p = all[key(target, kind)] ?: return null
        val now = SystemClock.elapsedRealtime()
        val dead = p.boot != Prefs.bootCount || now > p.readyAt + ANSWER_MS
        if (dead) {
            all.remove(key(target, kind))
            save(all)
            return null
        }
        return p
    }

    private fun load(): MutableMap<String, Pending> = runCatching {
        val o = JSONObject(Prefs.pendingJson)
        val m = mutableMapOf<String, Pending>()
        o.keys().forEach { k ->
            val j = o.getJSONObject(k)
            m[k] = Pending(j.getLong("readyAt"), j.getInt("boot"), j.getString("code"))
        }
        m
    }.getOrDefault(mutableMapOf())

    private fun save(all: Map<String, Pending>) {
        val o = JSONObject()
        all.forEach { (k, p) ->
            o.put(k, JSONObject().put("readyAt", p.readyAt).put("boot", p.boot).put("code", p.code))
        }
        Prefs.pendingJson = o.toString()
    }
}
