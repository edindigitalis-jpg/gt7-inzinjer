package ba.gt7.inzinjer

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlin.math.abs

/** Postavke glasovnih uputa. */
data class EngineerSettings(
    var voiceEnabled: Boolean = true,
    var lapCallouts: Boolean = true,
    var fuelCallouts: Boolean = true,
    var tyreCallouts: Boolean = true,
    var lockupCallouts: Boolean = true,
    var tyreHotC: Float = 100f,
    var tyreColdC: Float = 50f,
)

/**
 * "Trkački inženjer": prati pakete i izgovara upute (krug, gorivo, gume, blokiranje kotača...).
 * Takođe računa izvedene podatke za prikaz (potrošnja po krugu, preostali krugovi).
 */
class RaceEngineer(context: Context, val settings: EngineerSettings) : TextToSpeech.OnInitListener {
    private val tts = TextToSpeech(context.applicationContext, this)
    private var ttsReady = false

    // Stanje trke
    private var lastLap = -1
    private var bestKnownMs = -1
    private var fuelAtLapStart = -1f
    private val fuelPerLap = ArrayList<Float>()
    private var finalLapAnnounced = false
    private val lastAlert = HashMap<String, Long>()
    private val tyreState = IntArray(4) // -1 hladna, 0 ok, 1 vruća

    // Izvedeni podaci za UI
    @Volatile var avgFuelPerLap: Float = 0f; private set
    @Volatile var lapsOfFuelLeft: Float = -1f; private set
    @Volatile var lastLapDeltaMs: Int? = null; private set

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val candidates = listOf(Locale("bs", "BA"), Locale("hr", "HR"), Locale("sr", "RS"))
        val loc = candidates.firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
        if (loc != null) tts.language = loc
        tts.setSpeechRate(1.1f)
        ttsReady = true
    }

    fun say(text: String, urgent: Boolean = false) {
        if (!settings.voiceEnabled || !ttsReady) return
        tts.speak(text, if (urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, text.hashCode().toString())
    }

    private fun throttled(key: String, cooldownMs: Long, block: () -> Unit) {
        val now = System.currentTimeMillis()
        if (now - (lastAlert[key] ?: 0L) >= cooldownMs) { lastAlert[key] = now; block() }
    }

    fun reset() {
        lastLap = -1; bestKnownMs = -1; fuelAtLapStart = -1f; fuelPerLap.clear()
        finalLapAnnounced = false; tyreState.fill(0); lastLapDeltaMs = null
        avgFuelPerLap = 0f; lapsOfFuelLeft = -1f
    }

    fun onPacket(p: GT7Packet) {
        if (p.paused() || p.loading()) return

        // Novi događaj / restart trke
        if (lastLap > 0 && p.lapCount == 0) reset()

        if (p.lapCount != lastLap) {
            onLapChange(lastLap, p)
            lastLap = p.lapCount
        }

        if (p.fuelCapacity > 0 && avgFuelPerLap > 0) lapsOfFuelLeft = p.fuelLevel / avgFuelPerLap

        if (p.onTrack() && p.lapCount >= 1) {
            if (settings.tyreCallouts) checkTyres(p)
            if (settings.lockupCallouts) checkLockup(p)
        }
    }

    private fun onLapChange(prev: Int, p: GT7Packet) {
        val lap = p.lapCount
        // Start trke
        if (prev <= 0 && lap == 1) {
            fuelAtLapStart = p.fuelLevel
            val pos = if (p.preRacePosition > 0) " Krećeš sa ${p.preRacePosition}. pozicije od ${p.numCarsPreRace}." else ""
            say("Start!$pos", urgent = true)
            return
        }
        if (prev < 1 || lap != prev + 1) { fuelAtLapStart = p.fuelLevel; return }

        // Završen krug
        val parts = ArrayList<String>()
        val t = p.lastLapMs
        if (settings.lapCallouts && t > 0) {
            parts += "Krug ${prev}. ${spokenTime(t)}."
            if (bestKnownMs > 0) {
                val delta = t - bestKnownMs
                lastLapDeltaMs = delta
                parts += if (delta < 0) "Novi najbolji krug, brži za ${spokenDelta(-delta)}." else "${spokenDelta(delta)} sporije od najboljeg."
            }
        }
        if (t > 0 && (bestKnownMs <= 0 || t < bestKnownMs)) bestKnownMs = t

        // Gorivo
        if (fuelAtLapStart > 0 && p.fuelCapacity > 0) {
            val used = fuelAtLapStart - p.fuelLevel
            if (used > 0.01f) {
                fuelPerLap += used
                if (fuelPerLap.size > 5) fuelPerLap.removeAt(0)
                avgFuelPerLap = fuelPerLap.average().toFloat()
                lapsOfFuelLeft = p.fuelLevel / avgFuelPerLap
                if (settings.fuelCallouts) {
                    val left = lapsOfFuelLeft
                    val lapsToGo = if (p.totalLaps > 0) p.totalLaps - lap + 1 else -1
                    parts += "Gorivo za ${"%.1f".format(left).replace('.', ',')} krugova."
                    if (lapsToGo > 0 && left < lapsToGo) {
                        parts += "Pažnja, gorivo neće biti dovoljno do kraja. Nedostaje ${"%.1f".format(lapsToGo - left).replace('.', ',')} krugova."
                    } else if (lapsToGo > 0 && left - lapsToGo < 0.5f) {
                        parts += "Gorivo je na granici, štedi."
                    }
                }
            }
        }
        fuelAtLapStart = p.fuelLevel

        if (p.totalLaps > 0 && lap == p.totalLaps && !finalLapAnnounced) {
            finalLapAnnounced = true
            parts += "Posljednji krug!"
        } else if (p.totalLaps > 0 && lap <= p.totalLaps) {
            val left = p.totalLaps - lap + 1
            if (left in 2..3) parts += "Još $left kruga."
        }
        if (parts.isNotEmpty()) say(parts.joinToString(" "))
    }

    private val tyreNames = arrayOf("prednja lijeva", "prednja desna", "zadnja lijeva", "zadnja desna")

    private fun checkTyres(p: GT7Packet) {
        val temps = floatArrayOf(p.tyreTempFL, p.tyreTempFR, p.tyreTempRL, p.tyreTempRR)
        for (i in 0..3) {
            val t = temps[i]
            val newState = when {
                t >= settings.tyreHotC -> 1
                t <= settings.tyreColdC && p.lapCount >= 2 -> -1
                t < settings.tyreHotC - 5 && t > settings.tyreColdC + 5 -> 0
                else -> tyreState[i] // histereza
            }
            if (newState != tyreState[i]) {
                tyreState[i] = newState
                when (newState) {
                    1 -> throttled("hot$i", 30_000) { say("Guma ${tyreNames[i]} se pregrijava, ${t.toInt()} stepeni.") }
                    -1 -> throttled("cold$i", 60_000) { say("Guma ${tyreNames[i]} je hladna.") }
                }
            }
        }
    }

    private fun checkLockup(p: GT7Packet) {
        if (p.brake < 150 || p.speedMs < 15f) return
        for (i in 0..1) {
            val wheel = abs(p.wheelRps[i]) * p.tyreRadius[i]
            if (p.tyreRadius[i] > 0 && wheel < p.speedMs * 0.7f) {
                throttled("lock", 20_000) { say("Blokiraš prednje kotače.") }
                return
            }
        }
    }

    fun shutdown() { tts.stop(); tts.shutdown() }

    companion object {
        fun formatLap(ms: Int): String {
            if (ms <= 0) return "--:--.---"
            return "%d:%02d.%03d".format(ms / 60000, (ms / 1000) % 60, ms % 1000)
        }

        fun spokenTime(ms: Int): String {
            val m = ms / 60000
            val s = (ms / 1000) % 60
            val tenths = (ms % 1000) / 100
            val sec = "$s,$tenths"
            return if (m > 0) "$m ${if (m == 1) "minut" else "minute"} $sec" else "$sec sekundi"
        }

        fun spokenDelta(ms: Int): String {
            val s = ms / 1000
            val tenths = (ms % 1000) / 100
            return "$s,$tenths sekundi"
        }
    }
}
