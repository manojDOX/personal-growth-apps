package com.selfapps.guardlock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.selfapps.guardlock.lock.Unlock
import kotlinx.coroutines.delay

/** A value that goes up once a second, to redraw countdowns. */
@Composable
fun rememberTick(): Long {
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }
    return tick
}

fun mmss(ms: Long): String {
    val s = (ms + 999) / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * The whole "no guardian" key: request -> wait -> type a code -> done.
 * [onDone] runs after a right answer (the effect, such as "open for 5 min", is already applied).
 */
@Composable
fun UnlockPanel(
    target: String,
    kind: Unlock.Kind,
    idleLabel: String,
    modifier: Modifier = Modifier,
    onDone: () -> Unit = {},
) {
    val tick = rememberTick()
    var version by remember { mutableIntStateOf(0) }
    val state = remember(tick, version, target, kind) { Unlock.state(target, kind) }
    var input by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val waitMin = Unlock.waitMs(target, kind) / 60_000

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (state) {
            Unlock.State.None -> {
                OutlinedButton(
                    onClick = {
                        Unlock.request(target, kind)
                        wrong = false
                        version++
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("$idleLabel  (wait $waitMin min first)") }
            }

            is Unlock.State.Waiting -> {
                Text("Wait ${mmss(state.msLeft)}", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Then you type a long code. You can leave this screen. " +
                        "A phone restart cancels the request.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { Unlock.cancel(target, kind); version++ }) { Text("Cancel request") }
            }

            is Unlock.State.Ready -> {
                Text("Type this code exactly (no spaces):", style = MaterialTheme.typography.bodyMedium)
                Text(
                    state.code.chunked(4).joinToString(" "),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; wrong = false },
                    singleLine = true,
                    label = { Text("Code") },
                    isError = wrong,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (wrong) {
                    Text("Wrong. Here is a NEW code.", color = Red, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (Unlock.submit(target, kind, input.filter { !it.isWhitespace() })) {
                            input = ""
                            version++
                            onDone()
                        } else {
                            wrong = true
                            input = ""
                            version++
                        }
                    }) { Text("Confirm") }
                    TextButton(onClick = { Unlock.cancel(target, kind); input = ""; version++ }) { Text("Cancel") }
                }
                Text("Time left to answer: ${mmss(state.msLeft)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
