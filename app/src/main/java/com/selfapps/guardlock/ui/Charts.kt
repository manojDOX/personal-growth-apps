package com.selfapps.guardlock.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.selfapps.guardlock.data.UsageDay
import com.selfapps.guardlock.usage.UsageCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

// The phone is grayscale, so the charts use ONE colour and carry every value as text.
private val BarColor = Color(0xFF1E6FD9)

private fun formatMs(ms: Long): String {
    val m = ms / 60_000
    return if (m >= 60) "${m / 60}h ${(m % 60).toString().padStart(2, '0')}m" else "${m}m"
}

/** Your own screen time, read on this phone. Nothing is sent anywhere. */
@Composable
fun ScreenTimeTab() {
    val ctx = LocalContext.current
    var access by remember { mutableStateOf(UsageCollector.hasAccess(ctx)) }
    var days by remember { mutableStateOf<List<UsageDay>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = UsageCollector.hasAccess(ctx) }

    LaunchedEffect(access) {
        if (!access) return@LaunchedEffect
        val today = LocalDate.now()
        days = withContext(Dispatchers.Default) {
            (6 downTo 0).map { UsageCollector.day(ctx, today.minusDays(it.toLong())) }
        }
        loaded = true
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("Screen time", style = MaterialTheme.typography.headlineMedium) }

        if (!access) {
            item {
                Text("Turn on Usage access to see your screen time.")
            }
            item {
                Button(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                            .setData(Uri.parse("package:${ctx.packageName}"))
                    )
                }) { Text("Open Usage access settings") }
            }
            return@LazyColumn
        }
        if (!loaded) {
            item { Text("Loading…") }
            return@LazyColumn
        }

        val today = days.lastOrNull()
        val withData = days.filter { it.totalMs > 0 }
        val avg = if (withData.isEmpty()) 0L else withData.sumOf { it.totalMs } / withData.size

        item {
            ChartCard("Today") {
                Text(formatMs(today?.totalMs ?: 0L), style = MaterialTheme.typography.displaySmall)
                Text("Average of days with data: ${formatMs(avg)}", style = MaterialTheme.typography.bodySmall)
            }
        }
        item { ChartCard("Last 7 days") { WeekChart(days) } }
        item { ChartCard("Top apps today") { TopApps(today) } }
    }
}

@Composable
private fun ChartCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** One horizontal bar with its label on the left and its value on the right. */
@Composable
private fun TotalBar(label: String, ms: Long, maxMs: Long) {
    val frac = if (maxMs <= 0) 0f else (ms.toFloat() / maxMs).coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(110.dp), maxLines = 1, style = MaterialTheme.typography.bodySmall)
        Box(Modifier.weight(1f).height(16.dp)) {
            Box(
                Modifier
                    .fillMaxWidth(frac)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(BarColor)
            )
        }
        Text(
            formatMs(ms),
            Modifier.width(64.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** One bar per day on a shared scale, day name underneath, value on top. */
@Composable
private fun WeekChart(days: List<UsageDay>) {
    val max = days.maxOfOrNull { it.totalMs } ?: 0L
    val barArea = 110.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        days.forEach { d ->
            val frac = if (max <= 0 || d.totalMs <= 0) 0f else (d.totalMs.toFloat() / max).coerceIn(0.02f, 1f)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(formatMs(d.totalMs), fontSize = 9.sp)
                Box(Modifier.height(barArea), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .width(16.dp)
                            .fillMaxHeight(frac)
                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(BarColor)
                    )
                }
                Text(
                    LocalDate.parse(d.date).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).take(3),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TopApps(day: UsageDay?) {
    val rows = day?.apps.orEmpty().take(8)
    if (rows.isEmpty()) {
        Text("No app data for today yet.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val max = rows.maxOf { it.ms }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { TotalBar(it.name, it.ms, max) }
    }
}
