package com.vortex.lifeline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.util.BoxState
import com.vortex.lifeline.util.Geo
import com.vortex.lifeline.util.Signal
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** Dashboard: overall status, backup-power gauge, direction to the box, key stats, SOS and nearest help. */
@Composable
fun HomeScreen(
    vm: MainViewModel,
    onSyncBox: () -> Unit,
    onOpenMedicalId: () -> Unit,
    onOpenEmergency: () -> Unit,
    onSos: () -> Unit,
    onHint: () -> Unit,
) {
    val ctx = LocalContext.current
    val profile by vm.profile.collectAsStateWithLifecycle()
    val signal by vm.signal.collectAsStateWithLifecycle()
    val warnings by vm.warnings.collectAsStateWithLifecycle()
    val outageStart by vm.outageStart.collectAsStateWithLifecycle()
    val nearest by vm.nearestOfEach.collectAsStateWithLifecycle()
    val box by vm.boxStatus.collectAsStateWithLifecycle()
    val cloud by vm.cloud.collectAsStateWithLifecycle()
    val fix by vm.fix.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis(), outageStart) {
        while (true) { value = System.currentTimeMillis(); delay(30_000) }
    }

    // Overall status, in order of urgency.
    val out = outageStart > 0
    val (statusText, statusColor) = when {
        warnings.isNotEmpty() -> R.string.status_hazard to Ocean.Red
        out -> R.string.status_power to Ocean.Amber
        else -> R.string.status_safe to Ocean.Green
    }

    // Backup power.
    val hours = profile?.backupHours?.toDoubleOrNull()?.takeIf { it > 0 }
    val totalMs = hours?.let { (it * 3_600_000).toLong() }
    val leftMs = if (out && totalMs != null) (totalMs - (now - outageStart)).coerceAtLeast(0) else totalMs
    val gaugeProgress = when {
        totalMs == null -> 0f
        out -> leftMs!!.toFloat() / totalMs
        else -> 1f
    }
    val lowPower = out && leftMs != null && leftMs <= 3_600_000L
    val gaugeColor = when {
        lowPower -> Ocean.Red
        out -> Ocean.Amber
        else -> Ocean.Green
    }
    val gaugeValue = leftMs?.let { it / 3_600_000f }

    // Direction and distance to the box.
    val boxLat = profile?.boxLat
    val boxLon = profile?.boxLon
    val bearing = if (boxLat != null && boxLon != null) Geo.bearing(fix.lat, fix.lon, boxLat, boxLon).toFloat() else null
    val boxKm = if (boxLat != null && boxLon != null) Geo.distanceKm(fix.lat, fix.lon, boxLat, boxLon) else null

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenTitle(stringResource(R.string.home_title))
        StatusPill(stringResource(statusText), statusColor, Modifier.fillMaxWidth())
        WarningsCard(warnings)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glass(Modifier.weight(1f), delayMs = 60) {
                Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    ArcGauge(gaugeProgress, gaugeColor, Modifier.fillMaxWidth()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CountText(gaugeValue, 1, color = gaugeColor)
                            Text(
                                stringResource(if (out) R.string.tile_hrs_left else R.string.tile_hrs_backup),
                                fontSize = 11.sp, color = Ocean.Dim, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                            )
                        }
                    }
                    SectionLabel(stringResource(R.string.tile_backup), Modifier.padding(top = 4.dp))
                }
            }
            Glass(Modifier.weight(1f), delayMs = 120) {
                Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CompassDial(bearing, Modifier.fillMaxWidth())
                    SectionLabel(
                        boxKm?.let { stringResource(R.string.tile_box_dist, Geo.format(it)) } ?: stringResource(R.string.box_unset),
                        Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val (cellText, cellColor) = when (signal) {
                Signal.AVAILABLE -> R.string.val_ok to Ocean.Green
                Signal.EMERGENCY_ONLY -> R.string.val_emergency to Ocean.Amber
                Signal.NONE -> R.string.val_none to Ocean.Red
                Signal.UNKNOWN -> R.string.val_unknown to Color.White
            }
            StatTile(Icons.Filled.SignalCellularAlt, stringResource(R.string.tile_cell), stringResource(cellText), Modifier.weight(1f), cellColor, 180)
            val paired = box.state == BoxState.PAIRED
            StatTile(
                Icons.Filled.Bluetooth, stringResource(R.string.tile_link),
                stringResource(if (paired) R.string.val_paired else R.string.val_not_paired), Modifier.weight(1f),
                if (paired) Ocean.Green else Ocean.Dim, 240,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile(
                Icons.Filled.NearMe, stringResource(R.string.tile_gps),
                stringResource(if (fix.live) R.string.val_live else R.string.val_saved), Modifier.weight(1f),
                if (fix.live) Ocean.Green else Ocean.Amber, 300,
            )
            StatTile(
                Icons.Filled.CloudSync, stringResource(R.string.tile_sync),
                if (cloud.lastSync == 0L) stringResource(R.string.cloud_never)
                else DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(cloud.lastSync)),
                Modifier.weight(1f), delayMs = 360,
            )
        }

        BoxSyncCard(vm, onSync = onSyncBox)
        PowerCard(vm, onAskForHelp = onOpenEmergency)

        Glass(Modifier.fillMaxWidth(), delayMs = 100) {
            Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SosButton(150.dp, onTapHint = onHint, onSend = onSos)
                Text(stringResource(R.string.sos_hint), style = MaterialTheme.typography.bodySmall, color = Ocean.Dim, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.sendSafe() }, Modifier.weight(1f)) { Text(stringResource(R.string.btn_safe)) }
                    OutlinedButton(onClick = { vm.shareLocation() }, Modifier.weight(1f)) { Text(stringResource(R.string.btn_share_loc)) }
                }
                Button(onClick = onOpenMedicalId, Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_medical_id)) }
            }
        }

        if (nearest.isNotEmpty()) {
            SectionLabel(stringResource(R.string.nearest_help))
            nearest.forEachIndexed { i, n ->
                Glass(Modifier.fillMaxWidth(), delayMs = 80 * i) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(n.place.name, fontWeight = FontWeight.Bold)
                            Text(
                                "${placeTypeLabel(n.place.placeType)} · ${Geo.format(n.distanceKm)} ${Geo.compass(n.bearing)}",
                                style = MaterialTheme.typography.bodySmall, color = Ocean.Dim,
                            )
                        }
                        if (n.place.phone.isNotBlank()) TextButton(onClick = { placeCall(ctx, n.place.phone) }) { Text(stringResource(R.string.call)) }
                    }
                }
            }
        }
        Box(Modifier.padding(bottom = 8.dp))
    }
}
