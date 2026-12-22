package com.example.obd2

/** Leituras ao vivo do carro. Valores nulos = o carro não respondeu. */
data class Live(
    val rpm: Int? = null,
    val speed: Int? = null,
    val maf: Double? = null,
    val lambda: Double? = null,
    val throttle: Double? = null,
    val load: Double? = null,
    val ect: Int? = null,
    val iat: Int? = null,
    val volt: Double? = null,
    val fuelLevel: Double? = null,
    val ethanol: Double? = null,
    val ltft: Double? = null
)

/** Acumulado da viagem. O combustível fica "cru" (sem calibração). */
data class Trip(val seconds: Double = 0.0, val km: Double = 0.0, val fuelRawL: Double = 0.0) {
    fun add(dt: Double, speedKmh: Int?, rawLh: Double?): Trip = Trip(
        seconds + dt,
        km + (speedKmh ?: 0) * dt / 3600.0,
        fuelRawL + (rawLh ?: 0.0) * dt / 3600.0
    )
}

/** Estimativa de consumo a partir de MAF, lambda e percentual de etanol. */
object FuelCalc {
    private const val RHO_GAS = 0.745   // kg/L, gasolina
    private const val RHO_ETH = 0.790   // kg/L, etanol
    private const val AFR_GAS = 14.7    // relação estequiométrica da gasolina pura
    private const val AFR_ETH = 9.0     // relação estequiométrica do etanol

    /** Litros por hora, sem fator de calibração. */
    fun rawLitersPerHour(maf: Double?, lambda: Double?, ethanolPct: Double?): Double? {
        if (maf == null) return null
        val e = ((ethanolPct ?: 30.0) / 100.0).coerceIn(0.0, 1.0)
        val rho = (1 - e) * RHO_GAS + e * RHO_ETH
        val massEth = e * RHO_ETH / rho
        val afr = (1 - massEth) * AFR_GAS + massEth * AFR_ETH
        val lam = (lambda ?: 1.0).coerceIn(0.6, 2.5)
        val gramsPerSec = maf / (afr * lam)
        return gramsPerSec * 3600.0 / (rho * 1000.0)
    }

    fun kmPerLiter(speedKmh: Int?, lh: Double?): Double? =
        if (speedKmh != null && lh != null && speedKmh >= 5 && lh > 0.05) speedKmh / lh else null
}

/** Faz uma rodada de leituras. Os PIDs lentos só são lidos de tempos em tempos. */
object Poller {
    private fun q(obd: ObdConnection, pid: Int): List<Int>? = obd.readPid(pid).second
    private fun u16(d: List<Int>) = d[0] * 256 + d[1]

    fun pollOnce(obd: ObdConnection, prev: Live, slow: Boolean): Live {
        var l = prev
        l = l.copy(rpm = q(obd, 0x0C)?.takeIf { it.size >= 2 }?.let { u16(it) / 4 })
        l = l.copy(speed = q(obd, 0x0D)?.firstOrNull())
        l = l.copy(maf = q(obd, 0x10)?.takeIf { it.size >= 2 }?.let { u16(it) / 100.0 })
        l = l.copy(lambda = q(obd, 0x24)?.takeIf { it.size >= 2 }?.let { u16(it) * 2.0 / 65536 })
        l = l.copy(throttle = q(obd, 0x11)?.firstOrNull()?.let { it * 100.0 / 255 })
        if (slow) {
            l = l.copy(load = q(obd, 0x04)?.firstOrNull()?.let { it * 100.0 / 255 } ?: l.load)
            l = l.copy(ect = q(obd, 0x05)?.firstOrNull()?.let { it - 40 } ?: l.ect)
            l = l.copy(iat = q(obd, 0x0F)?.firstOrNull()?.let { it - 40 } ?: l.iat)
            l = l.copy(volt = q(obd, 0x42)?.takeIf { it.size >= 2 }?.let { u16(it) / 1000.0 } ?: l.volt)
            l = l.copy(fuelLevel = q(obd, 0x2F)?.firstOrNull()?.let { it * 100.0 / 255 } ?: l.fuelLevel)
            l = l.copy(ethanol = q(obd, 0x52)?.firstOrNull()?.let { it * 100.0 / 255 } ?: l.ethanol)
            l = l.copy(ltft = q(obd, 0x07)?.firstOrNull()?.let { (it - 128) * 100.0 / 128 } ?: l.ltft)
        }
        return l
    }
}

/** Guarda as leituras em memória e gera o texto CSV ao parar. */
class Recorder {
    private val sb = StringBuilder()
    var active = false
        private set
    var rows = 0
        private set

    fun start() {
        sb.clear()
        sb.append("hora,rpm,velocidade_kmh,maf_gs,lambda,acelerador_pct,carga_pct,temp_motor_c,")
        sb.append("temp_ar_c,bateria_v,nivel_pct,etanol_pct,correcao_lt_pct,consumo_lh,consumo_kml\n")
        rows = 0
        active = true
    }

    private fun n(v: Number?): String = v?.toString() ?: ""

    fun add(time: String, l: Live, lh: Double?, kml: Double?) {
        if (!active) return
        sb.append(time).append(',')
            .append(n(l.rpm)).append(',').append(n(l.speed)).append(',')
            .append(n(l.maf)).append(',').append(n(l.lambda)).append(',')
            .append(n(l.throttle)).append(',').append(n(l.load)).append(',')
            .append(n(l.ect)).append(',').append(n(l.iat)).append(',')
            .append(n(l.volt)).append(',').append(n(l.fuelLevel)).append(',')
            .append(n(l.ethanol)).append(',').append(n(l.ltft)).append(',').append(n(lh)).append(',').append(n(kml))
            .append('\n')
        rows++
    }

    fun stop(): String {
        active = false
        return sb.toString()
    }
}