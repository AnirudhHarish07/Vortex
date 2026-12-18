package com.vortex.lifeline.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Accessible
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DirectionsRun
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.SyncPhase
import com.vortex.lifeline.util.BoxEvent
import com.vortex.lifeline.util.BoxLink
import com.vortex.lifeline.util.BoxState

/** Home dashboard card: pairs with the box and checks the Bluetooth link. */
@Composable
fun BoxSyncCard(vm: MainViewModel, onSync: () -> Unit, modifier: Modifier = Modifier) {
    val sync by vm.boxSync.collectAsStateWithLifecycle()
    val status by vm.boxStatus.collectAsStateWithLifecycle()
    val working = sync.phase == SyncPhase.PAIRING || sync.phase == SyncPhase.CONNECTING

    val spin = rememberInfiniteTransition(label = "sync")
    val pulse by spin.animateFloat(0.85f, 1.15f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse), label = "p")

    val (icon, tint) = when (sync.phase) {
        SyncPhase.CONNECTED -> Icons.Filled.BluetoothConnected to Ocean.Green
        SyncPhase.FAILED -> Icons.Filled.BluetoothDisabled to Ocean.Red
        SyncPhase.PAIRING, SyncPhase.CONNECTING -> Icons.Filled.BluetoothSearching to Ocean.Cyan
        SyncPhase.IDLE -> Icons.Filled.Bluetooth to (if (status.state == BoxState.PAIRED) Ocean.Green else Ocean.Dim)
    }
    val text = when (sync.phase) {
        SyncPhase.PAIRING -> stringResource(R.string.box_sync_pairing)
        SyncPhase.CONNECTING -> stringResource(R.string.box_sync_connecting)
        SyncPhase.CONNECTED, SyncPhase.FAILED -> sync.message
        SyncPhase.IDLE ->
            if (status.state == BoxState.PAIRED) stringResource(R.string.box_sync_idle_paired, status.name.ifBlank { BoxLink.BOX_NAME })
            else stringResource(R.string.box_sync_idle_new)
    }

    Glass(modifier.fillMaxWidth(), delayMs = 40) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(52.dp).graphicsLayer { if (working) { scaleX = pulse; scaleY = pulse } }
                        .background(tint.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, Modifier.size(28.dp), tint = tint) }
                Column(Modifier.weight(1f)) {
                    SectionLabel(stringResource(R.string.box_sync_title))
                    AnimatedContent(text, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }, label = "syncText") { t ->
                        Text(t, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Ocean.Cyan, trackColor = Color.White.copy(alpha = 0.12f))
            Button(onClick = onSync, enabled = !working, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(
                    stringResource(if (sync.phase == SyncPhase.CONNECTED) R.string.btn_box_resync else R.string.btn_box_sync),
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

private fun iconFor(e: BoxEvent): ImageVector = when (e) {
    BoxEvent.EVACUATE -> Icons.Filled.DirectionsRun
    BoxEvent.VENTILATOR -> Icons.Filled.Air
    BoxEvent.OXYGEN -> Icons.Filled.Air
    BoxEvent.DIALYSIS -> Icons.Filled.WaterDrop
    BoxEvent.WHEELCHAIR -> Icons.Filled.Accessible
    BoxEvent.CANCEL -> Icons.Filled.Cancel
}

/**
 * The Emergency tab's remote: once the box is synced, each button sends the same request as the
 * physical remote. It works with no cell signal or internet, because the box uploads by itself.
 */
@Composable
fun BoxRequestCard(vm: MainViewModel, onSync: () -> Unit) {
    val ctx = LocalContext.current
    val status by vm.boxStatus.collectAsStateWithLifecycle()
    val sync by vm.boxSync.collectAsStateWithLifecycle()
    val busy by vm.boxBusy.collectAsStateWithLifecycle()
    val sending by vm.boxSending.collectAsStateWithLifecycle()
    val sent by vm.boxSent.collectAsStateWithLifecycle()
    val failed by vm.boxFailure.collectAsStateWithLifecycle()
    val paired = status.state == BoxState.PAIRED
    val connected = sync.phase == SyncPhase.CONNECTED

    // A request that never reached the box stays on screen until it is handled.
    failed?.let { e ->
        Glass(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFC62828))) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.box_failed_title), color = Color.White, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.box_failed_text, stringResource(e.labelRes)), color = Color.White, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.sendBox(e) }, enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFFC62828)),
                    ) { Text(stringResource(R.string.retry)) }
                    Button(
                        onClick = { placeCall(ctx, "112") },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFFC62828)),
                    ) { Text(stringResource(R.string.box_call_112)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.smsHelp(e) }) { Text(stringResource(R.string.box_sms_contacts), color = Color.White) }
                    TextButton(onClick = vm::dismissBoxFailure) { Text(stringResource(R.string.dismiss), color = Color.White) }
                }
            }
        }
    }

    Glass(Modifier.fillMaxWidth(), delayMs = 60) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.remote_title), Modifier.weight(1f), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                val c = if (connected) Ocean.Green else Ocean.Amber
                Row(
                    Modifier.background(c.copy(alpha = 0.16f), androidx.compose.foundation.shape.RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PulseDot(c, 4.dp)
                    Text(
                        stringResource(if (connected) R.string.remote_connected else R.string.remote_not_synced),
                        Modifier.padding(start = 2.dp), color = c, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
            Text(
                stringResource(if (connected) R.string.remote_hint_connected else R.string.remote_hint_sync),
                style = MaterialTheme.typography.bodySmall, color = Ocean.Dim,
            )
            if (!connected) {
                Button(onClick = onSync, Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Bluetooth, null, Modifier.size(18.dp))
                    Text(stringResource(R.string.btn_box_sync), Modifier.padding(start = 6.dp), fontWeight = FontWeight.ExtraBold)
                }
            }

            // Two per row keeps the touch targets large. Taps send straight away, like a remote.
            listOf(
                listOf(BoxEvent.EVACUATE, BoxEvent.VENTILATOR),
                listOf(BoxEvent.OXYGEN, BoxEvent.DIALYSIS),
                listOf(BoxEvent.WHEELCHAIR, BoxEvent.CANCEL),
            ).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { e ->
                        RemoteButton(
                            e, enabled = paired && !busy, isSending = sending == e, isSent = sent == e,
                            modifier = Modifier.weight(1f),
                        ) { buzz(ctx); vm.sendBox(e) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteButton(e: BoxEvent, enabled: Boolean, isSending: Boolean, isSent: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val urgent = e == BoxEvent.EVACUATE
    val cancel = e == BoxEvent.CANCEL
    val container = when {
        isSent -> Ocean.Green
        urgent -> Color(0xFFD32F2F)
        cancel -> Color.White.copy(alpha = 0.10f)
        else -> Ocean.Green.copy(alpha = 0.20f)
    }
    val content = when {
        isSent -> Color(0xFF002111)
        urgent -> Color.White
        cancel -> Color.White
        else -> Ocean.Green
    }
    Button(
        onClick = onClick, enabled = enabled || isSending || isSent, modifier = modifier.height(64.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container, contentColor = content,
            disabledContainerColor = Color.White.copy(alpha = 0.06f), disabledContentColor = Color.White.copy(alpha = 0.35f),
        ),
    ) {
        AnimatedContent(
            targetState = if (isSending) 1 else if (isSent) 2 else 0,
            transitionSpec = { (fadeIn(tween(200)) + scaleIn(tween(250), 0.6f)) togetherWith fadeOut(tween(120)) },
            label = "remoteIcon",
        ) { s ->
            when (s) {
                1 -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.5.dp, color = content)
                2 -> Icon(Icons.Filled.Check, null, Modifier.size(22.dp))
                else -> Icon(iconFor(e), null, Modifier.size(22.dp))
            }
        }
        Text(stringResource(e.labelRes), Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
