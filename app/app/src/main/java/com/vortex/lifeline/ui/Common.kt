package com.vortex.lifeline.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vortex.lifeline.AreaWarning
import com.vortex.lifeline.R

@StringRes
fun eventLabelRes(event: String): Int? = when (event.uppercase()) {
    "VENTILATOR" -> R.string.event_VENTILATOR
    "DIALYSIS" -> R.string.event_DIALYSIS
    "OXYGEN" -> R.string.event_OXYGEN
    "WHEELCHAIR" -> R.string.event_WHEELCHAIR
    "CANCEL" -> R.string.event_CANCEL
    "EVACUATE" -> R.string.event_EVACUATE
    else -> null
}

@Composable
fun eventLabel(event: String): String =
    eventLabelRes(event)?.let { stringResource(it) } ?: event.lowercase().replaceFirstChar { it.uppercase() }

@Composable
fun statusLabel(status: String, withdrawn: Boolean): String = when {
    withdrawn -> stringResource(R.string.status_Cancelled)
    status == "New" -> stringResource(R.string.status_New)
    status == "Assigned" -> stringResource(R.string.status_Assigned)
    status == "Reached" -> stringResource(R.string.status_Reached)
    status == "Closed" -> stringResource(R.string.status_Closed)
    else -> status
}

@Composable
fun hazardLabel(kind: String): String = stringResource(
    when (kind.uppercase()) {
        "FLOOD" -> R.string.hazard_FLOOD
        "FIRE" -> R.string.hazard_FIRE
        "CYCLONE" -> R.string.hazard_CYCLONE
        "ROAD_BLOCKED" -> R.string.hazard_ROAD_BLOCKED
        "POWER_OUTAGE" -> R.string.hazard_POWER_OUTAGE
        else -> R.string.hazard_OTHER
    },
)

@Composable
fun durationText(ms: Long): String {
    val minutes = (ms / 60_000).coerceAtLeast(0)
    return if (minutes >= 60) stringResource(R.string.duration_hm, minutes / 60, minutes % 60)
    else stringResource(R.string.duration_m, minutes)
}

/** Red banner listing hazard zones that cover the user or the box. Draws nothing when there are none. */
@Composable
fun WarningsCard(warnings: List<AreaWarning>, modifier: Modifier = Modifier) {
    if (warnings.isEmpty()) return
    Glass(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFC62828))) {
        Column(Modifier.padding(12.dp)) {
            warnings.forEach { w ->
                val name = "${hazardLabel(w.hazard.kind)}: ${w.hazard.title}"
                Text(
                    stringResource(if (w.atBox) R.string.warn_box else R.string.warn_here, name),
                    color = Color.White, fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
