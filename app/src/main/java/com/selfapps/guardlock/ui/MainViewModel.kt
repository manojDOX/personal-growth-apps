package com.selfapps.guardlock.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.selfapps.guardlock.data.InstalledApp
import com.selfapps.guardlock.data.LockedApp
import com.selfapps.guardlock.lock.LockEngine
import com.selfapps.guardlock.data.Prefs
import com.selfapps.guardlock.lock.SystemGuard
import kotlinx.coroutines.flow.MutableStateFlow

/** Everything is local: the lock list lives in [LockEngine], nothing is sent anywhere. */
class MainViewModel(app: Application) : AndroidViewModel(app) {
    var tab by mutableIntStateOf(0)

    val apps = MutableStateFlow(LockEngine.apps())

    private val listener: () -> Unit = { apps.value = LockEngine.apps() }

    init {
        LockEngine.addListener(listener)
    }

    override fun onCleared() {
        LockEngine.removeListener(listener)
    }

    /** Easy to lock: instant. */
    fun addApps(items: List<InstalledApp>) {
        LockEngine.add(items.map { LockedApp(it.pkg, it.name) })
    }

    /** Easy to lock: turning grayscale back ON is instant. Turning it off needs an unlock request. */
    fun grayscaleOn() {
        Prefs.grayscale = true
        SystemGuard.enforce(getApplication<Application>())
    }
}
