package com.vortex.lifeline.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vortex.lifeline.Fix
import com.vortex.lifeline.FixSource
import com.vortex.lifeline.MainViewModel
import com.vortex.lifeline.NearbyPlace
import com.vortex.lifeline.R
import com.vortex.lifeline.data.Hazard
import com.vortex.lifeline.data.PlaceType
import com.vortex.lifeline.util.Geo
import com.vortex.lifeline.util.Route
import com.vortex.lifeline.util.tr
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.drawable.Drawable
import com.vortex.lifeline.util.MapIcons
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import kotlin.math.floor
import kotlin.math.roundToInt

private const val BLUE_ME = 0xFF1976D2.toInt()

private val mapButton @Composable get() = ButtonDefaults.buttonColors(containerColor = Color(0xE60A2431), contentColor = Ocean.Green)

private fun hazardColor(kind: String): Int = when (kind.uppercase()) {
    "FLOOD" -> 0xFF1565C0
    "FIRE" -> 0xFFE65100
    "CYCLONE" -> 0xFF6A1B9A
    "ROAD_BLOCKED" -> 0xFFF9A825
    "POWER_OUTAGE" -> 0xFF455A64
    else -> 0xFFC62828
}.toInt()

@Composable
fun MapScreen(vm: MainViewModel, hasLocation: Boolean, requestPermissions: () -> Unit) {
    val ctx = LocalContext.current
    val fix by vm.fix.collectAsStateWithLifecycle()
    val nearby by vm.nearby.collectAsStateWithLifecycle()
    val types by vm.types.collectAsStateWithLifecycle()
    val radius by vm.radiusKm.collectAsStateWithLifecycle()
    val profile by vm.profile.collectAsStateWithLifecycle()
    val hazards by vm.hazards.collectAsStateWithLifecycle()
    val warnings by vm.warnings.collectAsStateWithLifecycle()
    val route by vm.route.collectAsStateWithLifecycle()
    val routing by vm.routing.collectAsStateWithLifecycle()

    var selected by remember { mutableStateOf<NearbyPlace?>(null) }
    var selectedHazard by remember { mutableStateOf<Hazard?>(null) }
    var map by remember { mutableStateOf<MapView?>(null) }
    var centeredOnLive by remember { mutableStateOf(false) }

    // Centre on the saved position straight away, then jump once to the first live GPS fix.
    LaunchedEffect(map, fix.source) {
        val m = map ?: return@LaunchedEffect
        if (fix.live && !centeredOnLive) {
            m.controller.setCenter(GeoPoint(fix.lat, fix.lon)); centeredOnLive = true
        } else if (!centeredOnLive) {
            m.controller.setCenter(GeoPoint(fix.lat, fix.lon))
        }
    }

    // Frame the whole route when one appears.
    LaunchedEffect(route, map) {
        val m = map ?: return@LaunchedEffect
        val pts = route?.points?.map { GeoPoint(it.lat, it.lon) } ?: return@LaunchedEffect
        if (pts.size >= 2) m.post { m.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts), true, 120) }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, map) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map?.onResume()
                Lifecycle.Event.ON_PAUSE -> map?.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PlaceType.entries.forEach { t ->
                FilterChip(
                    selected = t in types,
                    onClick = { vm.types.value = if (t in types) types - t else types + t },
                    label = { Text(placeTypeLabel(t)) },
                    leadingIcon = {
                        val icon = remember(t) { MapIcons.bitmap(ctx, t).asImageBitmap() }
                        Image(icon, null, Modifier.size(22.dp))
                    },
                )
            }
        }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.map_radius, radius.roundToInt()), style = MaterialTheme.typography.bodySmall)
            Slider(
                value = radius, onValueChange = { vm.radiusKm.value = it.roundToInt().toFloat() },
                valueRange = 1f..10f, steps = 8, modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    MapView(c).apply {
                        setTileSource(TileSourceFactory.MAPNIK)
                        setMultiTouchControls(true)
                        controller.setZoom(14.0)
                        map = this
                    }
                },
                update = { m ->
                    m.overlays.clear()
                    // Bottom to top: hazard zones, route, help locations, box, you.
                    hazards.forEach { h -> m.overlays.add(hazardZone(m, h) { selectedHazard = h; selected = null }) }
                    route?.let { r -> m.overlays.add(routeLine(m, r)) }
                    val bl = profile?.boxLat
                    val bo = profile?.boxLon
                    if (bl != null && bo != null) m.overlays.add(pin(m, bl, bo, m.context.tr(R.string.map_box_marker), MapIcons.box(m.context)))
                    nearby.forEach { n ->
                        m.overlays.add(pin(m, n.place.lat, n.place.lon, n.place.name, MapIcons.drawable(m.context, n.place.placeType)) { selected = n; selectedHazard = null })
                    }
                    m.overlays.add(pin(m, fix.lat, fix.lon, m.context.tr(R.string.map_you_marker), MapIcons.me(m.context)))
                    m.invalidate()
                },
            )

            Text(
                stringResource(R.string.osm_credit),
                Modifier.align(Alignment.TopEnd).background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 4.dp),
                fontSize = 10.sp, color = Color.Black,
            )

            Column(Modifier.align(Alignment.BottomCenter).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                WarningsCard(warnings)
                if (!hasLocation) {
                    Glass(Modifier.fillMaxWidth(), solid = true) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                stringResource(if (fix.source == FixSource.DEFAULT) R.string.map_perm_off_default else R.string.map_perm_off_saved),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Button(onClick = requestPermissions) { Text(stringResource(R.string.map_allow_loc)) }
                        }
                    }
                }
                selectedHazard?.let { HazardCard(it, onClose = { selectedHazard = null }) }
                selected?.let { n -> PlaceCard(ctx, n, routing, onRoute = { vm.showRoute(n) }) }
                route?.let { RouteCard(it, onHide = vm::clearRoute) }
                BoxCard(fix, profile?.boxLat, profile?.boxLon, onSetHere = vm::setBoxHere)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            // Without location permission the phone's own permission prompt appears first.
                            if (!hasLocation) requestPermissions() else map?.controller?.animateTo(GeoPoint(fix.lat, fix.lon))
                        },
                        colors = mapButton,
                    ) { Text(stringResource(R.string.btn_my_location)) }
                    Button(onClick = { map?.let { saveAreaOffline(ctx, it) } }, colors = mapButton) { Text(stringResource(R.string.btn_save_area)) }
                }
            }
        }
    }
}

@Composable
private fun BoxCard(fix: Fix, boxLat: Double?, boxLon: Double?, onSetHere: () -> Unit) {
    Glass(Modifier.fillMaxWidth(), solid = true) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val gps = when (fix.source) {
                FixSource.LIVE -> fix.accuracy?.let { stringResource(R.string.gps_live_acc, it.roundToInt()) } ?: stringResource(R.string.gps_live)
                FixSource.SAVED -> stringResource(R.string.gps_saved)
                FixSource.DEFAULT -> stringResource(R.string.gps_none)
            }
            Text(gps, style = MaterialTheme.typography.labelSmall)
            if (boxLat != null && boxLon != null) {
                val km = Geo.distanceKm(fix.lat, fix.lon, boxLat, boxLon)
                val dir = Geo.compass(Geo.bearing(fix.lat, fix.lon, boxLat, boxLon))
                Text(
                    if (km < 0.05) stringResource(R.string.box_at_home) else stringResource(R.string.box_distance, Geo.format(km), dir),
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Text(stringResource(R.string.box_unset), fontWeight = FontWeight.SemiBold)
                Button(onClick = onSetHere, enabled = fix.live) { Text(stringResource(R.string.box_set_here)) }
            }
        }
    }
}

@Composable
private fun PlaceCard(ctx: Context, n: NearbyPlace, routing: Boolean, onRoute: () -> Unit) {
    Glass(Modifier.fillMaxWidth(), solid = true) {
        Column(Modifier.padding(12.dp)) {
            Text(n.place.name, fontWeight = FontWeight.SemiBold)
            Text("${placeTypeLabel(n.place.placeType)} · ${Geo.format(n.distanceKm)} ${Geo.compass(n.bearing)}", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (n.place.phone.isNotBlank()) Button(onClick = { placeCall(ctx, n.place.phone) }) { Text(stringResource(R.string.call)) }
                Button(onClick = onRoute, enabled = !routing) { Text(stringResource(if (routing) R.string.route_loading else R.string.btn_route)) }
                OutlinedButton(onClick = { navigateTo(ctx, n) }) { Text(stringResource(R.string.btn_navigate)) }
            }
        }
    }
}

@Composable
private fun RouteCard(r: Route, onHide: () -> Unit) {
    Glass(Modifier.fillMaxWidth(), solid = true) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.route_info, r.destName, Geo.format(r.distanceM / 1000), durationText((r.durationS * 1000).toLong())) +
                    if (r.fromCache) " " + stringResource(R.string.route_saved_copy) else "",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = onHide) { Text(stringResource(R.string.route_hide)) }
        }
    }
}

@Composable
private fun HazardCard(h: Hazard, onClose: () -> Unit) {
    Glass(Modifier.fillMaxWidth(), solid = true) {
        Column(Modifier.padding(12.dp)) {
            Text("${hazardLabel(h.kind)}: ${h.title}", fontWeight = FontWeight.SemiBold)
            if (h.note.isNotBlank()) Text(h.note, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        }
    }
}

private fun navigateTo(ctx: Context, n: NearbyPlace) {
    val uri = Uri.parse("geo:${n.place.lat},${n.place.lon}?q=${n.place.lat},${n.place.lon}(${Uri.encode(n.place.name)})")
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Toast.makeText(ctx, ctx.tr(R.string.no_maps_app), Toast.LENGTH_SHORT).show() }
}

/** A marker with one of the icons drawn in MapIcons (hospital, medical, fire, NGO, shop, box, you). */
private fun pin(
    m: MapView, lat: Double, lon: Double, title: String, icon: Drawable,
    onClick: (() -> Unit)? = null,
): Marker = Marker(m).apply {
    position = GeoPoint(lat, lon)
    this.title = title
    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
    this.icon = icon
    if (onClick != null) setOnMarkerClickListener { _, _ -> onClick(); true }
}

/** Translucent circle for a responder-published hazard. */
private fun hazardZone(m: MapView, h: Hazard, onClick: () -> Unit): Polygon = Polygon(m).apply {
    val color = hazardColor(h.kind)
    setPoints(Polygon.pointsAsCircle(GeoPoint(h.lat, h.lon), h.radiusM.toDouble()))
    fillPaint.color = (color and 0x00FFFFFF) or 0x33000000
    outlinePaint.color = color
    outlinePaint.strokeWidth = 4f
    title = h.title
    infoWindow = null
    setOnClickListener { _, _, _ -> onClick(); true }
}

private fun routeLine(m: MapView, r: Route): Polyline = Polyline(m).apply {
    setPoints(r.points.map { GeoPoint(it.lat, it.lon) })
    outlinePaint.color = BLUE_ME
    outlinePaint.strokeWidth = 12f
}

/**
 * Caches the tiles in view (plus two deeper zoom levels) into osmdroid's on-device cache.
 * OpenStreetMap's tile servers are for light use only, so for a whole city bundle your own
 * MBTiles or tile server instead of using this button.
 */
private fun saveAreaOffline(ctx: Context, m: MapView) {
    val zoom = floor(m.zoomLevelDouble).toInt()
    val manager = CacheManager(m)
    val zMax = (zoom + 2).coerceAtMost(16)
    val tiles = manager.possibleTilesInArea(m.boundingBox, zoom, zMax)
    if (tiles > 2000) {
        Toast.makeText(ctx, ctx.tr(R.string.area_too_large, tiles), Toast.LENGTH_LONG).show()
        return
    }
    Toast.makeText(ctx, ctx.tr(R.string.area_saving, tiles), Toast.LENGTH_SHORT).show()
    manager.downloadAreaAsync(ctx, m.boundingBox, zoom, zMax, object : CacheManager.CacheManagerCallback {
        override fun onTaskComplete() { Toast.makeText(ctx, ctx.tr(R.string.area_saved), Toast.LENGTH_SHORT).show() }
        override fun onTaskFailed(errors: Int) { Toast.makeText(ctx, ctx.tr(R.string.area_failed, errors), Toast.LENGTH_LONG).show() }
        override fun updateProgress(progress: Int, currentZoomLevel: Int, zoomMin: Int, zoomMax: Int) {}
        override fun downloadStarted() {}
        override fun setPossibleTilesInArea(total: Int) {}
    })
}
