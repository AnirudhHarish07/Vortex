package com.vortex.lifeline.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.util.Signal

private data class Hotline(val number: String, @StringRes val label: Int)

// India. Check the state/district numbers for your region before release.
private val HOTLINES = listOf(
    Hotline("112", R.string.hot_112),
    Hotline("108", R.string.hot_108),
    Hotline("102", R.string.hot_102),
    Hotline("101", R.string.hot_101),
    Hotline("100", R.string.hot_100),
    Hotline("1070", R.string.hot_1070),
    Hotline("1077", R.string.hot_1077),
    Hotline("181", R.string.hot_181),
    Hotline("1098", R.string.hot_1098),
)

@Composable
fun EmergencyScreen(vm: MainViewModel, requestPermissions: () -> Unit) {
    val ctx = LocalContext.current
    val signal by vm.signal.collectAsStateWithLifecycle()
    // UNKNOWN (no phone-state permission) still allows the call; the phone itself decides.
    val canCall = signal != Signal.NONE

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScreenTitle(stringResource(R.string.emg_title))

        val (text, color) = when (signal) {
            Signal.AVAILABLE -> R.string.sig_available to Color(0xFF2E7D32)
            Signal.EMERGENCY_ONLY -> R.string.sig_emergency_only to Color(0xFFEF6C00)
            Signal.NONE -> R.string.sig_none to Color(0xFFC62828)
            Signal.UNKNOWN -> R.string.sig_unknown to Color(0xFF616161)
        }
        Glass(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = color)) {
            Text(stringResource(text), Modifier.padding(12.dp), color = Color.White, fontWeight = FontWeight.SemiBold)
        }

        Button(
            onClick = { placeCall(ctx, "112") },
            enabled = canCall,
            modifier = Modifier.fillMaxWidth().height(72.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F), contentColor = Color.White),
        ) { Text(stringResource(R.string.call_rescue), fontSize = 20.sp, fontWeight = FontWeight.Bold) }

        BoxRequestCard(vm, requestPermissions)

        if (!canCall) {
            Glass(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.nosig_title), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.nosig_text), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { vm.sendSos() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.nosig_queue)) }
                }
            }
        }

        HOTLINES.forEach { n ->
            Glass(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(n.number, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Text(stringResource(n.label), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = { placeCall(ctx, n.number) }, enabled = canCall) { Text(stringResource(R.string.call)) }
                }
            }
        }
    }
}
