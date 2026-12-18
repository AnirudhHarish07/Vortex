package com.vortex.lifeline.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalContentColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ---- Background ---------------------------------------------------------------------------------

private class Particle(val x: Float, val y: Float, val r: Float, val speed: Float, val phase: Float)

/** Ocean gradient with slowly drifting light and floating specks, behind every screen. */
@Composable
fun OceanBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val particles = remember {
        val rnd = Random(7)
        List(42) { Particle(rnd.nextFloat(), rnd.nextFloat(), 1f + rnd.nextFloat() * 2.2f, 0.4f + rnd.nextFloat(), rnd.nextFloat()) }
    }
    val t = rememberInfiniteTransition(label = "ocean")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(70_000, easing = LinearEasing)), label = "drift")
    val glow by t.animateFloat(0f, 1f, infiniteRepeatable(tween(9_000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(
            modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Ocean.Deep, Ocean.Mid, Ocean.Teal)))
                .drawBehind {
                    // Soft light that breathes in the lower half.
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Ocean.Cyan.copy(alpha = 0.10f + 0.06f * glow), Color.Transparent),
                            center = Offset(size.width * (0.25f + 0.5f * glow), size.height * 0.78f),
                            radius = size.width * 0.9f,
                        ),
                        radius = size.width * 0.9f,
                        center = Offset(size.width * (0.25f + 0.5f * glow), size.height * 0.78f),
                    )
                    particles.forEach { p ->
                        val y = ((p.y - drift * p.speed * 3f) % 1f + 1f) % 1f
                        val twinkle = 0.35f + 0.35f * sin((drift * 40f * p.speed + p.phase * 6.28f))
                        drawCircle(Color.White.copy(alpha = twinkle.coerceIn(0.1f, 0.7f)), p.r.dp.toPx(), Offset(p.x * size.width, y * size.height))
                    }
                },
            content = content,
        )
    }
}

// ---- Entrance animation + glass card ------------------------------------------------------------

/** Fades and slides the element up once, the first time it appears. */
fun Modifier.appear(delayMs: Int = 0): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, tween(480, easing = FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 48f
    }
}

/** Frosted-glass card: translucent fill, thin light edge, rounded corners, fades up on entry. */
@Composable
fun Glass(
    modifier: Modifier = Modifier,
    colors: CardColors? = null,
    delayMs: Int = 0,
    solid: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    // solid: nearly opaque, for cards that float over the map where translucency would hurt readability.
    val fill = if (solid) Color(0xF00A2431) else Ocean.GlassFill
    Card(
        modifier.appear(delayMs),
        shape = RoundedCornerShape(24.dp),
        colors = colors ?: CardDefaults.cardColors(containerColor = fill, contentColor = Color.White),
        border = BorderStroke(1.dp, if (colors == null) Ocean.GlassEdge else Color.Transparent),
        content = content,
    )
}

@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier,
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier,
        style = MaterialTheme.typography.labelMedium, color = Ocean.Dim, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp,
    )
}

// ---- Pulsing dot, status pill -------------------------------------------------------------------

@Composable
fun PulseDot(color: Color, size: Dp = 8.dp) {
    val t = rememberInfiniteTransition(label = "dot")
    val s by t.animateFloat(0.6f, 1.6f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "s")
    Box(Modifier.size(size * 2), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).graphicsLayer { scaleX = s; scaleY = s; alpha = 2f - s }.background(color.copy(alpha = 0.5f), CircleShape))
        Box(Modifier.size(size).background(color, CircleShape))
    }
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    val c by animateColorAsState(color, tween(500), label = "pill")
    Row(
        modifier
            .background(c.copy(alpha = 0.16f), RoundedCornerShape(50))
            .border(1.5.dp, c.copy(alpha = 0.7f), RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        PulseDot(c)
        Text(text, Modifier.padding(start = 6.dp), color = c, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, letterSpacing = 0.8.sp)
    }
}

// ---- Gauge, number, compass ---------------------------------------------------------------------

/** 270-degree arc that sweeps to its value. */
@Composable
fun ArcGauge(progress: Float, color: Color, modifier: Modifier = Modifier, center: @Composable BoxScope.() -> Unit) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(1300, easing = FastOutSlowInEasing), label = "gauge")
    val c by animateColorAsState(color, tween(500), label = "gaugeColor")
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val sw = 13.dp.toPx()
            val tl = Offset(sw / 2, sw / 2)
            val sz = Size(size.width - sw, size.height - sw)
            drawArc(Color.White.copy(alpha = 0.12f), 135f, 270f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            if (p > 0.001f) drawArc(c, 135f, 270f * p, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        }
        center()
    }
}

/** Number that counts up/down to its value. A null value shows "--". */
@Composable
fun CountText(value: Float?, decimals: Int, modifier: Modifier = Modifier, size: Int = 38, color: Color = Color.White) {
    val v by animateFloatAsState(value ?: 0f, tween(1100, easing = FastOutSlowInEasing), label = "count")
    Text(
        if (value == null) "--" else "%.${decimals}f".format(v),
        modifier, color = color, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
    )
}

/** Compass whose needle swings to the given bearing (degrees from north). Null shows no needle. */
@Composable
fun CompassDial(bearing: Float?, modifier: Modifier = Modifier) {
    val angle by animateFloatAsState(bearing ?: 0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "needle")
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val r = size.minDimension / 2
            drawCircle(Color.White.copy(alpha = 0.14f), r, style = Stroke(2.dp.toPx()))
            for (i in 0 until 24) {
                val a = i * 15f * (PI / 180).toFloat()
                val len = if (i % 6 == 0) 10.dp.toPx() else 5.dp.toPx()
                drawLine(
                    Color.White.copy(alpha = 0.35f),
                    Offset(center.x + (r - len) * sin(a), center.y - (r - len) * cos(a)),
                    Offset(center.x + r * sin(a), center.y - r * cos(a)),
                    strokeWidth = 1.5.dp.toPx(),
                )
            }
            if (bearing != null) rotate(angle, center) {
                val needle = Path().apply {
                    moveTo(center.x, center.y - r * 0.68f)
                    lineTo(center.x - 9.dp.toPx(), center.y)
                    lineTo(center.x + 9.dp.toPx(), center.y)
                    close()
                }
                drawPath(needle, Ocean.Green)
                val tail = Path().apply {
                    moveTo(center.x, center.y + r * 0.42f)
                    lineTo(center.x - 9.dp.toPx(), center.y)
                    lineTo(center.x + 9.dp.toPx(), center.y)
                    close()
                }
                drawPath(tail, Color.White.copy(alpha = 0.3f))
            }
            drawCircle(Color.White.copy(alpha = 0.9f), 4.dp.toPx())
        }
        val tick = Modifier.padding(5.dp)
        Text("N", tick.align(Alignment.TopCenter), fontSize = 10.sp, color = Ocean.Dim)
        Text("S", tick.align(Alignment.BottomCenter), fontSize = 10.sp, color = Ocean.Dim)
        Text("W", tick.align(Alignment.CenterStart), fontSize = 10.sp, color = Ocean.Dim)
        Text("E", tick.align(Alignment.CenterEnd), fontSize = 10.sp, color = Ocean.Dim)
    }
}

/** Small glass tile with an icon, a caps label and a value that cross-fades when it changes. */
@Composable
fun StatTile(icon: ImageVector, label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.White, delayMs: Int = 0) {
    Glass(modifier, delayMs = delayMs) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, Modifier.size(16.dp), tint = Ocean.Green)
                SectionLabel(label)
            }
            AnimatedContent(
                value,
                transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
                label = "tile",
            ) { v ->
                Text(v, color = valueColor, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

// ---- Bottom pill navigation ---------------------------------------------------------------------

data class NavItem(val route: String, val label: String, val icon: ImageVector)

@Composable
fun PillNav(items: List<NavItem>, selected: String?, onSelect: (String) -> Unit) {
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .fillMaxWidth()
            .background(Color(0xE6061520), RoundedCornerShape(32.dp))
            .border(1.dp, Ocean.GlassEdge, RoundedCornerShape(32.dp))
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        items.forEach { item ->
            val on = item.route == selected
            val pillWidth by animateDpAsState(if (on) 64.dp else 36.dp, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow), label = "w")
            val pillColor by animateColorAsState(if (on) Ocean.Green.copy(alpha = 0.22f) else Color.Transparent, tween(300), label = "bg")
            val tint by animateColorAsState(if (on) Ocean.Green else Ocean.Dim, tween(300), label = "tint")
            val lift by animateFloatAsState(if (on) 1.12f else 1f, spring(dampingRatio = 0.5f), label = "lift")
            Column(
                Modifier
                    .weight(1f)
                    .clickable(remember { MutableInteractionSource() }, null) { onSelect(item.route) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.width(pillWidth).height(32.dp).background(pillColor, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(item.icon, item.label, Modifier.size(22.dp).graphicsLayer { scaleX = lift; scaleY = lift }, tint = tint)
                }
                Text(item.label, color = tint, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

// ---- Hold-to-send SOS ---------------------------------------------------------------------------

/**
 * Press and hold for about a second to fire. A ring fills while holding; letting go early cancels
 * and only shows the hint, so it cannot be set off by accident.
 */
@Composable
fun SosButton(size: Dp, onTapHint: () -> Unit, onSend: () -> Unit, modifier: Modifier = Modifier, pulsing: Boolean = true, textSize: Int = 22) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val t = rememberInfiniteTransition(label = "sos")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1900, easing = LinearEasing)), label = "pulse")
    val press by animateFloatAsState(if (progress.value > 0f) 0.93f else 1f, spring(dampingRatio = 0.5f), label = "press")

    Box(
        modifier
            .size(size)
            .graphicsLayer { scaleX = press; scaleY = press }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    var fired = false
                    val job = scope.launch {
                        progress.animateTo(1f, tween(1100, easing = LinearEasing))
                        fired = true
                        onSend()
                        progress.snapTo(0f)
                    }
                    tryAwaitRelease()
                    if (!fired) {
                        job.cancel()
                        scope.launch { progress.animateTo(0f, tween(250)) }
                        onTapHint()
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            if (pulsing) {
                val a = (1f - pulse) * 0.35f
                drawCircle(Ocean.Red.copy(alpha = a), r * (0.82f + 0.18f * pulse * 1.0f + 0.0f), style = Stroke(3.dp.toPx()))
                val p2 = (pulse + 0.5f) % 1f
                drawCircle(Ocean.Red.copy(alpha = (1f - p2) * 0.25f), r * (0.82f + 0.18f * p2), style = Stroke(2.dp.toPx()))
            }
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFF6E6E), Color(0xFFD32F2F)), center, r * 0.8f), r * 0.76f)
            if (progress.value > 0f) drawArc(
                Color.White, -90f, 360f * progress.value, false,
                Offset(center.x - r * 0.88f, center.y - r * 0.88f), Size(r * 1.76f, r * 1.76f),
                style = Stroke(5.dp.toPx(), cap = StrokeCap.Round),
            )
        }
        Text("SOS", color = Color.White, fontWeight = FontWeight.Black, fontSize = textSize.sp, letterSpacing = 1.sp)
    }
}
