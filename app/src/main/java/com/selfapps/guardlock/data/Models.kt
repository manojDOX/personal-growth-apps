package com.selfapps.guardlock.data

/** One app on the lock list. */
data class LockedApp(val pkg: String, val name: String)

data class InstalledApp(val pkg: String, val name: String)

data class AppUsage(val pkg: String, val name: String, val ms: Long)

/** Foreground time for one local calendar day. [date] is ISO yyyy-MM-dd. */
data class UsageDay(val date: String, val totalMs: Long, val apps: List<AppUsage>)
