package ba.gt7.inzinjer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Postavke koje korisnik mijenja na ekranu. */
data class EngineerSettings(
    var tyreLifeLaps: Int = 15,     // koliko krugova traje set guma pri normalnoj vožnji (kalibracija procjene)
    var infoIntervalSec: Int = 10,  // koliko često inženjer javlja novu informaciju (0 = isključeno)
    var tyreHotC: Float = 100f,
    var tyreColdC: Float = 55f,
)

/** Sve što ekran prikazuje, u jednom nepromjenjivom snimku. */
data class Dash(
    val p: GT7Packet? = null,
    val wear: FloatArray = FloatArray(4) { 100f },    // procijenjeno preostalo stanje guma u %
    val wearPerLap: FloatArray = FloatArray(4),
    val avgFuelPerLap: Float = 0f,
    val lapsOfFuel: Float = -1f,
    val lastDeltaMs: Int? = null,
    val position: Int = 0,
    val topSpeedLap: Int = 0,
    val box: String? = null,
    val slippery: Boolean = false,
)

private val TYRE = arrayOf("Prednja lijeva", "Prednja desna", "Zadnja lijeva", "Zadnja desna")

/** Pravilna množina: 1 krug, 2–4 kruga, 5+ krugova (21 krug, 22 kruga, 25 krugova…). */
fun krugova(n: Int): String {
    val m10 = n % 10; val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> "$n krug"
        m10 in 2..4 && m100 !in 12..14 -> "$n kruga"
        else -> "$n krugova"
    }
}

private fun dec(v: Float) = if (v >= 10) v.toInt().toString() else "%.1f".format(v).replace('.', ',')

/**
 * Trkački inženjer: prati telemetriju, procjenjuje istrošenost guma i potrošnju goriva,
 * javlja događaje (krug, box, upozorenja) i svakih N sekundi daje novu informaciju ili savjet.
 */
class RaceEngineer(private val speaker: Speaker, val settings: EngineerSettings, private val publish: (Dash) -> Unit) {

    // --- stanje trke ---
    private var lastLap = -1
    private var lapDist = 0.0
    private var lapLenM = 0.0
    private val wear = DoubleArray(4) { 100.0 }
    private val wearAtLapStart = DoubleArray(4) { 100.0 }
    private val lastLapWear = DoubleArray(4)
    private val loadEma = DoubleArray(4) { 1.0 }
    private var fuelAtLapStart = -1f
    private val fuelPerLap = ArrayList<Float>()
    private var avgFuel = 0f
    private var lapsFuel = -1f
    private var bestMs = -1
    private val lapTimes = ArrayList<Int>()
    private var lastDelta: Int? = null
    private var pitThisLap = false
    private var halfAnnounced = false
    private var finalAnnounced = false
    private var lastPos = 0
    private var topSpeed = 0f
    private var boxReason: String? = null
    private var boxReminderDone = false
    private var slippery = false

    // --- brojači ponašanja u krugu (za savjete i "čist krug") ---
    private var frames = 0
    private var lockups = 0
    private var slides = 0
    private var tcsFrames = 0
    private var limiterFrames = 0
    private var overlapFrames = 0
    private var lockActive = false
    private var slideActive = false

    // --- klizavost: prozor ~20 s ---
    private val slipWindow = ArrayDeque<Boolean>()
    private var sampleCounter = 0

    // --- pit stop ---
    private var stoppedFrames = 0
    private var fuelBeforeStop = -1f

    // --- vrijeme izgovora ---
    private val lastSaid = HashMap<String, Long>()
    private var lastPeriodicAt = 0L
    private var lastPublish = 0L
    private var rotation = 0

    private fun now() = System.currentTimeMillis()
    private fun say(text: String, urgent: Boolean = false) = speaker.say(text, urgent)
    private fun throttled(key: String, ms: Long, block: () -> Unit) {
        val t = now()
        if (t - (lastSaid[key] ?: 0L) >= ms) { lastSaid[key] = t; block() }
    }

    fun resetTyres() {
        for (i in 0..3) { wear[i] = 100.0; wearAtLapStart[i] = 100.0; lastLapWear[i] = 0.0; loadEma[i] = 1.0 }
    }

    fun reset() {
        lastLap = -1; lapDist = 0.0; fuelAtLapStart = -1f; fuelPerLap.clear(); avgFuel = 0f; lapsFuel = -1f
        bestMs = -1; lapTimes.clear(); lastDelta = null; pitThisLap = false; halfAnnounced = false
        finalAnnounced = false; lastPos = 0; topSpeed = 0f; boxReason = null; boxReminderDone = false
        slippery = false; slipWindow.clear(); resetLapCounters(); resetTyres(); lastSaid.clear()
    }

    private fun resetLapCounters() {
        frames = 0; lockups = 0; slides = 0; tcsFrames = 0; limiterFrames = 0; overlapFrames = 0; topSpeed = 0f
    }

    private fun lapsToGo(p: GT7Packet) = if (p.totalLaps > 0) p.totalLaps - p.lapCount + 1 else 999
    private fun longRace(p: GT7Packet) = p.totalLaps == 0 || p.totalLaps >= 5
    private fun tyreLife() = max(1, settings.tyreLifeLaps).toDouble()

    fun onPacket(p: GT7Packet) {
        if (!p.paused() && !p.loading()) {
            if (lastLap > 0 && p.lapCount == 0) reset()
            if (p.lapCount != lastLap) { onLapChange(lastLap, p); lastLap = p.lapCount }
            if (p.lapCount >= 1 && p.onTrack()) {
                track(p)
                periodic(p)
            }
        }
        val t = now()
        if (t - lastPublish >= 50) { lastPublish = t; publish(snapshot(p)) }
    }

    private fun snapshot(p: GT7Packet) = Dash(
        p = p,
        wear = FloatArray(4) { wear[it].toFloat() },
        wearPerLap = FloatArray(4) { lastLapWear[it].toFloat() },
        avgFuelPerLap = avgFuel, lapsOfFuel = lapsFuel, lastDeltaMs = lastDelta,
        position = if (p.preRacePosition > 0) p.preRacePosition.toInt() else 0,
        topSpeedLap = topSpeed.toInt(), box = boxReason, slippery = slippery,
    )

    // ------------------------------------------------------------------ praćenje svakog paketa
    private fun track(p: GT7Packet) {
        val v = p.speedMs
        val dt = 1.0 / 60.0
        lapDist += v * dt
        frames++
        if (p.speedKmh() > topSpeed) topSpeed = p.speedKmh()
        if (p.tcsActive()) tcsFrames++
        if (p.revLimiter()) limiterFrames++
        if (p.throttle > 40 && p.brake > 40) overlapFrames++

        // proklizavanje po točku
        val slip = DoubleArray(4)
        for (i in 0..3) {
            val ws = abs(p.wheelRps[i]) * p.tyreRadius[i]
            slip[i] = if (p.tyreRadius[i] > 0 && v > 3) min(1.0, abs(ws - v) / max(v.toDouble(), 5.0)) else 0.0
        }

        // procjena istrošenosti: opterećenje točka (proklizavanje + temperatura) × pređeni put
        if (v > 3) {
            val len = if (lapLenM > 500) lapLenM else 4000.0
            val temps = floatArrayOf(p.tyreTempFL, p.tyreTempFR, p.tyreTempRL, p.tyreTempRR)
            for (i in 0..3) {
                val tt = max(0.0, (temps[i] - 60.0) / 40.0)
                val load = 0.6 + 2.5 * slip[i] + 0.8 * tt
                wear[i] = max(0.0, wear[i] - (100.0 / tyreLife()) * (v * dt / len) * load)
                loadEma[i] += (load - loadEma[i]) / (60.0 * 15)
            }
            // ubrzano trošenje jedne gume
            val mean = loadEma.average()
            for (i in 0..3) if (frames > 600 && loadEma[i] > mean * 1.3) {
                throttled("fastwear$i", 90_000) { say("${TYRE[i]} guma se ubrzano troši, pripazi u zavojima.") }
            }
        }

        // blokiranje kotača
        val locking = p.brake > 150 && v > 15 && (slip[0] > 0.3 || slip[1] > 0.3)
        if (locking && !lockActive) {
            lockups++
            throttled("lock", 20_000) { say("Blokiraš prednje kotače, koči malo blaže.") }
        }
        lockActive = locking
        // proklizavanje / zanošenje
        val sliding = v > 10 && slip.max() > 0.15
        if (sliding && !slideActive) slides++
        slideActive = sliding

        // klizavost staze (uzorak 10×/s)
        if (++sampleCounter % 6 == 0) {
            slipWindow.addLast(v > 10 && (p.tcsActive() || p.asmActive() || slip.max() > 0.15))
            if (slipWindow.size > 200) slipWindow.removeFirst()
            val frac = slipWindow.count { it }.toFloat() / max(1, slipWindow.size)
            slippery = slipWindow.size >= 150 && frac > 0.3f
            if (slippery) throttled("slippery", 120_000) { say("Staza je jako klizava, razmisli o zamjeni guma.") }
        }

        // pozicija (GT7 je šalje samo u nekim režimima)
        val pos = p.preRacePosition.toInt()
        if (pos > 0 && lastPos > 0 && pos != lastPos) {
            throttled("poschange", 4000) {
                say(if (pos < lastPos) "Super! Trenutno si na poziciji $pos." else "Izgubio si mjesto. Trenutno si na poziciji $pos.")
            }
            lastSaid["pos"] = now()
        }
        if (pos > 0) lastPos = pos

        // pit stop: auto stoji, gorivo poraslo
        if (v < 0.5f) {
            if (stoppedFrames == 0) fuelBeforeStop = p.fuelLevel
            stoppedFrames++
            if (fuelBeforeStop >= 0 && p.fuelCapacity > 0 && p.fuelLevel - fuelBeforeStop > p.fuelCapacity * 0.02f) {
                pitThisLap = true
                fuelBeforeStop = p.fuelLevel
                throttled("refuel", 30_000) {
                    if (wear.min() < 70) { resetTyres(); say("Gorivo dopunjeno, nove gume. Sretno!") }
                    else say("Gorivo dopunjeno.")
                }
                boxReason = null
            }
        } else stoppedFrames = 0

        // podsjetnik za box sredinom kruga
        val len = if (lapLenM > 500) lapLenM else 0.0
        if (boxReason != null && !boxReminderDone && len > 0 && lapDist > len * 0.55) {
            boxReminderDone = true
            say("Box, box! Ovaj krug ulaziš u box.", urgent = true)
        }
    }

    // ------------------------------------------------------------------ promjena kruga
    private fun onLapChange(prev: Int, p: GT7Packet) {
        val lap = p.lapCount
        if (prev <= 0 && lap == 1) {
            reset(); lastLap = 1
            fuelAtLapStart = p.fuelLevel
            val pos = if (p.preRacePosition > 0) " Startuješ sa ${p.preRacePosition}. pozicije od ${p.numCarsPreRace}." else ""
            val laps = if (p.totalLaps > 0) " Trka ima ${krugova(p.totalLaps.toInt())}." else ""
            say("Zeleno svjetlo, kreni!$pos$laps Gume su hladne, prvi krug pažljivo.", urgent = true)
            return
        }
        if (prev < 1 || lap != prev + 1) { fuelAtLapStart = p.fuelLevel; lapDist = 0.0; return }

        // --- završen krug ---
        if (lapDist > 500) lapLenM = lapDist
        lapDist = 0.0
        for (i in 0..3) {
            val w = wearAtLapStart[i] - wear[i]
            if (!pitThisLap && w > 0) lastLapWear[i] = w
            wearAtLapStart[i] = wear[i]
        }

        val parts = ArrayList<String>()
        val t = p.lastLapMs
        val clean = lockups == 0 && slides <= 2
        if (t > 0) {
            parts += "Krug $prev, ${spokenTime(t)}."
            val prevBest = bestMs
            lapTimes += t
            if (prevBest > 0) {
                val d = t - prevBest
                lastDelta = d
                when {
                    d < 0 -> parts += "Novi najbolji krug, brži za ${spokenDelta(-d)}!"
                    d < prevBest * 0.007 && clean -> parts += "Ritam ti je odličan, samo nastavi."
                    else -> parts += "${spokenDelta(d)} sporije od najboljeg."
                }
            } else if (clean) parts += "Odlično ti ide, samo vozi dalje."
            if (bestMs <= 0 || t < bestMs) bestMs = t
        }

        // gorivo
        if (!pitThisLap && fuelAtLapStart > 0 && p.fuelCapacity > 0) {
            val used = fuelAtLapStart - p.fuelLevel
            if (used > 0.01f) {
                fuelPerLap += used
                if (fuelPerLap.size > 5) fuelPerLap.removeAt(0)
                avgFuel = fuelPerLap.average().toFloat()
            }
        }
        if (avgFuel > 0) lapsFuel = p.fuelLevel / avgFuel
        fuelAtLapStart = p.fuelLevel
        pitThisLap = false

        // do kraja
        val togo = lapsToGo(p)
        if (p.totalLaps > 0) {
            when {
                togo == 1 && !finalAnnounced -> { finalAnnounced = true; parts += "Posljednji krug, daj sve!" }
                togo in 2..5 -> parts += "Još ${krugova(togo)} do kraja."
                !halfAnnounced && p.totalLaps >= 6 && lap - 1 >= p.totalLaps / 2 -> { halfAnnounced = true; parts += "Pola trke je za nama." }
            }
        }

        val box = evaluateBox(p)
        if (box != null) {
            say("Box, box! Ulazi u box na kraju ovog kruga. $box", urgent = true)
            if (parts.isNotEmpty()) say(parts.joinToString(" "))
        } else if (parts.isNotEmpty()) say(parts.joinToString(" "))

        resetLapCounters()
    }

    /** Vraća razlog za box ako treba ući ovaj krug (gorivo ili guma neće izdržati još jedan krug). */
    private fun evaluateBox(p: GT7Packet): String? {
        boxReason = null; boxReminderDone = false
        if (!longRace(p)) return null
        val togo = lapsToGo(p)
        if (togo <= 1) return null
        var reason: String? = null
        if (avgFuel > 0 && lapsFuel < 2.0f && lapsFuel < togo) reason = "Gorivo je pri kraju."
        if (reason == null) {
            for (i in 0..3) {
                val perLap = if (lastLapWear[i] > 0.1) lastLapWear[i] else 100.0 / tyreLife()
                val lapsLeft = wear[i] / perLap
                if (lapsLeft < 2.0 && lapsLeft < togo) { reason = "${TYRE[i]} guma neće izdržati još jedan krug."; break }
            }
        }
        if (reason != null) { boxReason = reason; return reason }
        // najava unaprijed
        val fuelSoon = avgFuel > 0 && lapsFuel < 3.0f && lapsFuel < togo
        val tyreSoon = (0..3).any {
            val perLap = if (lastLapWear[it] > 0.1) lastLapWear[it] else 100.0 / tyreLife()
            wear[it] / perLap < 3.0 && wear[it] / perLap < togo
        }
        if (fuelSoon || tyreSoon) throttled("boxsoon", 60_000) {
            say("Pripremi se, box u sljedećem krugu. ${if (fuelSoon) "Gorivo" else "Gume"} su na izmaku.")
        }
        return null
    }

    // ------------------------------------------------------------------ periodične informacije
    private class Info(val key: String, val repeatMs: Long, val text: () -> String?)

    private fun periodic(p: GT7Packet) {
        val interval = settings.infoIntervalSec * 1000L
        if (interval <= 0) return
        val t = now()
        if (t - lastPeriodicAt < interval || speaker.idleMs() < interval * 0.6) return
        lastPeriodicAt = t

        val infos = buildInfos(p)
        val pick = infos
            .filter { t - (lastSaid[it.key] ?: 0L) >= it.repeatMs }
            .mapNotNull { info -> info.text()?.let { info to it } }
            .minByOrNull { lastSaid[it.first.key] ?: 0L }
            ?: return
        lastSaid[pick.first.key] = t
        say(pick.second)
    }

    private fun buildInfos(p: GT7Packet): List<Info> {
        val togo = lapsToGo(p)
        val temps = floatArrayOf(p.tyreTempFL, p.tyreTempFR, p.tyreTempRL, p.tyreTempRR)
        return listOf(
            Info("box", 15_000) { boxReason?.let { "Box, box! $it" } },
            Info("pos", 30_000) { if (p.preRacePosition > 0) "Trenutno si na poziciji ${p.preRacePosition}." else null },
            Info("laps", 35_000) {
                when {
                    p.totalLaps <= 0 -> null
                    togo == 1 -> "Posljednji krug, daj sve!"
                    else -> "Još ${krugova(togo)} do kraja."
                }
            },
            Info("fuel", 45_000) {
                when {
                    avgFuel > 0 && lapsFuel >= 0 && p.totalLaps > 0 -> {
                        val margin = lapsFuel - togo
                        "Gorivo za ${dec(lapsFuel)} krugova. " + when {
                            margin < 0 -> "Nedovoljno do kraja, planiraj box."
                            margin < 0.6f -> "Na granici si, štedi gorivo."
                            else -> "Imaš dovoljno do kraja."
                        }
                    }
                    avgFuel > 0 && lapsFuel >= 0 -> "Gorivo za ${dec(lapsFuel)} krugova."
                    p.fuelCapacity > 0 && p.lapCount >= 2 -> "Gorivo je na ${(p.fuelLevel / p.fuelCapacity * 100).toInt()} posto."
                    else -> null
                }
            },
            Info("tyres", 40_000) {
                val i = (0..3).minBy { wear[it] }
                when {
                    wear[i] > 85 -> "Gume su u odličnom stanju."
                    else -> "${TYRE[i]} guma je najistrošenija, još ${wear[i].toInt()} posto."
                }
            },
            Info("temps", 50_000) {
                val avg = temps.average()
                when {
                    temps.any { it >= settings.tyreHotC } -> "Gume su vruće, smiri malo tempo u zavojima."
                    avg <= settings.tyreColdC.toDouble() -> "Gume su još hladne, zagrij ih postepeno."
                    else -> "Temperatura guma je optimalna."
                }
            },
            Info("pace", 45_000) {
                when {
                    lapTimes.size >= 3 && lapTimes.takeLast(3).let { it.max() - it.min() } < 500 ->
                        "Vrlo si konzistentan, krugovi u razmaku manjem od pola sekunde."
                    lapTimes.isNotEmpty() && bestMs > 0 ->
                        "Zadnji krug ${spokenTime(lapTimes.last())}, najbolji ${spokenTime(bestMs)}."
                    else -> null
                }
            },
            Info("encourage", 50_000) {
                if (p.lapCount >= 2 && lockups == 0 && slides <= 1) {
                    listOf("Ritam ti je odličan, samo nastavi.", "Odlično ti ide, samo vozi dalje.", "Čista vožnja, samo tako.")[rotation++ % 3]
                } else null
            },
            Info("tip", 40_000) {
                val f = max(1, frames).toFloat()
                when {
                    limiterFrames > 180 -> "Mijenjaj brzinu ranije, udaraš u limiter."
                    tcsFrames / f > 0.05f -> "Kontrola proklizavanja često radi, budi nježniji s gasom na izlazu iz zavoja."
                    overlapFrames / f > 0.02f -> "Pazi, istovremeno pritišćeš gas i kočnicu."
                    lockups >= 2 -> "Blokiraš kotače. Kočenje počni malo ranije i blaže."
                    avgFuel > 0 && p.totalLaps > 0 && lapsFuel - togo in 0f..0.6f -> "Štedi gorivo: otpusti gas malo prije tačke kočenja."
                    else -> null
                }
            },
            Info("top", 90_000) { if (topSpeed > 60) "Najveća brzina u ovom krugu ${topSpeed.toInt()} kilometara na sat." else null },
            Info("engine", 120_000) { if (p.waterTemp > 110) "Temperatura motora je visoka, pazi." else null },
        )
    }

    companion object {
        fun formatLap(ms: Int): String =
            if (ms <= 0) "--:--.---" else "%d:%02d.%03d".format(ms / 60000, (ms / 1000) % 60, ms % 1000)

        fun spokenTime(ms: Int): String {
            val m = ms / 60000; val s = (ms / 1000) % 60; val d = (ms % 1000) / 100
            return if (m > 0) "$m minut $s,$d" else "$s,$d sekundi"
        }

        fun spokenDelta(ms: Int): String = "${ms / 1000},${(ms % 1000) / 100} sekundi"
    }
}
