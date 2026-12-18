package com.vortex.lifeline.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.R
import com.vortex.lifeline.util.tr
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.util.Signal
import kotlinx.coroutines.delay

private const val HOME = "home"
private const val MAP = "map"
private const val EMERGENCY = "emergency"
private const val ME = "me"
private const val MEDICAL_ID = "medid"

private val PERMISSIONS = buildList {
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    add(Manifest.permission.READ_PHONE_STATE)
    add(Manifest.permission.CALL_PHONE)
    add(Manifest.permission.SEND_SMS)
    if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_CONNECT); add(Manifest.permission.BLUETOOTH_SCAN) }
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

/** What the "Sync with box" button needs: nearby-devices on Android 12+, location (for scanning) before that. */
private val BT_PERMISSIONS = if (Build.VERSION.SDK_INT >= 31)
    arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

fun hasPermission(ctx: Context, permission: String) =
    ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

/** Places a call straight away when allowed, otherwise opens the dialer with the number filled in. */
fun placeCall(ctx: Context, number: String) {
    val action = if (hasPermission(ctx, Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
    runCatching { ctx.startActivity(Intent(action, Uri.parse("tel:$number")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(ctx, ctx.tr(R.string.no_phone_app), Toast.LENGTH_SHORT).show() }
}

private fun NavHostController.goTab(route: String) = navigate(route) {
    popUpTo(HOME) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun LifeLineApp(vm: MainViewModel) {
    val ctx = LocalContext.current
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    var hasLocation by remember { mutableStateOf(hasPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) }
    var confirmSos by remember { mutableStateOf(false) }
    var splash by remember { mutableStateOf(true) }
    val needsSetup by vm.needsOnboarding.collectAsStateWithLifecycle()

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasLocation = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        vm.refreshBox()
    }
    val requestPermissions = { launcher.launch(PERMISSIONS) }

    // "Sync with box": ask for the Bluetooth permissions, ask to switch Bluetooth on, then pair and connect.
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.refreshBox(); vm.syncBox()
    }
    val startSync = {
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter != null && !adapter.isEnabled && BT_PERMISSIONS.all { hasPermission(ctx, it) }) {
            enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } else vm.syncBox()
    }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        hasLocation = hasPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        vm.refreshBox(); startSync()
    }
    val syncBox = { if (BT_PERMISSIONS.all { hasPermission(ctx, it) }) startSync() else btLauncher.launch(BT_PERMISSIONS) }

    LaunchedEffect(Unit) {
        if (!hasLocation) requestPermissions()
        delay(1500)
        splash = false
    }
    LaunchedEffect(hasLocation) { if (hasLocation) vm.startLocation() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { vm.shake.collect { confirmSos = true } }

    val sendSos = { buzz(ctx); vm.sendSos() }
    val sosHint = { Toast.makeText(ctx, ctx.tr(R.string.sos_hint), Toast.LENGTH_SHORT).show() }

    OceanBackground {
        AnimatedContent(
            targetState = needsSetup,
            transitionSpec = { (fadeIn(tween(500)) + scaleIn(tween(500), 0.96f)) togetherWith fadeOut(tween(250)) },
            label = "root",
        ) { setup ->
            when (setup) {
                null -> Box(Modifier.fillMaxSize())
                true -> OnboardingScreen(vm)
                false -> {
                    val route = nav.currentBackStackEntryAsState().value?.destination?.route
                    val signal by vm.signal.collectAsStateWithLifecycle()
                    val profile by vm.profile.collectAsStateWithLifecycle()
                    Column(Modifier.fillMaxSize()) {
                        TopBar(profile?.name.orEmpty(), signal, onSos = sendSos, onHint = sosHint)
                        Box(Modifier.weight(1f)) {
                            NavHost(
                                nav, startDestination = HOME,
                                enterTransition = { fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 24 } },
                                exitTransition = { fadeOut(tween(160)) },
                                popEnterTransition = { fadeIn(tween(320)) },
                                popExitTransition = { fadeOut(tween(160)) },
                            ) {
                                composable(HOME) { HomeScreen(vm, onSyncBox = syncBox, onOpenMedicalId = { nav.navigate(MEDICAL_ID) }, onOpenEmergency = { nav.goTab(EMERGENCY) }, onSos = sendSos, onHint = sosHint) }
                                composable(MAP) { MapScreen(vm, hasLocation, requestPermissions) }
                                composable(EMERGENCY) { EmergencyScreen(vm, onSyncBox = syncBox) }
                                composable(ME) { ProfileScreen(vm, onOpenMedicalId = { nav.navigate(MEDICAL_ID) }) }
                                composable(MEDICAL_ID) { MedicalIdScreen(vm, onBack = { nav.popBackStack() }) }
                            }
                        }
                        PillNav(
                            listOf(
                                NavItem(HOME, stringResource(R.string.nav_home), Icons.Filled.Dashboard),
                                NavItem(MAP, stringResource(R.string.nav_map), Icons.Filled.Map),
                                NavItem(EMERGENCY, stringResource(R.string.nav_emergency), Icons.Filled.Call),
                                NavItem(ME, stringResource(R.string.nav_me), Icons.Filled.Person),
                            ),
                            selected = if (route == MEDICAL_ID) ME else route,
                            onSelect = { nav.goTab(it) },
                        )
                    }
                }
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 100.dp))

        AnimatedVisibility(splash, exit = fadeOut(tween(600)) + scaleOut(tween(600), targetScale = 1.08f)) { Splash() }
    }

    if (confirmSos) {
        AlertDialog(
            onDismissRequest = { confirmSos = false },
            title = { Text(stringResource(R.string.shake_title)) },
            text = { Text(stringResource(R.string.shake_text)) },
            confirmButton = { TextButton(onClick = { confirmSos = false; vm.sendSos() }) { Text(stringResource(R.string.shake_send)) } },
            dismissButton = { TextButton(onClick = { confirmSos = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Avatar, app name, live cell-signal chip and a small hold-to-send SOS. */
@Composable
private fun TopBar(name: String, signal: Signal, onSos: () -> Unit, onHint: () -> Unit) {
    val (chipText, chipColor) = when (signal) {
        Signal.AVAILABLE -> R.string.chip_ok to Ocean.Green
        Signal.EMERGENCY_ONLY -> R.string.chip_emergency to Ocean.Amber
        Signal.NONE -> R.string.chip_none to Ocean.Red
        Signal.UNKNOWN -> R.string.chip_checking to Ocean.Dim
    }
    val color by animateColorAsState(chipColor, tween(400), label = "chip")
    Row(
        Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, 38.dp)
        Text("LifeLine", Modifier.padding(start = 10.dp), fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.background(color.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PulseDot(color, 4.dp)
            Text(stringResource(chipText), Modifier.padding(start = 2.dp), color = color, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp)
        }
        SosButton(46.dp, onTapHint = onHint, onSend = onSos, Modifier.padding(start = 8.dp), pulsing = false, textSize = 11)
    }
}

@Composable
fun Avatar(name: String, size: Dp) {
    Box(
        Modifier.size(size).background(Brush.linearGradient(listOf(Ocean.Green, Ocean.Cyan)), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().firstOrNull()?.uppercase() ?: "L",
            color = Color(0xFF002111), fontWeight = FontWeight.Black, fontSize = (size.value * 0.45f).sp,
        )
    }
}

/** Launch screen: the shield pops in over the gradient, then everything fades away. */
@Composable
private fun Splash() {
    val scale = remember { Animatable(0.5f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessLow)) }
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ocean.Deep, Ocean.Teal))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(120.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
                    .background(Brush.linearGradient(listOf(Ocean.Teal, Ocean.Mid)), RoundedCornerShape(32.dp))
                    .border(1.dp, Ocean.GlassEdge, RoundedCornerShape(32.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.HealthAndSafety, null, Modifier.size(70.dp), tint = Ocean.Green) }
            Text("LifeLine", Modifier.padding(top = 18.dp), fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }
    }
}

@Suppress("DEPRECATION")
fun buzz(ctx: Context) {
    val v = ctx.getSystemService(Vibrator::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
    else v.vibrate(300)
}
