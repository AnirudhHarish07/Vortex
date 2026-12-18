package com.vortex.lifeline.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.data.Profile
import com.vortex.lifeline.util.LocaleHelper
import java.util.Locale

/** Plain English text for paramedics and for the QR code, whatever language the app is in. */
private fun summary(p: Profile): String = buildString {
    appendLine("MEDICAL ID")
    fun line(label: String, value: String) { if (value.isNotBlank()) appendLine("$label: ${value.trim()}") }
    line("Name", p.name); line("Age", p.age); line("Blood group", p.bloodGroup)
    line("Allergies", p.allergies); line("Conditions", p.conditions); line("Medications", p.medications)
    if (p.dependency != "UNKNOWN") line("Dependency", p.dependency.lowercase())
    line("Address", listOf(p.address, p.floor, p.landmark).filter { it.isNotBlank() }.joinToString(", "))
    line("Contact 1", "${p.contact1Name} ${p.contact1Phone}"); line("Contact 2", "${p.contact2Name} ${p.contact2Phone}")
    line("LifeLine box", p.boxId)
}.trim()

private fun qrBitmap(text: String, size: Int = 640): Bitmap? = try {
    val m = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 1),
    )
    val pixels = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
} catch (_: Exception) {
    null // too much text for one QR code
}

/** Read-aloud in the app's language when the phone has a voice for it, otherwise English. */
private class Speaker(ctx: Context) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(ctx, this)
    private val tag = LocaleHelper.tag(ctx)
    private var ready = false

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready && tts.setLanguage(Locale.forLanguageTag(tag)) < TextToSpeech.LANG_AVAILABLE) tts.setLanguage(Locale.ENGLISH)
    }

    fun speak(text: String) { if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "medical-id") }
    fun shutdown() { tts.stop(); tts.shutdown() }
}

@Composable
fun MedicalIdScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val saved by vm.profile.collectAsStateWithLifecycle()
    val p = saved ?: Profile()
    val speaker = remember { Speaker(ctx) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }

    val text = remember(p) { summary(p) }
    val qr = remember(text) { qrBitmap(text) }
    val empty = p.name.isBlank() && p.bloodGroup.isBlank() && p.conditions.isBlank() && p.allergies.isBlank()

    // Spoken in the app's language, using the same field labels as the Me tab.
    val labels = mapOf(
        "name" to stringResource(R.string.f_name), "age" to stringResource(R.string.f_age),
        "blood" to stringResource(R.string.f_blood), "allergies" to stringResource(R.string.f_allergies),
        "conditions" to stringResource(R.string.f_conditions), "meds" to stringResource(R.string.f_medications),
    )
    val title = stringResource(R.string.mid_title)

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            ScreenTitle(title)
        }
        Text(stringResource(R.string.mid_hint), style = MaterialTheme.typography.bodySmall)
        if (empty) Text(stringResource(R.string.mid_empty), color = MaterialTheme.colorScheme.error)

        if (p.bloodGroup.isNotBlank()) {
            Glass(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFC62828))) {
                Column(Modifier.padding(12.dp)) {
                    Text(labels.getValue("blood"), color = Color.White, style = MaterialTheme.typography.labelMedium)
                    Text(p.bloodGroup, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Glass(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                IdLine(labels.getValue("name"), p.name)
                IdLine(labels.getValue("age"), p.age)
                IdLine(labels.getValue("allergies"), p.allergies)
                IdLine(labels.getValue("conditions"), p.conditions)
                IdLine(labels.getValue("meds"), p.medications)
                IdLine(stringResource(R.string.f_address), listOf(p.address, p.floor, p.landmark).filter { it.isNotBlank() }.joinToString(", "))
            }
        }

        Text(stringResource(R.string.section_contacts), fontWeight = FontWeight.SemiBold)
        listOf(p.contact1Name to p.contact1Phone, p.contact2Name to p.contact2Phone)
            .filter { it.second.isNotBlank() }
            .forEach { (name, phone) ->
                Glass(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name.ifBlank { phone }, fontWeight = FontWeight.SemiBold)
                            if (name.isNotBlank()) Text(phone, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick = { placeCall(ctx, phone) }) { Text(stringResource(R.string.call)) }
                    }
                }
            }

        qr?.let {
            Image(
                it.asImageBitmap(), stringResource(R.string.mid_qr_desc),
                Modifier.size(240.dp).align(Alignment.CenterHorizontally),
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val spoken = buildString {
                    append(title).append(". ")
                    listOf("name" to p.name, "age" to p.age, "blood" to p.bloodGroup, "allergies" to p.allergies,
                        "conditions" to p.conditions, "meds" to p.medications)
                        .filter { it.second.isNotBlank() }
                        .forEach { append(labels.getValue(it.first)).append(": ").append(it.second).append(". ") }
                }
                speaker.speak(spoken)
            }) { Text(stringResource(R.string.mid_read)) }
            OutlinedButton(onClick = {
                ctx.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                        null,
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }) { Text(stringResource(R.string.mid_share)) }
        }
    }
}

@Composable
private fun IdLine(label: String, value: String) {
    if (value.isBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
