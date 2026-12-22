package com.example.obd2

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Catálogo de PIDs padrão (modo 01): nome em português e fórmula de decodificação. */
object PidCatalog {
    class Def(val name: String, val unit: String = "", val decode: ((List<Int>) -> String)? = null)

    private val defs = HashMap<Int, Def>()

    private fun f1(x: Double) = "%.1f".format(x)
    private fun f2(x: Double) = "%.2f".format(x)
    private fun f3(x: Double) = "%.3f".format(x)
    private fun u16(d: List<Int>) = d[0] * 256 + d[1]

    private fun d(pid: Int, name: String, unit: String = "", decode: ((List<Int>) -> String)? = null) {
        defs[pid] = Def(name, unit, decode)
    }

    init {
        d(0x01, "Status dos monitores desde limpeza de falhas")
        d(0x03, "Status do sistema de combustível")
        d(0x04, "Carga calculada do motor", "%") { f1(it[0] * 100.0 / 255) }
        d(0x05, "Temperatura do líquido de arrefecimento", "°C") { (it[0] - 40).toString() }
        d(0x06, "Correção de combustível curto prazo B1", "%") { f1((it[0] - 128) * 100.0 / 128) }
        d(0x07, "Correção de combustível longo prazo B1", "%") { f1((it[0] - 128) * 100.0 / 128) }
        d(0x08, "Correção de combustível curto prazo B2", "%") { f1((it[0] - 128) * 100.0 / 128) }
        d(0x09, "Correção de combustível longo prazo B2", "%") { f1((it[0] - 128) * 100.0 / 128) }
        d(0x0A, "Pressão do combustível", "kPa") { (it[0] * 3).toString() }
        d(0x0B, "Pressão do coletor (MAP)", "kPa") { it[0].toString() }
        d(0x0C, "Rotação do motor", "rpm") { (u16(it) / 4).toString() }
        d(0x0D, "Velocidade", "km/h") { it[0].toString() }
        d(0x0E, "Avanço de ignição", "°") { f1(it[0] / 2.0 - 64) }
        d(0x0F, "Temperatura do ar de admissão", "°C") { (it[0] - 40).toString() }
        d(0x10, "Fluxo de ar (MAF)", "g/s") { f2(u16(it) / 100.0) }
        d(0x11, "Posição do acelerador", "%") { f1(it[0] * 100.0 / 255) }
        d(0x13, "Sensores de O2 presentes")
        for (p in 0x14..0x1B) d(p, "Sensor de O2 (tensão) #${p - 0x13}", "V") { f2(it[0] / 200.0) }
        d(0x1C, "Padrão OBD do veículo")
        d(0x1F, "Tempo desde a partida", "s") { u16(it).toString() }
        d(0x21, "Distância com luz de falha acesa", "km") { u16(it).toString() }
        d(0x23, "Pressão do trilho de combustível", "kPa") { (u16(it) * 10).toString() }
        for (p in 0x24..0x2B) d(p, "Sensor de O2 banda larga (lambda) #${p - 0x23}", "λ") { f3(u16(it) * 2.0 / 65536) }
        d(0x2C, "EGR comandada", "%") { f1(it[0] * 100.0 / 255) }
        d(0x2D, "Erro da EGR", "%") { f1((it[0] - 128) * 100.0 / 128) }
        d(0x2E, "Purga do canister comandada", "%") { f1(it[0] * 100.0 / 255) }
        d(0x2F, "Nível de combustível", "%") { f1(it[0] * 100.0 / 255) }
        d(0x30, "Aquecimentos desde limpeza de falhas") { it[0].toString() }
        d(0x31, "Distância desde limpeza de falhas", "km") { u16(it).toString() }
        d(0x32, "Pressão de vapor do sistema evaporativo", "Pa") { (u16(it).toShort() / 4).toString() }
        d(0x33, "Pressão barométrica", "kPa") { it[0].toString() }
        for (p in 0x34..0x3B) d(p, "Sensor de O2 banda larga (corrente) #${p - 0x33}")
        d(0x3C, "Temperatura do catalisador B1S1", "°C") { f1(u16(it) / 10.0 - 40) }
        d(0x3D, "Temperatura do catalisador B2S1", "°C") { f1(u16(it) / 10.0 - 40) }
        d(0x3E, "Temperatura do catalisador B1S2", "°C") { f1(u16(it) / 10.0 - 40) }
        d(0x3F, "Temperatura do catalisador B2S2", "°C") { f1(u16(it) / 10.0 - 40) }
        d(0x41, "Status dos monitores neste ciclo")
        d(0x42, "Tensão do módulo (bateria)", "V") { f2(u16(it) / 1000.0) }
        d(0x43, "Carga absoluta", "%") { f1(u16(it) * 100.0 / 255) }
        d(0x44, "Lambda comandado", "λ") { f3(u16(it) * 2.0 / 65536) }
        d(0x45, "Posição relativa do acelerador", "%") { f1(it[0] * 100.0 / 255) }
        d(0x46, "Temperatura ambiente", "°C") { (it[0] - 40).toString() }
        d(0x47, "Posição absoluta do acelerador B", "%") { f1(it[0] * 100.0 / 255) }
        d(0x49, "Posição do pedal do acelerador D", "%") { f1(it[0] * 100.0 / 255) }
        d(0x4A, "Posição do pedal do acelerador E", "%") { f1(it[0] * 100.0 / 255) }
        d(0x4C, "Atuador do acelerador comandado", "%") { f1(it[0] * 100.0 / 255) }
        d(0x4D, "Tempo com luz de falha acesa", "min") { u16(it).toString() }
        d(0x4E, "Tempo desde limpeza de falhas", "min") { u16(it).toString() }
        d(0x51, "Tipo de combustível")
        d(0x52, "Percentual de etanol", "%") { f1(it[0] * 100.0 / 255) }
        d(0x5C, "Temperatura do óleo", "°C") { (it[0] - 40).toString() }
        d(0x5E, "Consumo de combustível", "L/h") { f2(u16(it) / 20.0) }
        d(0xA6, "Hodômetro", "km") {
            val v = (it[0].toLong() shl 24) or (it[1].toLong() shl 16) or (it[2].toLong() shl 8) or it[3].toLong()
            f1(v / 10.0)
        }
    }

    fun nameOf(pid: Int): String = defs[pid]?.name ?: "PID desconhecido"

    private fun raw(data: List<Int>) = data.joinToString(" ") { "%02X".format(it) }

    fun describe(pid: Int, data: List<Int>): String {
        val def = defs[pid] ?: return raw(data)
        val dec = def.decode ?: return raw(data)
        return runCatching {
            dec(data) + (if (def.unit.isNotEmpty()) " ${def.unit}" else "") + "  [${raw(data)}]"
        }.getOrElse { raw(data) }
    }
}

/** Conexão Bluetooth Classic (SPP) com adaptador ELM327. */
class ObdConnection {
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        BluetoothAdapter.getDefaultAdapter()?.cancelDiscovery()
        val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
        s.connect()
        socket = s
        input = s.inputStream
        output = s.outputStream

        send("ATZ", 1500)     // reset
        send("ATE0")          // sem eco
        send("ATL0")          // sem line feed
        send("ATS0")          // sem espaços
        send("ATH0")          // sem headers
        send("ATSP0")         // protocolo automático
    }

    /** Envia um comando e lê a resposta até o prompt '>'. */
    @Synchronized
    fun send(cmd: String, timeoutMs: Long = 3000): String {
        val out = output ?: error("Não conectado")
        val inp = input ?: error("Não conectado")
        while (inp.available() > 0) inp.read()
        out.write((cmd + "\r").toByteArray())
        out.flush()

        val sb = StringBuilder()
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (inp.available() > 0) {
                val c = inp.read().toChar()
                if (c == '>') break
                sb.append(c)
            } else Thread.sleep(20)
        }
        return sb.toString().replace("\r", "").replace("\n", "").trim()
    }

    // ---- PIDs básicos (modo 01) ----
    private fun bytes(resp: String, pid: String): List<Int>? {
        val clean = resp.replace(" ", "").uppercase()
        val i = clean.indexOf("41$pid")
        if (i < 0) return null
        return clean.substring(i + 4).chunked(2).mapNotNull { it.toIntOrNull(16) }
    }

    fun rpm(): Int? = bytes(send("010C"), "0C")?.takeIf { it.size >= 2 }?.let { (it[0] * 256 + it[1]) / 4 }
    fun speedKmh(): Int? = bytes(send("010D"), "0D")?.firstOrNull()
    fun coolantC(): Int? = bytes(send("0105"), "05")?.firstOrNull()?.minus(40)
    fun throttlePct(): Int? = bytes(send("0111"), "11")?.firstOrNull()?.let { it * 100 / 255 }
    fun engineLoadPct(): Int? = bytes(send("0104"), "04")?.firstOrNull()?.let { it * 100 / 255 }

    /** Lê um PID qualquer e devolve a resposta crua e os bytes de dados (até 4). */
    fun readPid(pid: Int): Pair<String, List<Int>?> {
        val hex = "%02X".format(pid)
        val resp = send("01$hex").replace(" ", "").uppercase()
        val i = resp.indexOf("41$hex")
        val data = if (i < 0) null
        else resp.substring(i + 4).chunked(2).filter { it.length == 2 }
            .mapNotNull { it.toIntOrNull(16) }.take(4)
        return resp to data
    }

    /** Descobre quais PIDs do modo 01 o carro suporta (consulta 00, 20, 40, ...). */
    fun supportedPids(): List<Int> {
        val result = sortedSetOf<Int>()
        var base = 0x00
        while (base <= 0xC0) {
            val hex = "%02X".format(base)
            val resp = send("01$hex").replace(" ", "").uppercase()
            val i = resp.indexOf("41$hex")
            if (i < 0 || resp.length < i + 12) break
            val mask = resp.substring(i + 4, i + 12).toLongOrNull(16) ?: break
            for (bit in 0 until 32) {
                if ((mask and (1L shl (31 - bit))) != 0L) result.add(base + bit + 1)
            }
            if ((mask and 1L) == 0L) break
            base += 0x20
        }
        return result.filter { it % 0x20 != 0 }
    }

    /** Gera o relatório: protocolo, PIDs suportados com valor atual e itens de interesse. */
    fun scanReport(): List<String> {
        val lines = mutableListOf<String>()
        lines += "Protocolo: ${send("ATDP")}"
        val pids = supportedPids()
        lines += "PIDs suportados: ${pids.size}"
        for (pid in pids) {
            val (_, data) = readPid(pid)
            val value = if (data == null) "sem resposta" else PidCatalog.describe(pid, data)
            lines += "${"%02X".format(pid)} | ${PidCatalog.nameOf(pid)}: $value"
        }
        val interesse = listOf(0x10, 0x2F, 0x49, 0x52, 0x5C, 0x5E, 0xA6)
        val faltando = interesse.filter { it !in pids }
        if (faltando.isNotEmpty()) {
            lines += "Não suportados entre os itens de interesse:"
            faltando.forEach { lines += "${"%02X".format(it)} | ${PidCatalog.nameOf(it)}" }
        }
        return lines
    }

    /** Lê códigos de falha (DTCs) armazenados. Em CAN a resposta traz um byte com a contagem. */
    fun readDtcs(): List<String> {
        val isCan = send("ATDP").uppercase().contains("CAN")
        val resp = send("03").replace(" ", "").uppercase()
        val i = resp.indexOf("43")
        if (i < 0) return emptyList()
        var data = resp.substring(i + 2)
        if (isCan && data.length >= 2) data = data.substring(2)
        return data.chunked(4).filter { it.length == 4 && it != "0000" }.map { raw ->
            val first = raw[0].digitToInt(16)
            val letter = "PCBU"[first shr 2]
            val d1 = first and 3
            "$letter$d1${raw.substring(1)}"
        }
    }

    /** Status da luz de falha e dos monitores de emissões (PID 01). */
    fun monitorLines(): List<String> {
        val d = readPid(0x01).second
        if (d == null || d.size < 4) return listOf("Monitores indisponíveis")
        val out = mutableListOf<String>()
        out += "Luz de falha (MIL): ${if ((d[0] and 0x80) != 0) "ACESA" else "apagada"}"
        out += "Códigos armazenados: ${d[0] and 0x7F}"
        fun mon(name: String, supported: Boolean, incomplete: Boolean) {
            if (supported) out += "$name: ${if (incomplete) "incompleto" else "pronto"}"
        }
        mon("Falhas de ignição", (d[1] and 0x01) != 0, (d[1] and 0x10) != 0)
        mon("Sistema de combustível", (d[1] and 0x02) != 0, (d[1] and 0x20) != 0)
        mon("Componentes", (d[1] and 0x04) != 0, (d[1] and 0x40) != 0)
        val names = listOf(
            "Catalisador", "Catalisador aquecido", "Sistema evaporativo", "Ar secundário",
            "Ar-condicionado", "Sensor de O2", "Aquecedor do sensor de O2", "EGR"
        )
        names.forEachIndexed { i, n -> mon(n, (d[2] and (1 shl i)) != 0, (d[3] and (1 shl i)) != 0) }
        return out
    }

    fun clearDtcs(): String = send("04")

    fun close() {
        runCatching { socket?.close() }
        socket = null; input = null; output = null
    }
}


/** Descrições curtas, em português, dos códigos de falha genéricos mais comuns. */
object DtcDb {
    private val map = mapOf(
        "P0011" to "Comando de válvulas A adiantado em excesso (banco 1)",
        "P0012" to "Comando de válvulas A atrasado em excesso (banco 1)",
        "P0100" to "Circuito do medidor de massa de ar (MAF)",
        "P0101" to "MAF fora da faixa esperada",
        "P0102" to "MAF com sinal baixo",
        "P0103" to "MAF com sinal alto",
        "P0110" to "Circuito do sensor de temperatura do ar de admissão",
        "P0115" to "Circuito do sensor de temperatura do líquido de arrefecimento",
        "P0116" to "Temperatura do líquido fora da faixa esperada",
        "P0117" to "Temperatura do líquido com sinal baixo",
        "P0118" to "Temperatura do líquido com sinal alto",
        "P0120" to "Circuito do sensor de posição do acelerador A",
        "P0121" to "Sensor do acelerador A fora da faixa esperada",
        "P0122" to "Sensor do acelerador A com sinal baixo",
        "P0123" to "Sensor do acelerador A com sinal alto",
        "P0125" to "Temperatura insuficiente para controle em malha fechada",
        "P0128" to "Temperatura do líquido abaixo da regulagem da válvula termostática",
        "P0130" to "Circuito do sensor de O2 (banco 1, sensor 1)",
        "P0131" to "Sensor de O2 B1S1 com tensão baixa",
        "P0132" to "Sensor de O2 B1S1 com tensão alta",
        "P0133" to "Sensor de O2 B1S1 com resposta lenta",
        "P0134" to "Sensor de O2 B1S1 sem atividade",
        "P0135" to "Aquecedor do sensor de O2 B1S1",
        "P0136" to "Circuito do sensor de O2 (banco 1, sensor 2)",
        "P0141" to "Aquecedor do sensor de O2 B1S2",
        "P0171" to "Mistura pobre (banco 1)",
        "P0172" to "Mistura rica (banco 1)",
        "P0201" to "Circuito do injetor do cilindro 1",
        "P0202" to "Circuito do injetor do cilindro 2",
        "P0203" to "Circuito do injetor do cilindro 3",
        "P0204" to "Circuito do injetor do cilindro 4",
        "P0220" to "Circuito do sensor de posição do acelerador B",
        "P0300" to "Falhas de ignição aleatórias ou em vários cilindros",
        "P0301" to "Falha de ignição no cilindro 1",
        "P0302" to "Falha de ignição no cilindro 2",
        "P0303" to "Falha de ignição no cilindro 3",
        "P0304" to "Falha de ignição no cilindro 4",
        "P0335" to "Circuito do sensor de posição do virabrequim",
        "P0340" to "Circuito do sensor de posição do comando de válvulas",
        "P0420" to "Eficiência do catalisador abaixo do limite (banco 1)",
        "P0441" to "Fluxo de purga do sistema evaporativo incorreto",
        "P0442" to "Pequeno vazamento no sistema evaporativo",
        "P0455" to "Grande vazamento no sistema evaporativo",
        "P0456" to "Vazamento muito pequeno no sistema evaporativo",
        "P0500" to "Sensor de velocidade do veículo",
        "P0505" to "Controle da marcha lenta",
        "P0562" to "Tensão do sistema baixa",
        "P0563" to "Tensão do sistema alta",
        "P0606" to "Falha do processador do módulo de controle",
        "P2135" to "Correlação entre os sensores A e B do acelerador",
        "P2138" to "Correlação entre os sensores D e E do pedal"
    )

    fun describe(code: String): String =
        map[code] ?: "Descrição não disponível, pesquise o código"
}