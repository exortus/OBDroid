package com.example.obd2

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val obd = ObdConnection()
    private val recorder = Recorder()

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { recreate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val needed = if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

        if (needed.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            permLauncher.launch(needed); return
        }

        val adapter = (getSystemService(BLUETOOTH_SERVICE) as BluetoothManager).adapter
        @Suppress("MissingPermission")
        val paired: List<BluetoothDevice> = adapter?.bondedDevices?.toList() ?: emptyList()
        val prefs = getSharedPreferences("obdroid", MODE_PRIVATE)

        setContent {
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", true)) }
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Screen(paired, dark) { dark = it; prefs.edit().putBoolean("dark", it).apply() }
                }
            }
        }
    }

    /** Salva o CSV na pasta Downloads (Android 10+) ou na pasta do app (versões antigas). */
    private fun saveCsv(text: String): String {
        val name = "OBDroid_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".csv"
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("não foi possível criar o arquivo")
            contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
            "Downloads/$name"
        } else {
            val f = File(getExternalFilesDir(null), name)
            f.writeText(text)
            f.absolutePath
        }
    }

    @Composable
    fun Screen(paired: List<BluetoothDevice>, dark: Boolean, onDark: (Boolean) -> Unit) {
        val prefs = remember { getSharedPreferences("obdroid", MODE_PRIVATE) }
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

        var status by remember { mutableStateOf("Desconectado") }
        var connected by remember { mutableStateOf(false) }
        var hud by remember { mutableStateOf(false) }
        var tab by remember { mutableStateOf(0) }
        var live by remember { mutableStateOf(Live()) }
        var rawLh by remember { mutableStateOf<Double?>(null) }
        var trip by remember {
            mutableStateOf(
                Trip(
                    prefs.getFloat("t_sec", 0f).toDouble(),
                    prefs.getFloat("t_km", 0f).toDouble(),
                    prefs.getFloat("t_fuel", 0f).toDouble()
                )
            )
        }
        var calibText by remember { mutableStateOf(prefs.getString("calib", "1.00") ?: "1.00") }
        var tankText by remember { mutableStateOf(prefs.getString("tank", "45") ?: "45") }
        var pumpText by remember { mutableStateOf("") }
        var recording by remember { mutableStateOf(false) }
        var recRows by remember { mutableStateOf(0) }
        var dtcs by remember { mutableStateOf<List<String>?>(null) }
        var monitors by remember { mutableStateOf<List<String>?>(null) }
        var confirmClear by remember { mutableStateOf(false) }
        var report by remember { mutableStateOf<List<String>?>(null) }
        var scanning by remember { mutableStateOf(false) }
        var job by remember { mutableStateOf<Job?>(null) }
        var lastName by remember { mutableStateOf(prefs.getString("last_name", null)) }

        fun calib(): Double = calibText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.5, 2.0) ?: 1.0

        fun saveTrip(t: Trip) {
            prefs.edit()
                .putFloat("t_sec", t.seconds.toFloat())
                .putFloat("t_km", t.km.toFloat())
                .putFloat("t_fuel", t.fuelRawL.toFloat())
                .apply()
        }

        fun startPolling() {
            job = scope.launch(Dispatchers.IO) {
                var cycle = 0
                var last = System.nanoTime()
                while (isActive) {
                    try {
                        val l = Poller.pollOnce(obd, live, cycle % 8 == 0)
                        val now = System.nanoTime()
                        val dt = (now - last) / 1e9
                        last = now
                        val raw = if ((l.rpm ?: 0) > 0)
                            FuelCalc.rawLitersPerHour(l.maf, l.lambda, l.ethanol) else 0.0
                        var newTrip = trip
                        withContext(Dispatchers.Main) {
                            live = l
                            rawLh = raw
                            trip = trip.add(dt, l.speed, raw)
                            newTrip = trip
                        }
                        if (cycle % 5 == 0) saveTrip(newTrip)
                        if (recorder.active) {
                            val lh = raw?.times(calib())
                            recorder.add(timeFmt.format(Date()), l, lh, FuelCalc.kmPerLiter(l.speed, lh))
                            val rows = recorder.rows
                            withContext(Dispatchers.Main) { recRows = rows }
                        }
                        cycle++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            connected = false
                            hud = false
                            status = "Conexão perdida: ${e.message}"
                        }
                        obd.close()
                        break
                    }
                }
            }
        }

        fun connectTo(d: BluetoothDevice) {
            status = "Conectando..."
            scope.launch(Dispatchers.IO) {
                try {
                    obd.connect(d)
                    val name = d.name ?: d.address
                    prefs.edit().putString("last_addr", d.address).putString("last_name", name).apply()
                    withContext(Dispatchers.Main) {
                        connected = true; tab = 0; lastName = name; status = "Conectado"
                    }
                    startPolling()
                } catch (e: Exception) {
                    obd.close()
                    withContext(Dispatchers.Main) { status = "Erro: ${e.message}" }
                }
            }
        }

        fun stopRecording() {
            if (!recording) return
            recording = false
            val text = recorder.stop()
            scope.launch(Dispatchers.IO) {
                val msg = try {
                    "CSV salvo em ${saveCsv(text)}"
                } catch (e: Exception) {
                    "Erro ao salvar o CSV: ${e.message}"
                }
                withContext(Dispatchers.Main) { status = msg }
            }
        }

        fun disconnect() {
            stopRecording()
            hud = false
            scope.launch(Dispatchers.IO) {
                job?.cancelAndJoin()
                obd.close()
                withContext(Dispatchers.Main) { connected = false; status = "Desconectado" }
            }
        }

        fun readDiag() {
            scope.launch(Dispatchers.IO) {
                job?.cancelAndJoin()
                val res = try {
                    Triple(obd.readDtcs(), obd.monitorLines(), null as String?)
                } catch (e: Exception) {
                    Triple(emptyList<String>(), emptyList<String>(), e.message)
                }
                withContext(Dispatchers.Main) {
                    dtcs = res.first
                    monitors = res.second
                    if (res.third != null) status = "Erro: ${res.third}"
                }
                startPolling()
            }
        }

        // Reconecta sozinho ao último scanner usado, ao abrir o app
        LaunchedEffect(Unit) {
            val addr = prefs.getString("last_addr", null)
            val dev = paired.firstOrNull { it.address == addr }
            if (dev != null && !connected) connectTo(dev)
        }

        // Mantém a tela ligada enquanto estiver conectado
        LaunchedEffect(connected) {
            if (connected) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Valores calculados para as telas
        val factor = calib()
        val lh = rawLh?.times(factor)
        val inst = FuelCalc.kmPerLiter(live.speed, lh)
        val tripFuel = trip.fuelRawL * factor
        val avg = if (tripFuel > 0.05 && trip.km > 0.1) trip.km / tripFuel else null
        val tank = tankText.replace(',', '.').toDoubleOrNull()
        val level = live.fuelLevel
        val range = if (avg != null && tank != null && level != null) level / 100.0 * tank * avg else null
        val tiles = buildTiles(live, lh, inst, avg)
        val alerts = buildAlerts(tiles)

        if (connected && hud) {
            HudScreen(live, inst, lh, avg, range, alerts) { hud = false }
        } else {
            Scaffold(
                bottomBar = {
                    if (connected) {
                        NavigationBar {
                            listOf(
                                "Painel" to "◉",
                                "Viagem" to "➜",
                                "Falhas" to "⚠",
                                "PIDs" to "≡"
                            ).forEachIndexed { i, (label, symbol) ->
                                NavigationBarItem(
                                    selected = tab == i,
                                    onClick = { tab = i },
                                    icon = { Text(symbol, fontSize = 20.sp) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            ) { pad ->
                Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Text("OBDroid", fontSize = 22.sp)
                        Text(status, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(8.dp))

                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (!connected) {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                lastName?.let { n ->
                                    Button(onClick = {
                                        val addr = prefs.getString("last_addr", null)
                                        paired.firstOrNull { it.address == addr }?.let { connectTo(it) }
                                    }) { Text("Reconectar a $n") }
                                    Spacer(Modifier.height(12.dp))
                                }
                                Text("Dispositivos pareados:")
                                paired.forEach { d ->
                                    Text(
                                        "${d.name} — ${d.address}",
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                                            .clickable { connectTo(d) }
                                    )
                                    HorizontalDivider()
                                }
                                Spacer(Modifier.height(16.dp))
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Switch(checked = dark, onCheckedChange = onDark)
                                    Spacer(Modifier.width(12.dp))
                                    Text("Tema escuro")
                                }
                            }
                        } else when (tab) {
                            0 -> Painel(
                                live = live,
                                tiles = tiles,
                                alerts = alerts,
                                recording = recording,
                                recRows = recRows,
                                onHud = { hud = true },
                                onRecord = {
                                    if (recording) stopRecording()
                                    else { recorder.start(); recRows = 0; recording = true }
                                },
                                onDisconnect = { disconnect() }
                            )

                            1 -> Column(Modifier.verticalScroll(rememberScrollState())) {
                                Item("Consumo agora", fmt(lh, "L/h", 2))
                                Item("Consumo instantâneo", fmt(inst, "km/L", 1))
                                Item("Consumo médio da viagem", fmt(avg, "km/L", 1))
                                Item("Distância", fmt(trip.km, "km", 1))
                                Item("Tempo", hms(trip.seconds))
                                Item("Combustível usado", fmt(tripFuel, "L", 2))
                                Item("Autonomia estimada", fmt(range, "km"))
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = {
                                    trip = Trip(); saveTrip(trip)
                                }) { Text("Zerar viagem") }
                                Spacer(Modifier.height(16.dp))
                                Text("Ajustes", fontSize = 18.sp)
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Switch(checked = dark, onCheckedChange = onDark)
                                    Spacer(Modifier.width(12.dp))
                                    Text("Tema escuro")
                                }
                                OutlinedTextField(
                                    value = tankText,
                                    onValueChange = { tankText = it; prefs.edit().putString("tank", it).apply() },
                                    label = { Text("Capacidade do tanque (L)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                                OutlinedTextField(
                                    value = calibText,
                                    onValueChange = { calibText = it; prefs.edit().putString("calib", it).apply() },
                                    label = { Text("Fator de calibração do consumo") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Para calibrar: encha o tanque e zere a viagem. Depois de usar combustível, " +
                                            "encha de novo, digite abaixo os litros da bomba e toque em Calibrar. " +
                                            "O app precisa ter ficado conectado durante todo o período.",
                                    fontSize = 13.sp
                                )
                                OutlinedTextField(
                                    value = pumpText,
                                    onValueChange = { pumpText = it },
                                    label = { Text("Litros colocados na bomba") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                                )
                                Button(onClick = {
                                    val pump = pumpText.replace(',', '.').toDoubleOrNull()
                                    if (pump == null || pump <= 0.0 || trip.fuelRawL < 1.0) {
                                        status = "Dados insuficientes: a viagem precisa ter pelo menos 1 L medido"
                                    } else {
                                        val f = (pump / trip.fuelRawL).coerceIn(0.5, 2.0)
                                        calibText = String.format(Locale.US, "%.3f", f)
                                        prefs.edit().putString("calib", calibText).apply()
                                        status = "Fator calibrado: $calibText"
                                    }
                                }) { Text("Calibrar") }
                            }

                            2 -> Column(Modifier.verticalScroll(rememberScrollState())) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { readDiag() }) { Text("Ler falhas") }
                                    OutlinedButton(onClick = { confirmClear = true }) { Text("Apagar falhas") }
                                }
                                monitors?.let { m ->
                                    Spacer(Modifier.height(12.dp))
                                    Text("Monitores", fontSize = 18.sp)
                                    m.forEach { Text(it, modifier = Modifier.padding(vertical = 2.dp)) }
                                }
                                dtcs?.let { list ->
                                    Spacer(Modifier.height(12.dp))
                                    Text("Falhas armazenadas", fontSize = 18.sp)
                                    if (list.isEmpty()) Text("Nenhuma falha armazenada")
                                    list.forEach {
                                        Text("$it — ${DtcDb.describe(it)}", modifier = Modifier.padding(vertical = 3.dp))
                                    }
                                }
                            }

                            else -> {
                                val lines = report
                                if (lines == null) {
                                    Column(Modifier.verticalScroll(rememberScrollState())) {
                                        Text("Lista o que o carro responde, com o valor atual de cada PID.")
                                        Spacer(Modifier.height(8.dp))
                                        Button(enabled = !scanning, onClick = {
                                            scanning = true
                                            status = "Lendo PIDs... pode levar alguns segundos"
                                            scope.launch(Dispatchers.IO) {
                                                job?.cancelAndJoin()
                                                val result = try {
                                                    obd.scanReport()
                                                } catch (e: Exception) {
                                                    listOf("Erro: ${e.message}")
                                                }
                                                withContext(Dispatchers.Main) {
                                                    report = result; scanning = false; status = "Conectado"
                                                }
                                            }
                                        }) { Text(if (scanning) "Lendo..." else "Ler PIDs do carro") }
                                    }
                                } else {
                                    Column(Modifier.fillMaxSize()) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(onClick = {
                                                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                cm.setPrimaryClip(ClipData.newPlainText("PIDs", lines.joinToString("\n")))
                                                status = "Relatório copiado"
                                            }) { Text("Copiar") }
                                            OutlinedButton(onClick = {
                                                report = null; status = "Conectado"; startPolling()
                                            }) { Text("Fechar") }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        LazyColumn(Modifier.weight(1f)) {
                                            items(lines) { line ->
                                                Text(line, fontSize = 13.sp, modifier = Modifier.padding(vertical = 3.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (confirmClear) {
            AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text("Apagar falhas?") },
                text = {
                    Text(
                        "Isso apaga os códigos armazenados e reinicia os monitores de emissões. " +
                                "Só faça depois de resolver o problema."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClear = false
                        scope.launch(Dispatchers.IO) {
                            job?.cancelAndJoin()
                            try { obd.clearDtcs() } catch (_: Exception) {}
                            readDiag()
                        }
                    }) { Text("Apagar") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClear = false }) { Text("Cancelar") }
                }
            )
        }
    }

    override fun onDestroy() { obd.close(); super.onDestroy() }
}