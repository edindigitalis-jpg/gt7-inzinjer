package ba.gt7.inzinjer

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private lateinit var engineer: RaceEngineer
    private lateinit var client: TelemetryClient
    private val latest = MutableStateFlow<GT7Packet?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = getSharedPreferences("gt7", Context.MODE_PRIVATE)
        val settings = EngineerSettings(
            voiceEnabled = prefs.getBoolean("voice", true),
            tyreHotC = prefs.getFloat("hot", 100f),
            tyreColdC = prefs.getFloat("cold", 50f),
        )
        engineer = RaceEngineer(this, settings)
        client = TelemetryClient { p -> engineer.onPacket(p); latest.value = p }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFF3B30))) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF0E0F12)) {
                    var ip by remember { mutableStateOf(prefs.getString("ip", "") ?: "") }
                    var voice by remember { mutableStateOf(settings.voiceEnabled) }
                    val state by client.state.collectAsStateWithLifecycle()
                    val psIp by client.psAddress.collectAsStateWithLifecycle()
                    val p by latest.collectAsStateWithLifecycle()

                    Column(Modifier.fillMaxSize().padding(12.dp).verticalScroll(rememberScrollState())) {
                        ConnectionBar(
                            ip = ip, onIp = { ip = it }, state = state, psIp = psIp, voice = voice,
                            onVoice = {
                                voice = it; settings.voiceEnabled = it
                                prefs.edit().putBoolean("voice", it).apply()
                            },
                            onConnect = {
                                prefs.edit().putString("ip", ip).apply()
                                engineer.reset()
                                client.start(lifecycleScope, ip)
                                engineer.say(if (ip.isBlank()) "Tražim konzolu." else "Povezujem se.")
                            },
                            onStop = { client.stop() },
                        )
                        Spacer(Modifier.height(12.dp))
                        Dashboard(p, engineer)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        client.stop()
        engineer.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun ConnectionBar(
    ip: String, onIp: (String) -> Unit, state: ConnState, psIp: String?,
    voice: Boolean, onVoice: (Boolean) -> Unit, onConnect: () -> Unit, onStop: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = ip, onValueChange = onIp, singleLine = true,
                label = { Text("IP adresa PS4 (prazno = auto)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            if (state == ConnState.STOPPED) Button(onClick = onConnect) { Text("Poveži") }
            else OutlinedButton(onClick = onStop) { Text("Stop") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (txt, col) = when (state) {
                ConnState.STOPPED -> "Nije povezano" to Color.Gray
                ConnState.SEARCHING -> "Čekam podatke… (pokreni vožnju u GT7)" to Color(0xFFFFCC00)
                ConnState.CONNECTED -> "Povezano: ${psIp ?: ""}" to Color(0xFF34C759)
                ConnState.NO_DATA -> "Nema podataka (meni / pauza?)" to Color(0xFFFF9500)
            }
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(col))
            Spacer(Modifier.width(6.dp))
            Text(txt, color = col, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text("Glas", fontSize = 13.sp); Spacer(Modifier.width(4.dp))
            Switch(checked = voice, onCheckedChange = onVoice)
        }
    }
}

@Composable
private fun Dashboard(p: GT7Packet?, eng: RaceEngineer) {
    if (p == null) {
        Text(
            "1. Telefon i PS4 moraju biti na istoj Wi-Fi mreži.\n" +
                "2. Upiši IP adresu konzole (PS4: Postavke → Mreža → Pregled statusa veze) ili ostavi prazno.\n" +
                "3. Pritisni Poveži i uđi u vožnju u Gran Turismo 7.",
            color = Color.LightGray, fontSize = 15.sp,
        )
        return
    }
    val mono = FontFamily.Monospace
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("${p.speedKmh().toInt()}", fontSize = 72.sp, fontWeight = FontWeight.Bold, fontFamily = mono)
            Text("km/h", color = Color.Gray)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val g = when (p.currentGear) { 0 -> "R"; 15 -> "N"; else -> p.currentGear.toString() }
            Text(g, fontSize = 72.sp, fontWeight = FontWeight.Bold, fontFamily = mono,
                color = if (p.revLimiter()) Color(0xFFFF3B30) else Color.White)
            val sg = if (p.suggestedGear in 1..14) "pred. ${p.suggestedGear}" else " "
            Text(sg, color = Color.Gray, fontSize = 12.sp)
        }
    }
    RpmBar(p)
    Spacer(Modifier.height(8.dp))
    Pedal("Gas", p.throttle / 255f, Color(0xFF34C759))
    Pedal("Kočnica", p.brake / 255f, Color(0xFFFF3B30))
    Spacer(Modifier.height(12.dp))

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("Krug", if (p.totalLaps > 0) "${p.lapCount}/${p.totalLaps}" else "${p.lapCount}", Modifier.weight(1f))
        Tile("Start poz.", if (p.preRacePosition > 0) "${p.preRacePosition}/${p.numCarsPreRace}" else "–", Modifier.weight(1f))
        val tod = p.timeOfDayMs / 1000
        Tile("Doba dana", "%02d:%02d".format(tod / 3600 % 24, tod / 60 % 60), Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("Najbolji", RaceEngineer.formatLap(p.bestLapMs), Modifier.weight(1f))
        Tile("Zadnji", RaceEngineer.formatLap(p.lastLapMs), Modifier.weight(1f))
        val d = eng.lastLapDeltaMs
        Tile("Razlika", d?.let { (if (it >= 0) "+" else "−") + "%.3f".format(kotlin.math.abs(it) / 1000f) } ?: "–",
            Modifier.weight(1f), if (d != null && d < 0) Color(0xFF34C759) else Color.White)
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val pct = if (p.fuelCapacity > 0) (p.fuelLevel / p.fuelCapacity * 100).toInt() else 0
        Tile("Gorivo", "$pct %", Modifier.weight(1f), if (pct < 15) Color(0xFFFF3B30) else Color.White)
        Tile("Potrošnja/krug", if (eng.avgFuelPerLap > 0) "%.1f".format(eng.avgFuelPerLap) else "–", Modifier.weight(1f))
        Tile("Krugova goriva", if (eng.lapsOfFuelLeft >= 0) "%.1f".format(eng.lapsOfFuelLeft) else "–", Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    Text("Temperatura guma (°C)", color = Color.Gray, fontSize = 13.sp)
    Spacer(Modifier.height(4.dp))
    val hot = eng.settings.tyreHotC; val cold = eng.settings.tyreColdC
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TyreTile("PL", p.tyreTempFL, cold, hot, Modifier.weight(1f)); TyreTile("PD", p.tyreTempFR, cold, hot, Modifier.weight(1f))
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TyreTile("ZL", p.tyreTempRL, cold, hot, Modifier.weight(1f)); TyreTile("ZD", p.tyreTempRR, cold, hot, Modifier.weight(1f))
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tile("Voda", "${p.waterTemp.toInt()}°", Modifier.weight(1f))
        Tile("Ulje", "${p.oilTemp.toInt()}°", Modifier.weight(1f))
        Tile("Turbo", if (p.boost > -0.99f) "%.2f".format(p.boost) else "–", Modifier.weight(1f))
        Tile("TCS/ASM", ((if (p.tcsActive()) "TCS " else "") + (if (p.asmActive()) "ASM" else "")).ifEmpty { "–" }, Modifier.weight(1f))
    }
}

@Composable
private fun RpmBar(p: GT7Packet) {
    val max = if (p.maxAlertRpm > 0) p.maxAlertRpm.toFloat() else 9000f
    val frac = (p.rpm / max).coerceIn(0f, 1f)
    val col = when {
        p.rpm >= max -> Color(0xFFFF3B30)
        p.minAlertRpm > 0 && p.rpm >= p.minAlertRpm -> Color(0xFFFFCC00)
        else -> Color(0xFF0A84FF)
    }
    Box(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF2C2C2E))) {
        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(col))
        Text("${p.rpm.toInt()} o/min", Modifier.align(Alignment.Center), fontSize = 12.sp)
    }
}

@Composable
private fun Pedal(label: String, v: Float, c: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, Modifier.width(70.dp), fontSize = 12.sp, color = Color.Gray)
        Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF2C2C2E))) {
            Box(Modifier.fillMaxWidth(v.coerceIn(0f, 1f)).fillMaxHeight().background(c))
        }
    }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier = Modifier, color: Color = Color.White) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF1C1C1E)).padding(8.dp)) {
        Text(label, fontSize = 11.sp, color = Color.Gray)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, color = color)
    }
}

@Composable
private fun TyreTile(label: String, t: Float, cold: Float, hot: Float, modifier: Modifier) {
    val bg = when {
        t >= hot -> Color(0xFFB3261E)
        t <= cold -> Color(0xFF1E4FB3)
        else -> Color(0xFF1F6F3A)
    }
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 12.sp)
        Text("${t.toInt()}", fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}
