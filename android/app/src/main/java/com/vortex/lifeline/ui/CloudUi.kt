package com.vortex.lifeline.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.LoginStep
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import java.text.DateFormat
import java.util.Date

/** Cloud sync status and request history, shown on the Me tab. */
@Composable
fun CloudCard(vm: MainViewModel) {
    val cloud by vm.cloud.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    var showSignIn by remember { mutableStateOf(false) }

    Glass(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.cloud_title), fontWeight = FontWeight.SemiBold)
            if (cloud.signedIn) {
                val last = if (cloud.lastSync == 0L) stringResource(R.string.cloud_never)
                else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(cloud.lastSync))
                Text(stringResource(R.string.cloud_signed_as, cloud.boxId, last), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.syncNow() }, enabled = !cloud.syncing) {
                        Text(stringResource(if (cloud.syncing) R.string.cloud_syncing else R.string.cloud_sync_now))
                    }
                    OutlinedButton(onClick = vm::signOut) { Text(stringResource(R.string.cloud_sign_out)) }
                }
            } else {
                Text(stringResource(R.string.cloud_intro), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { showSignIn = true }) { Text(stringResource(R.string.cloud_sign_in)) }
            }
            cloud.error?.let {
                if (cloud.step == LoginStep.IDLE && !showSignIn) Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            if (alerts.isNotEmpty()) {
                Text(stringResource(R.string.cloud_my_requests), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                alerts.take(5).forEach { a ->
                    Text(
                        "${eventLabel(a.event)} · ${statusLabel(a.status, a.withdrawn)}" +
                            (if (a.assignments.isNotBlank()) " · ${a.assignments}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(stringResource(R.string.cloud_status_note), style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    if (showSignIn || cloud.step != LoginStep.IDLE) {
        SignInDialog(vm, cloud.baseUrl, cloud.boxId, cloud.step, cloud.error, onDismiss = { showSignIn = false })
    }
    LaunchedEffect(cloud.signedIn, cloud.step) {
        if (cloud.signedIn && cloud.step == LoginStep.IDLE) showSignIn = false
    }
}

@Composable
private fun SignInDialog(
    vm: MainViewModel, baseUrl: String, boxId: String, step: LoginStep, error: String?, onDismiss: () -> Unit,
) {
    var server by remember { mutableStateOf(baseUrl) }
    var box by remember { mutableStateOf(boxId) }
    var password by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    val choosing = step == LoginStep.NEW_PASSWORD

    AlertDialog(
        onDismissRequest = { if (choosing) vm.cancelSignIn(); onDismiss() },
        title = { Text(stringResource(if (choosing) R.string.cloud_choose_pw else R.string.cloud_sign_in)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (choosing) {
                    Text(stringResource(R.string.cloud_temp_pw_note), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        newPassword, { newPassword = it }, label = { Text(stringResource(R.string.cloud_new_pw)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                } else {
                    OutlinedTextField(
                        server, { server = it }, label = { Text(stringResource(R.string.cloud_server)) }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    )
                    OutlinedTextField(box, { box = it }, label = { Text(stringResource(R.string.cloud_box_id)) }, singleLine = true)
                    OutlinedTextField(
                        password, { password = it }, label = { Text(stringResource(R.string.cloud_password)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                    Text(stringResource(R.string.cloud_server_hint), style = MaterialTheme.typography.labelSmall)
                }
                if (step == LoginStep.BUSY) Text(stringResource(R.string.cloud_contacting), style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = step != LoginStep.BUSY,
                onClick = { if (choosing) vm.setNewPassword(newPassword) else vm.signIn(server, box, password) },
            ) { Text(stringResource(if (choosing) R.string.cloud_save_pw else R.string.cloud_sign_in)) }
        },
        dismissButton = {
            TextButton(onClick = { if (choosing) vm.cancelSignIn(); onDismiss() }) { Text(stringResource(R.string.cancel)) }
        },
    )
}
