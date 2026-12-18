package com.vortex.lifeline.ui

import android.app.Activity
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.util.LocaleHelper
import kotlinx.coroutines.delay

/** "Power is out" button with a countdown of the household's backup hours. */
@Composable
fun PowerCard(vm: MainViewModel, onAskForHelp: () -> Unit) {
    val start by vm.outageStart.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val hours = profile?.backupHours?.toDoubleOrNull()?.takeIf { it > 0 }
    val now by produceState(System.currentTimeMillis(), start) {
        while (true) { value = System.currentTimeMillis(); delay(30_000) }
    }

    val out = start > 0
    val elapsed = if (out) now - start else 0L
    val total = hours?.let { (it * 3_600_000).toLong() }
    val left = total?.let { it - elapsed }
    val low = out && left != null && left <= 60 * 60_000L

    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.power_title), fontWeight = FontWeight.SemiBold)
            if (!out) {
                Text(stringResource(R.string.power_ok), style = MaterialTheme.typography.bodySmall)
                Button(onClick = vm::startOutage) { Text(stringResource(R.string.power_btn_out)) }
            } else {
                Text(stringResource(R.string.power_out_for, durationText(elapsed)))
                when {
                    left == null -> Text(stringResource(R.string.power_no_hours), style = MaterialTheme.typography.bodySmall)
                    left <= 0 -> Text(
                        stringResource(R.string.power_exhausted),
                        color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold,
                    )
                    else -> {
                        Text(
                            stringResource(R.string.power_left, durationText(left)),
                            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                        )
                        LinearProgressIndicator(
                            progress = { (left.toFloat() / total!!).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text(stringResource(R.string.power_estimate), style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::endOutage) { Text(stringResource(R.string.power_btn_back)) }
                    if (low || left == null || left <= 0) {
                        Button(
                            onClick = onAskForHelp,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F), contentColor = Color.White),
                        ) { Text(stringResource(R.string.power_ask_help)) }
                    }
                }
            }
        }
    }
}

/** Daily medication alarms. They work with no network. */
@Composable
fun RemindersCard(vm: MainViewModel) {
    val ctx = LocalContext.current
    val items by vm.reminders.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }

    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.rem_title), fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.rem_note), style = MaterialTheme.typography.bodySmall)
            if (items.isEmpty()) Text(stringResource(R.string.rem_none), style = MaterialTheme.typography.bodySmall)
            items.forEach { r ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("%02d:%02d".format(r.hour, r.minute), fontWeight = FontWeight.Bold)
                        Text(r.label, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = r.enabled, onCheckedChange = { vm.setReminderEnabled(r, it) })
                    TextButton(onClick = { vm.deleteReminder(r) }) { Text(stringResource(R.string.delete)) }
                }
            }
            OutlinedButton(onClick = { adding = true }) { Text(stringResource(R.string.rem_add)) }
        }
    }

    if (adding) {
        var label by remember { mutableStateOf("") }
        var hour by remember { mutableStateOf(8) }
        var minute by remember { mutableStateOf(0) }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.rem_add)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(label, { label = it }, label = { Text(stringResource(R.string.rem_label)) }, singleLine = true)
                    OutlinedButton(onClick = {
                        TimePickerDialog(ctx, { _, h, m -> hour = h; minute = m }, hour, minute, true).show()
                    }) { Text("%s  %02d:%02d".format(stringResource(R.string.rem_time), hour, minute)) }
                }
            },
            confirmButton = {
                TextButton(enabled = label.isNotBlank(), onClick = { vm.addReminder(label, hour, minute); adding = false }) {
                    Text(stringResource(R.string.add))
                }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** English, Tamil or Hindi. Changing it restarts the screen so every string is re-read. */
@Composable
fun LanguageCard() {
    val ctx = LocalContext.current
    val current = remember { LocaleHelper.tag(ctx) }
    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.lang_title), fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LocaleHelper.languages.forEach { (tag, name) ->
                    FilterChip(
                        selected = tag == current,
                        onClick = {
                            if (tag != current) {
                                LocaleHelper.set(ctx, tag)
                                (ctx as? Activity)?.recreate()
                            }
                        },
                        label = { Text(name) },
                    )
                }
            }
        }
    }
}
