package com.vortex.lifeline.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.data.PlaceType
import com.vortex.lifeline.data.Profile

private val DEPENDENCIES = listOf("UNKNOWN", "VENTILATOR", "OXYGEN", "DIALYSIS", "WHEELCHAIR", "BEDRIDDEN")

@Composable
private fun dependencyLabel(d: String) = when (d) {
    "UNKNOWN" -> stringResource(R.string.dep_UNKNOWN)
    "BEDRIDDEN" -> stringResource(R.string.dep_BEDRIDDEN)
    else -> eventLabel(d)
}

@Composable
fun placeTypeLabel(t: PlaceType) = stringResource(
    when (t) {
        PlaceType.HOSPITAL -> R.string.place_HOSPITAL
        PlaceType.MEDICAL -> R.string.place_MEDICAL
        PlaceType.FIRE -> R.string.place_FIRE
        PlaceType.NGO -> R.string.place_NGO
        PlaceType.SHOP -> R.string.place_SHOP
    },
)

// ---- First launch: asked once ---------------------------------------------------------------------

/**
 * Shown only until the patient details have been saved once. After that the app opens straight to the
 * dashboard and the details can only be edited from the Me tab.
 */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val glow = rememberInfiniteTransition(label = "hero")
    val s by glow.animateFloat(0.94f, 1.08f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "s")
    Column(
        Modifier.statusBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.padding(top = 12.dp).size(96.dp).graphicsLayer { scaleX = s; scaleY = s }
                .background(Ocean.Green.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.HealthAndSafety, null, Modifier.size(54.dp), tint = Ocean.Green) }
        Text(stringResource(R.string.onb_title), fontSize = 26.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
        Text(stringResource(R.string.onb_sub), color = Ocean.Dim, textAlign = TextAlign.Center)
        LanguageCard()
        ProfileForm(Profile(), stringResource(R.string.btn_save_continue), onSubmit = { vm.saveProfile(it) }, onCancel = null)
    }
}

// ---- Me tab: read-only, then edit -----------------------------------------------------------------

@Composable
fun ProfileScreen(vm: MainViewModel, onOpenMedicalId: () -> Unit) {
    val saved by vm.profile.collectAsStateWithLifecycle()
    val p = saved ?: Profile()
    var editing by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AnimatedContent(
            editing,
            transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) },
            label = "edit",
        ) { e ->
            if (e) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ScreenTitle(stringResource(R.string.edit_title))
                    ProfileForm(p, stringResource(R.string.save), onSubmit = { vm.saveProfile(it); editing = false }, onCancel = { editing = false })
                }
            } else {
                ProfileView(p, onEdit = { editing = true }, onOpenMedicalId = onOpenMedicalId)
            }
        }
        if (!editing) {
            RemindersCard(vm)
            CloudCard(vm)
            LanguageCard()
        }
        Box(Modifier.padding(bottom = 8.dp))
    }
}

@Composable
private fun ProfileView(p: Profile, onEdit: () -> Unit, onOpenMedicalId: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Glass(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Avatar(p.name, 72.dp)
                Text(p.name, fontSize = 24.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.age.isNotBlank()) Chip("${stringResource(R.string.f_age)} ${p.age}")
                    if (p.bloodGroup.isNotBlank()) Chip(p.bloodGroup, Ocean.Red)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Button(onClick = onEdit) {
                        Icon(Icons.Filled.Edit, null, Modifier.size(18.dp))
                        Text(stringResource(R.string.btn_edit), Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(onClick = onOpenMedicalId) { Text(stringResource(R.string.btn_medical_id)) }
                }
            }
        }
        InfoCard(stringResource(R.string.sec_medical), 60, listOf(
            stringResource(R.string.f_allergies) to p.allergies,
            stringResource(R.string.f_conditions) to p.conditions,
            stringResource(R.string.f_medications) to p.medications,
            stringResource(R.string.f_dependency) to if (p.dependency == "UNKNOWN") "" else dependencyLabel(p.dependency),
            stringResource(R.string.f_can_walk) to stringResource(if (p.canWalk) R.string.yes else R.string.no),
            stringResource(R.string.f_backup) to p.backupHours,
            stringResource(R.string.f_dialysis_next) to p.nextDialysisDue,
        ))
        InfoCard(stringResource(R.string.sec_home), 120, listOf(
            stringResource(R.string.f_address) to p.address,
            stringResource(R.string.f_floor) to p.floor,
            stringResource(R.string.f_landmark) to p.landmark,
            stringResource(R.string.f_box_id) to p.boxId,
        ))
        InfoCard(stringResource(R.string.section_contacts), 180, listOf(
            p.contact1Name.ifBlank { stringResource(R.string.f_c1_name) } to p.contact1Phone,
            p.contact2Name.ifBlank { stringResource(R.string.f_c2_name) } to p.contact2Phone,
        ))
    }
}

@Composable
private fun Chip(text: String, color: androidx.compose.ui.graphics.Color = Ocean.Green) {
    Text(
        text, color = color, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp,
        modifier = Modifier.background(color.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

/** Card of label/value rows. Empty values are skipped, and the card itself disappears if all are empty. */
@Composable
private fun InfoCard(title: String, delayMs: Int, rows: List<Pair<String, String>>) {
    val shown = rows.filter { it.second.isNotBlank() }
    if (shown.isEmpty()) return
    Glass(Modifier.fillMaxWidth(), delayMs = delayMs) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionLabel(title)
            shown.forEach { (k, v) ->
                Column {
                    Text(k, style = MaterialTheme.typography.labelSmall, color = Ocean.Dim)
                    Text(v, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

// ---- The form, shared by first-run setup and editing ----------------------------------------------

@Composable
private fun ProfileForm(initial: Profile, submitLabel: String, onSubmit: (Profile) -> Unit, onCancel: (() -> Unit)?) {
    var p by remember { mutableStateOf(initial) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Glass(Modifier.fillMaxWidth(), delayMs = 0) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.section_private))
                Field(stringResource(R.string.f_name), p.name) { p = p.copy(name = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(stringResource(R.string.f_age), p.age, Modifier.weight(1f), KeyboardType.Number) { p = p.copy(age = it) }
                    Field(stringResource(R.string.f_blood), p.bloodGroup, Modifier.weight(1f)) { p = p.copy(bloodGroup = it) }
                }
                Field(stringResource(R.string.f_allergies), p.allergies) { p = p.copy(allergies = it) }
                Field(stringResource(R.string.f_conditions), p.conditions) { p = p.copy(conditions = it) }
                Field(stringResource(R.string.f_medications), p.medications) { p = p.copy(medications = it) }
            }
        }
        Glass(Modifier.fillMaxWidth(), delayMs = 80) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.section_household))
                Field(stringResource(R.string.f_address), p.address) { p = p.copy(address = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(stringResource(R.string.f_floor), p.floor, Modifier.weight(1f)) { p = p.copy(floor = it) }
                    Field(stringResource(R.string.f_landmark), p.landmark, Modifier.weight(1f)) { p = p.copy(landmark = it) }
                }
                Field(stringResource(R.string.f_box_id), p.boxId) { p = p.copy(boxId = it) }
                Text(stringResource(R.string.f_dependency), style = MaterialTheme.typography.labelLarge, color = Ocean.Dim)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DEPENDENCIES.forEach { d ->
                        FilterChip(selected = p.dependency == d, onClick = { p = p.copy(dependency = d) }, label = { Text(dependencyLabel(d)) })
                    }
                }
                SwitchRow(stringResource(R.string.f_can_walk), p.canWalk) { p = p.copy(canWalk = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(stringResource(R.string.f_backup), p.backupHours, Modifier.weight(1f), KeyboardType.Decimal) { p = p.copy(backupHours = it) }
                    Field(stringResource(R.string.f_dialysis_next), p.nextDialysisDue, Modifier.weight(1f)) { p = p.copy(nextDialysisDue = it) }
                }
                SwitchRow(stringResource(R.string.f_consent), p.consent) { p = p.copy(consent = it) }
            }
        }
        Glass(Modifier.fillMaxWidth(), delayMs = 160) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(stringResource(R.string.section_contacts))
                Field(stringResource(R.string.f_c1_name), p.contact1Name) { p = p.copy(contact1Name = it) }
                Field(stringResource(R.string.f_c1_phone), p.contact1Phone, keyboard = KeyboardType.Phone) { p = p.copy(contact1Phone = it) }
                Field(stringResource(R.string.f_c2_name), p.contact2Name) { p = p.copy(contact2Name = it) }
                Field(stringResource(R.string.f_c2_phone), p.contact2Phone, keyboard = KeyboardType.Phone) { p = p.copy(contact2Phone = it) }
            }
        }
        val ready = p.name.isNotBlank()
        if (!ready) Text(stringResource(R.string.onb_name_required), color = Ocean.Amber, style = MaterialTheme.typography.bodySmall)
        Button(onClick = { onSubmit(p.copy(name = p.name.trim())) }, Modifier.fillMaxWidth(), enabled = ready) { Text(submitLabel) }
        if (onCancel != null) OutlinedButton(onClick = onCancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
    )
}
