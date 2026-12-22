package com.example.obd2

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs

data class Tile(val label: String, val value: String, val level: Int)
data class Alert(val text: String, val level: Int)

private val ColorWarn = Color(0xFF8A6100)
private val ColorDanger = Color(0xFF8C1D18)

fun fmt(v: Double?, unit: String, digits: Int = 0): String =
    if (v == null) "--" else String.format(Locale.getDefault(), "%.${digits}f %s", v, unit).trim()

fun hms(sec: Double): String {
    val s = sec.toInt()
    return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

/** Monta os cartões do painel e calcula o nível de alerta (0 normal, 1 atenção, 2 crítico). */
fun buildTiles(l: Live, lh: Double?, inst: Double?, avg: Double?): List<Tile> {
    val running = (l.rpm ?: 0) >= 500
    val ect = l.ect
    val tempLevel = when {
        ect == null -> 0
        ect >= 108 -> 2
        ect >= 100 -> 1
        else -> 0
    }
    val v = l.volt
    val voltLevel = when {
        v == null -> 0
        running -> if (v < 12.0 || v > 15.0) 2 else if (v < 13.0) 1 else 0
        else -> if (v < 11.8) 1 else 0
    }
    val fl = l.fuelLevel
    val fuelLevel: Int = when {
        fl == null -> 0
        fl < 10 -> 2
        fl < 15 -> 1
        else -> 0
    }
    val trim = l.ltft
    val trimLevel: Int = when {
        trim == null -> 0
        abs(trim) >= 20 -> 2
        abs(trim) >= 10 -> 1
        else -> 0
    }
    return listOf(
        Tile("Temp. motor", fmt(ect?.toDouble(), "°C"), tempLevel),
        Tile("Bateria", fmt(v, "V", 1), voltLevel),
        Tile("Tanque", fmt(l.fuelLevel, "%"), fuelLevel),
        Tile("Etanol", fmt(l.ethanol, "%"), 0),
        Tile("Consumo médio", fmt(avg, "km/L", 1), 0),
        Tile("Consumo agora", fmt(lh, "L/h", 1), 0),
        Tile("Instantâneo", fmt(inst, "km/L", 1), 0),
        Tile("Correção LT", fmt(l.ltft, "%", 1), trimLevel)
    )
}

private val alertText = mapOf(
    "Temp. motor" to "Temperatura do motor alta",
    "Bateria" to "Tensão da bateria fora do normal",
    "Tanque" to "Combustível baixo",
    "Correção LT" to "Correção de combustível alta, verifique a mistura"
)

fun buildAlerts(tiles: List<Tile>): List<Alert> =
    tiles.filter { it.level > 0 && alertText.containsKey(it.label) }
        .map { Alert(alertText.getValue(it.label), it.level) }

@Composable
fun Item(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label)
        Text(value, fontSize = 18.sp)
    }
    HorizontalDivider()
}

@Composable
fun ArcGauge(value: Float?, max: Float, text: String, unit: String, color: Color, diameter: Dp) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val frac by animateFloatAsState(((value ?: 0f) / max).coerceIn(0f, 1f), label = "gauge")
    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val arc = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(stroke / 2, stroke / 2)
            drawArc(track, 135f, 270f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            if (frac > 0.005f) {
                drawArc(color, 135f, 270f * frac, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, fontSize = 30.sp, fontWeight = FontWeight.Medium)
            Text(unit, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun StatTile(t: Tile, modifier: Modifier = Modifier) {
    val bg: Color
    val fg: Color
    when (t.level) {
        2 -> { bg = ColorDanger; fg = Color.White }
        1 -> { bg = ColorWarn; fg = Color.White }
        else -> { bg = MaterialTheme.colorScheme.surfaceVariant; fg = MaterialTheme.colorScheme.onSurfaceVariant }
    }
    Card(modifier, colors = CardDefaults.cardColors(containerColor = bg, contentColor = fg)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(t.value, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            Text(t.label, fontSize = 12.sp)
        }
    }
}

/** Tela inicial (layout A): dois mostradores grandes, cartões de dados e botões de ação. */
@Composable
fun Painel(
    live: Live,
    tiles: List<Tile>,
    alerts: List<Alert>,
    recording: Boolean,
    recRows: Int,
    onHud: () -> Unit,
    onRecord: () -> Unit,
    onDisconnect: () -> Unit
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val gauge = if (landscape) 130.dp else 150.dp

    val alertsBlock: @Composable () -> Unit = {
        alerts.forEach { a ->
            Card(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (a.level >= 2) ColorDanger else ColorWarn,
                    contentColor = Color.White
                )
            ) { Text(a.text, Modifier.padding(10.dp), fontSize = 14.sp) }
        }
    }

    val gauges: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ArcGauge(live.rpm?.toFloat(), 7000f, live.rpm?.toString() ?: "--", "rpm", Color(0xFF378ADD), gauge)
            ArcGauge(live.speed?.toFloat(), 180f, live.speed?.toString() ?: "--", "km/h", Color(0xFF1D9E75), gauge)
        }
    }

    val grid: @Composable () -> Unit = {
        tiles.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { StatTile(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }

    val buttons: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onHud, modifier = Modifier.weight(1f)) { Text("Modo direção") }
                OutlinedButton(onClick = onRecord, modifier = Modifier.weight(1f)) {
                    Text(if (recording) "Parar ($recRows)" else "Gravar CSV")
                }
            }
            TextButton(onClick = onDisconnect) { Text("Desconectar") }
        }
    }

    if (landscape) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                alertsBlock(); gauges(); Spacer(Modifier.height(8.dp)); buttons()
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { grid() }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            alertsBlock(); gauges(); Spacer(Modifier.height(12.dp)); grid(); Spacer(Modifier.height(4.dp)); buttons()
        }
    }
}

/** Modo direção: fundo preto, números grandes, poucos dados. */
@Composable
fun HudScreen(
    live: Live,
    inst: Double?,
    lh: Double?,
    avg: Double?,
    range: Double?,
    alerts: List<Alert>,
    onExit: () -> Unit
) {
    BackHandler(onBack = onExit)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val gray = Color(0xFFAAAAAA)

    val speedBlock: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                live.speed?.toString() ?: "--",
                color = Color.White,
                fontSize = if (landscape) 96.sp else 120.sp,
                fontWeight = FontWeight.Medium
            )
            Text("km/h", color = gray, fontSize = 20.sp)
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { ((live.rpm ?: 0) / 7000f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(12.dp),
                color = Color(0xFF378ADD),
                trackColor = Color(0xFF333333)
            )
            Spacer(Modifier.height(4.dp))
            Text("${live.rpm ?: "--"} rpm", color = gray, fontSize = 18.sp)
        }
    }

    val consBlock: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (inst != null) fmt(inst, "km/L", 1) else fmt(lh, "L/h", 1),
                color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Medium
            )
            Text("consumo agora", color = gray, fontSize = 16.sp)
            Spacer(Modifier.height(12.dp))
            Text("Média ${fmt(avg, "km/L", 1)}", color = Color(0xFFCCCCCC), fontSize = 20.sp)
            Text("Autonomia ${fmt(range, "km")}", color = Color(0xFFCCCCCC), fontSize = 20.sp)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        alerts.forEach {
            Text(
                it.text,
                color = if (it.level >= 2) Color(0xFFFF5252) else Color(0xFFFFC107),
                fontSize = 18.sp
            )
        }
        Spacer(Modifier.weight(1f))
        if (landscape) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { speedBlock() }
                Box(Modifier.weight(1f)) { consBlock() }
            }
        } else {
            speedBlock()
            Spacer(Modifier.height(28.dp))
            consBlock()
        }
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = onExit) { Text("Sair do modo direção", color = Color.White) }
    }
}