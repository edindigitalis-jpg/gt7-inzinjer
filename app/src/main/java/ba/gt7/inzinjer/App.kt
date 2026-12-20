package ba.gt7.inzinjer

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Hub.init(this)
    }
}

/** Telemetrija, inženjer i glas žive na nivou aplikacije – veza se ne prekida kad se ekran ponovo iscrta. */
object Hub {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var prefs: SharedPreferences; private set
    lateinit var speaker: Speaker; private set
    lateinit var engineer: RaceEngineer; private set
    lateinit var client: TelemetryClient; private set
    val settings = EngineerSettings()

    private val _dash = MutableStateFlow(Dash())
    val dash: StateFlow<Dash> = _dash

    val ip = MutableStateFlow("")
    val voice = MutableStateFlow(true)
    val radio = MutableStateFlow(true)
    val interval = MutableStateFlow(10)
    val tyreLife = MutableStateFlow(15)

    private var initialized = false

    fun init(ctx: Context) {
        if (initialized) return
        initialized = true
        prefs = ctx.getSharedPreferences("gt7", Context.MODE_PRIVATE)
        ip.value = prefs.getString("ip", "") ?: ""
        voice.value = prefs.getBoolean("voice", true)
        radio.value = prefs.getBoolean("radio", true)
        interval.value = prefs.getInt("interval", 10)
        tyreLife.value = prefs.getInt("tyreLife", 15)

        speaker = Speaker(ctx).also { it.enabled = voice.value; it.radioEffect = radio.value }
        settings.infoIntervalSec = interval.value
        settings.tyreLifeLaps = tyreLife.value
        engineer = RaceEngineer(speaker, settings) { _dash.value = it }
        client = TelemetryClient { p -> engineer.onPacket(p) }
    }

    fun connect(newIp: String) {
        ip.value = newIp
        prefs.edit().putString("ip", newIp).apply()
        engineer.reset()
        client.start(scope, newIp)
        speaker.say(if (newIp.isBlank()) "Radio provjera. Tražim konzolu." else "Radio provjera. Povezujem se.")
    }

    fun disconnect() = client.stop()

    fun setVoice(on: Boolean) { voice.value = on; speaker.enabled = on; prefs.edit().putBoolean("voice", on).apply() }
    fun setRadio(on: Boolean) {
        radio.value = on; speaker.radioEffect = on; prefs.edit().putBoolean("radio", on).apply()
        speaker.say(if (on) "Radio efekat uključen." else "Radio efekat isključen.")
    }
    fun cycleInterval() {
        val opts = listOf(5, 10, 15, 20, 30, 0)
        val next = opts[(opts.indexOf(interval.value) + 1) % opts.size]
        interval.value = next; settings.infoIntervalSec = next; prefs.edit().putInt("interval", next).apply()
    }
    fun changeTyreLife(delta: Int) {
        val v = (tyreLife.value + delta).coerceIn(2, 60)
        tyreLife.value = v; settings.tyreLifeLaps = v; prefs.edit().putInt("tyreLife", v).apply()
    }
    fun newTyres() { engineer.resetTyres(); speaker.say("Primljeno, nove gume.") }
}
