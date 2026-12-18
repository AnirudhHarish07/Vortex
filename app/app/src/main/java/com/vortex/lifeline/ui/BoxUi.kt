package com.vortex.lifeline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.util.BoxEvent
import com.vortex.lifeline.util.BoxLink
import com.vortex.lifeline.util.BoxState

/**
 * Sends a request to the main box over Bluetooth, like pressing a remote button. The box then
 * forwards it to the responders itself, so this works with no cellular signal and no internet.
 */
@Composable
fun BoxRequestCard(vm: MainViewModel, requestPermissions: () -> Unit) {
    val ctx = LocalContext.current
    val status by vm.boxStatus.collectAsStateWithLifecycle()
    val busy by vm.boxBusy.collectAsStateWithLifecycle()
    val failed by vm.boxFailure.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<BoxEvent?>(null) }
    val paired = status.state == BoxState.PAIRED

    // A request that never reached the box stays on screen until it is handled.
    failed?.let { e ->
        Glass(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFC62828))) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.box_failed_title), color = Color.White, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.box_failed_text, stringResource(e.labelRes)), color = Color.White, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.sendBox(e) }, enabled = !busy) { Text(stringResource(R.string.retry)) }
                    Button(onClick = { placeCall(ctx, "112") }) { Text(stringResource(R.string.box_call_112)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.smsHelp(e) }) { Text(stringResource(R.string.box_sms_contacts), color = Color.White) }
                    TextButton(onClick = vm::dismissBoxFailure) { Text(stringResource(R.string.dismiss), color = Color.White) }
                }
            }
        }
    }

    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.box_title), fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.box_intro), style = MaterialTheme.typography.bodySmall)
            Text(
                when (status.state) {
                    BoxState.NO_BLUETOOTH -> stringResource(R.string.box_no_bt)
                    BoxState.NEED_PERMISSION -> stringResource(R.string.box_need_permission)
                    BoxState.BLUETOOTH_OFF -> stringResource(R.string.box_bt_off)
                    BoxState.NOT_PAIRED -> stringResource(R.string.box_not_paired, BoxLink.BOX_NAME)
                    BoxState.PAIRED -> stringResource(R.string.box_paired, status.name, status.address)
                },
                style = MaterialTheme.typography.labelSmall,
            )
            if (status.state == BoxState.NEED_PERMISSION) Button(onClick = requestPermissions) { Text(stringResource(R.string.box_allow_bt)) }
            if (!paired) OutlinedButton(onClick = vm::refreshBox) { Text(stringResource(R.string.check_again)) }

            // Two per row keeps the touch targets large.
            listOf(
                listOf(BoxEvent.EVACUATE, BoxEvent.VENTILATOR),
                listOf(BoxEvent.OXYGEN, BoxEvent.DIALYSIS),
                listOf(BoxEvent.WHEELCHAIR, BoxEvent.CANCEL),
            ).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { e ->
                        val modifier = Modifier.weight(1f)
                        if (e == BoxEvent.CANCEL) OutlinedButton(onClick = { pending = e }, modifier, enabled = paired && !busy) { Text(stringResource(e.labelRes)) }
                        else Button(onClick = { pending = e }, modifier, enabled = paired && !busy) { Text(stringResource(e.labelRes)) }
                    }
                }
            }
            if (busy) Text(stringResource(R.string.box_contacting), style = MaterialTheme.typography.bodySmall)
        }
    }

    pending?.let { e ->
        val cancel = e == BoxEvent.CANCEL
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (cancel) stringResource(R.string.box_confirm_cancel_title) else stringResource(R.string.box_confirm_title, stringResource(e.labelRes))) },
            text = { Text(stringResource(if (cancel) R.string.box_confirm_cancel_text else R.string.box_confirm_text)) },
            confirmButton = { TextButton(onClick = { pending = null; vm.sendBox(e) }) { Text(stringResource(R.string.send)) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.back)) } },
        )
    }
}
