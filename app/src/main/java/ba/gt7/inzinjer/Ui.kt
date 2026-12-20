package ba.gt7.inzinjer

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.min

// ---------------------------------------------------------------- paleta
private val Bg = Color(0xFF07090D)
private val Card = Color(0xFF121722)
private val CardHi = Color(0xFF1A2130)
private val Line = Color(0xFF253047)
private val TextHi = Color(0xFFF4F6FA)
private val TextLo = Color(0xFF8B95A8)
private val Accent = Color(0xFFE10600)
private val Green = Color(0xFF22C55E)
private val Yellow = Color(0xFFFACC15)
private val Orange = Color(0xFFF97316)
private val Red = Color(0xFFEF4444)
private val Blue = Color(0xFF3B82F6)
private val Cyan = Color(0xFF22D3EE)

/** Faktor skaliranja: sve dimenzije se računaju iz veličine ekrana (osnova 840×390 dp). */
private val LocalScale = compositionLocalOf { 1f }

@Composable private fun d(v: Float): Dp = (v * LocalScale.current).dp
@Composable private fun t(v: Float): TextUnit = (v * LocalScale.current / LocalDensity.current.fontScale).sp

private val Mono = FontFamily.Monospace

fun wearColor(w: Float) = when {
    w > 60 -> Green
    w > 30 -> Yellow
    w > 10 -> Orange
    else -> Red
}

@Composable
fun GT7App() {
    BoxWithConstraints(Modifier.fillMaxSize().background(Bg)) {
        val s = min(maxWidth.value / 840f, maxHeight.value / 390f).coerceIn(0.6f, 2.2f)
        CompositionLocalProvider(LocalScale provides s) {
            Screen()
        }
    }
}

@Composable
private fun Screen() {
    val dash by Hub.dash.collectAsStateWithLifecycle()
    val state by Hub.client.state.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding().padding(horizontal = d(8f), vertical = d(6f)),
        verticalArrangement = Arrangement.spacedBy(d(6f)),
    ) {
        TopBar(state)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d(6f))) {
            TyrePanel(dash, Modifier.weight(0.95f).fillMaxHeight())
            CenterPanel(dash, state, Modifier.weight(1.3f).fillMaxHeight())
            RacePanel(dash, Modifier.weight(1f).fillMaxHeight())
        }
        RadioStrip(dash)
    }
}

// ---------------------------------------------------------------- gornja traka s kontrolama
@Composable
private fun TopBar(state: ConnState) {
    val ip by Hub.ip.collectAsStateWithLifecycle()
    val voice by Hub.voice.collectAsStateWithLifecycle()
    val radio by Hub.radio.collectAsStateWithLifecycle()
    val interval by Hub.interval.collectAsStateWithLifecycle()
    val tyreLife by Hub.tyreLife.collectAsStateWithLifecycle()
    val psIp by Hub.client.psAddress.collectAsStateWithLifecycle()
    val err by Hub.client.error.collectAsStateWithLifecycle()
    var ipText by remember(ip) { mutableStateOf(ip) }
    val focus = LocalFocusManager.current
    val h = d(36f)

    Row(Modifier.fillMaxWidth().height(h), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(d(6f))) {
        // status
        val (label, col) = when (state) {
            ConnState.STOPPED -> "ODSPOJENO" to TextLo
            ConnState.SEARCHING -> "ČEKAM GT7" to Yellow
            ConnState.CONNECTED -> "UŽIVO" to Green
            ConnState.NO_DATA -> "PAUZA" to Orange
            ConnState.ERROR -> "GREŠKA" to Red
        }
        Pill(Modifier.width(d(100f)).fillMaxHeight()) {
            val pulse = rememberInfiniteTransition(label = "p")
            val a by pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
            Box(Modifier.size(d(9f)).clip(RoundedCornerShape(50)).background(col.copy(alpha = if (state == ConnState.CONNECTED) a else 1f)))
            Spacer(Modifier.width(d(6f)))
            Column {
                Text(label, t(11f), col, FontWeight.Bold)
                val sub = when (state) {
                    ConnState.CONNECTED -> psIp ?: ""
                    ConnState.ERROR -> err
                    else -> "GT Inženjer"
                }
                Text(sub, t(8.5f), TextLo, maxLines = 1)
            }
        }
        // IP
        Pill(Modifier.width(d(130f)).fillMaxHeight()) {
            Text("IP", t(10f), TextLo, FontWeight.Bold)
            Spacer(Modifier.width(d(6f)))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (ipText.isEmpty()) Text("auto pretraga", t(12f), TextLo.copy(alpha = 0.6f))
                BasicTextField(
                    value = ipText, onValueChange = { v -> ipText = v.filter { it.isDigit() || it == '.' }.take(15) },
                    singleLine = true,
                    textStyle = TextStyle(color = TextHi, fontSize = t(13f), fontFamily = Mono),
                    cursorBrush = SolidColor(Accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); Hub.connect(ipText) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        // spoji / stop
        val running = state != ConnState.STOPPED && state != ConnState.ERROR
        ActionButton(if (running) "STOP" else "POVEŽI", if (running) CardHi else Accent, Modifier.width(d(76f)).fillMaxHeight()) {
            focus.clearFocus()
            if (running) Hub.disconnect() else Hub.connect(ipText)
        }
        Spacer(Modifier.weight(1f))
        Toggle("GLAS", voice, Modifier.fillMaxHeight()) { Hub.setVoice(!voice) }
        Toggle("RADIO", radio, Modifier.fillMaxHeight()) { Hub.setRadio(!radio) }
        Chip(Modifier.fillMaxHeight(), onClick = { Hub.cycleInterval() }) {
            Text("INFO", t(9f), TextLo, FontWeight.Bold)
            Spacer(Modifier.width(d(4f)))
            Text(if (interval == 0) "ISKLJ" else "${interval}s", t(12f), TextHi, FontWeight.Bold, family = Mono)
        }
        Pill(Modifier.fillMaxHeight(), pad = 2f) {
            SmallBtn("−") { Hub.changeTyreLife(-1) }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = d(4f))) {
                Text("GUME TRAJU", t(7.5f), TextLo, FontWeight.Bold)
                Text("${tyreLife} kr", t(12f), TextHi, FontWeight.Bold, family = Mono)
            }
            SmallBtn("+") { Hub.changeTyreLife(1) }
        }
        ActionButton("NOVE GUME", CardHi, Modifier.width(d(80f)).fillMaxHeight()) { Hub.newTyres() }
    }
}

// ---------------------------------------------------------------- gume
@Composable
private fun TyrePanel(dash: Dash, modifier: Modifier) {
    val p = dash.p
    val temps = if (p == null) FloatArray(4) else floatArrayOf(p.tyreTempFL, p.tyreTempFR, p.tyreTempRL, p.tyreTempRR)
    Panel(modifier) {
        Header("GUME", if (dash.slippery) "KLIZAVO" else "procjena", if (dash.slippery) Cyan else TextLo)
        Spacer(Modifier.height(d(4f)))
        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(d(5f))) {
            for (row in 0..1) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d(5f))) {
                    for (col in 0..1) {
                        val i = row * 2 + col
                        TyreTile(listOf("PL", "PD", "ZL", "ZD")[i], dash.wear[i], temps[i], dash.wearPerLap[i], p != null,
                            Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
        Spacer(Modifier.height(d(6f)))
        FuelBar(dash)
    }
}

@Composable
private fun TyreTile(name: String, wear: Float, temp: Float, perLap: Float, live: Boolean, modifier: Modifier) {
    val c = wearColor(wear)
    val tc = when {
        !live -> TextLo
        temp >= Hub.settings.tyreHotC -> Red
        temp <= Hub.settings.tyreColdC -> Blue
        else -> TextHi
    }
    Box(modifier.clip(RoundedCornerShape(d(10f))).background(Brush.verticalGradient(listOf(c.copy(alpha = 0.28f), c.copy(alpha = 0.10f))))
        .border(BorderStroke(d(1.5f), c.copy(alpha = 0.8f)), RoundedCornerShape(d(10f))).padding(d(6f))) {
        Text(name, t(10f), TextLo, FontWeight.Bold, modifier = Modifier.align(Alignment.TopStart))
        Text(if (live) "${temp.toInt()}°" else "–", t(11f), tc, FontWeight.Bold, family = Mono, modifier = Modifier.align(Alignment.TopEnd))
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${wear.toInt()}%", t(26f), c, FontWeight.Black, family = Mono)
            if (perLap > 0.05f) Text("−${"%.1f".format(perLap)}%/kr", t(8.5f), TextLo, family = Mono)
        }
        // traka stanja
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(d(4f)).clip(RoundedCornerShape(50)).background(Line)) {
            Box(Modifier.fillMaxWidth((wear / 100f).coerceIn(0f, 1f)).fillMaxHeight().background(c))
        }
    }
}

@Composable
private fun FuelBar(dash: Dash) {
    val p = dash.p
    val pct = if (p != null && p.fuelCapacity > 0) p.fuelLevel / p.fuelCapacity else 0f
    val c = when { pct > 0.3f -> Green; pct > 0.15f -> Yellow; pct > 0.07f -> Orange; else -> Red }
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("GORIVO", t(10f), TextLo, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(if (p != null) "${(pct * 100).toInt()}%" else "–", t(14f), TextHi, FontWeight.Bold, family = Mono)
        }
        Spacer(Modifier.height(d(3f)))
        Box(Modifier.fillMaxWidth().height(d(8f)).clip(RoundedCornerShape(50)).background(Line)) {
            Box(Modifier.fillMaxWidth(pct.coerceIn(0f, 1f)).fillMaxHeight().background(c))
        }
        Spacer(Modifier.height(d(3f)))
        Row {
            Text(if (dash.lapsOfFuel >= 0) "${"%.1f".format(dash.lapsOfFuel)} kr" else "– kr", t(11f), TextHi, family = Mono)
            Spacer(Modifier.weight(1f))
            Text(if (dash.avgFuelPerLap > 0) "${"%.2f".format(dash.avgFuelPerLap)} /kr" else "– /kr", t(11f), TextLo, family = Mono)
        }
    }
}

// ---------------------------------------------------------------- centar: brzina, stepen, obrtaji
@Composable
private fun CenterPanel(dash: Dash, state: ConnState, modifier: Modifier) {
    val p = dash.p
    Panel(modifier) {
        ShiftLights(p, Modifier.fillMaxWidth().height(d(16f)))
        Spacer(Modifier.height(d(4f)))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (p == null || state == ConnState.STOPPED) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("GT7 INŽENJER", t(22f), TextHi, FontWeight.Black)
                    Spacer(Modifier.height(d(6f)))
                    Text("Telefon i PS4 na istoj Wi-Fi mreži.\nUpiši IP konzole ili ostavi prazno,\npritisni POVEŽI i uđi u vožnju.",
                        t(12f), TextLo, align = TextAlign.Center)
                }
            } else {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${p.speedKmh().toInt()}", t(86f), TextHi, FontWeight.Black, family = Mono, lineHeight = t(86f))
                        Text("KM/H", t(11f), TextLo, FontWeight.Bold)
                    }
                    val g = when (p.currentGear) { 0 -> "R"; 15 -> "N"; else -> p.currentGear.toString() }
                    val shiftNow = p.suggestedGear in 1..14 && p.suggestedGear != p.currentGear
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(d(78f)).clip(RoundedCornerShape(d(14f)))
                            .background(if (p.revLimiter()) Accent else CardHi)
                            .border(BorderStroke(d(1.5f), Line), RoundedCornerShape(d(14f))),
                            contentAlignment = Alignment.Center) {
                            Text(g, t(54f), TextHi, FontWeight.Black, family = Mono)
                        }
                        Spacer(Modifier.height(d(3f)))
                        Text(if (shiftNow) "PREPORUKA ${p.suggestedGear}" else "STEPEN", t(9f), if (shiftNow) Yellow else TextLo, FontWeight.Bold)
                    }
                }
            }
        }
        Text("${p?.rpm?.toInt() ?: 0} o/min", t(10f), TextLo, family = Mono, modifier = Modifier.align(Alignment.End))
        Spacer(Modifier.height(d(2f)))
        PedalBar("GAS", (p?.throttle ?: 0) / 255f, Green)
        Spacer(Modifier.height(d(4f)))
        PedalBar("KOČ", (p?.brake ?: 0) / 255f, Red)
        Spacer(Modifier.height(d(5f)))
        Row(horizontalArrangement = Arrangement.spacedBy(d(5f))) {
            Badge("TCS", p?.tcsActive() == true, Yellow)
            Badge("ASM", p?.asmActive() == true, Cyan)
            Badge("LIMITER", p?.revLimiter() == true, Red)
            Spacer(Modifier.weight(1f))
            Text("VODA ${p?.waterTemp?.toInt() ?: 0}°  ULJE ${p?.oilTemp?.toInt() ?: 0}°", t(9.5f), TextLo, family = Mono)
        }
    }
}

@Composable
private fun ShiftLights(p: GT7Packet?, modifier: Modifier) {
    val blink = rememberInfiniteTransition(label = "b")
    val on by blink.animateFloat(0f, 1f, infiniteRepeatable(tween(120), RepeatMode.Reverse), label = "o")
    Canvas(modifier) {
        val n = 15
        val gap = size.width * 0.008f
        val w = (size.width - gap * (n - 1)) / n
        val max = if (p != null && p.maxAlertRpm > 0) p.maxAlertRpm.toFloat() else 9000f
        val start = if (p != null && p.minAlertRpm > 0) p.minAlertRpm * 0.8f else max * 0.6f
        val frac = if (p == null) 0f else ((p.rpm - start) / (max - start)).coerceIn(0f, 1f)
        val lit = (frac * n).toInt()
        val limiter = p != null && p.rpm >= max
        for (i in 0 until n) {
            val base = when { i < 5 -> Green; i < 10 -> Red; else -> Blue }
            val isOn = if (limiter) on > 0.5f else i < lit
            drawRoundRect(
                color = if (isOn) base else base.copy(alpha = 0.12f),
                topLeft = Offset(i * (w + gap), 0f), size = Size(w, size.height),
                cornerRadius = CornerRadius(size.height / 2.5f),
            )
        }
    }
}

@Composable
private fun PedalBar(label: String, v: Float, c: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, t(9f), TextLo, FontWeight.Bold, modifier = Modifier.width(d(30f)))
        Box(Modifier.weight(1f).height(d(9f)).clip(RoundedCornerShape(50)).background(Line)) {
            Box(Modifier.fillMaxWidth(v.coerceIn(0f, 1f)).fillMaxHeight().background(c))
        }
    }
}

@Composable
private fun Badge(label: String, active: Boolean, c: Color) {
    Box(Modifier.clip(RoundedCornerShape(d(5f))).background(if (active) c else CardHi).padding(horizontal = d(6f), vertical = d(2f))) {
        Text(label, t(9f), if (active) Bg else TextLo, FontWeight.Bold)
    }
}

// ---------------------------------------------------------------- desni panel: trka
@Composable
private fun RacePanel(dash: Dash, modifier: Modifier) {
    val p = dash.p
    Panel(modifier) {
        Header("TRKA", if (p != null && p.totalLaps > 0) "${p.totalLaps} kr" else "", TextLo)
        Spacer(Modifier.height(d(4f)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(d(5f))) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(d(5f))) {
                Stat("POZICIJA", if (dash.position > 0) "P${dash.position}" else "–",
                    if (p != null && p.numCarsPreRace > 0) "/${p.numCarsPreRace}" else "", Modifier.weight(1f), big = true)
                val lap = p?.lapCount ?: 0
                Stat("KRUG", if (p != null) "$lap" else "–", if (p != null && p.totalLaps > 0) "/${p.totalLaps}" else "",
                    Modifier.weight(1f), big = true)
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(d(5f))) {
                Stat("NAJBOLJI", RaceEngineer.formatLap(p?.bestLapMs ?: 0), "", Modifier.weight(1f), color = Cyan)
                Stat("ZADNJI", RaceEngineer.formatLap(p?.lastLapMs ?: 0), "", Modifier.weight(1f))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(d(5f))) {
                val dl = dash.lastDeltaMs
                Stat("RAZLIKA", dl?.let { (if (it >= 0) "+" else "−") + "%.3f".format(kotlin.math.abs(it) / 1000f) } ?: "–", "",
                    Modifier.weight(1f), color = when { dl == null -> TextHi; dl < 0 -> Green; else -> Orange })
                val togo = if (p != null && p.totalLaps > 0) (p.totalLaps - p.lapCount + 1).coerceAtLeast(0) else -1
                Stat("DO KRAJA", if (togo >= 0) "$togo" else "–", if (togo >= 0) "kr" else "", Modifier.weight(1f))
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(d(5f))) {
                Stat("MAX BRZINA", if (dash.topSpeedLap > 0) "${dash.topSpeedLap}" else "–", "km/h", Modifier.weight(1f))
                val tod = (p?.timeOfDayMs ?: 0) / 1000
                Stat("DOBA DANA", if (p != null) "%02d:%02d".format(tod / 3600 % 24, tod / 60 % 60) else "–", "", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, suffix: String, modifier: Modifier, big: Boolean = false, color: Color = TextHi) {
    Column(modifier.fillMaxHeight().clip(RoundedCornerShape(d(8f))).background(CardHi).padding(horizontal = d(7f), vertical = d(4f)),
        verticalArrangement = Arrangement.Center) {
        Text(label, t(8.5f), TextLo, FontWeight.Bold)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, t(if (big) 22f else 15f), color, FontWeight.Bold, family = Mono, maxLines = 1)
            if (suffix.isNotEmpty()) Text(suffix, t(10f), TextLo, family = Mono, modifier = Modifier.padding(start = d(2f), bottom = d(2f)))
        }
    }
}

// ---------------------------------------------------------------- donja traka: radio poruke / BOX
@Composable
private fun RadioStrip(dash: Dash) {
    val msg by Hub.speaker.lastMessage.collectAsStateWithLifecycle()
    val box = dash.box
    val blink = rememberInfiniteTransition(label = "box")
    val a by blink.animateFloat(0.55f, 1f, infiniteRepeatable(tween(450), RepeatMode.Reverse), label = "ba")
    Row(Modifier.fillMaxWidth().height(d(30f)).clip(RoundedCornerShape(d(8f)))
        .background(if (box != null) Accent.copy(alpha = a) else Card)
        .border(BorderStroke(d(1f), if (box != null) Accent else Line), RoundedCornerShape(d(8f)))
        .padding(horizontal = d(10f)), verticalAlignment = Alignment.CenterVertically) {
        if (box != null) {
            Text("BOX BOX", t(15f), TextHi, FontWeight.Black)
            Spacer(Modifier.width(d(10f)))
            Text(box, t(12f), TextHi, FontWeight.SemiBold, maxLines = 1)
        } else {
            Text("RADIO", t(10f), Accent, FontWeight.Black)
            Spacer(Modifier.width(d(8f)))
            Text(if (msg.isBlank()) "Inženjer čeka vezu…" else msg, t(12f), TextHi, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------- osnovni elementi
@Composable
private fun Text(
    text: String, size: TextUnit, color: Color, weight: FontWeight = FontWeight.Normal,
    family: FontFamily? = null, maxLines: Int = Int.MAX_VALUE, align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified, modifier: Modifier = Modifier,
) = androidx.compose.material3.Text(
    text, modifier, color = color, fontSize = size, fontWeight = weight, fontFamily = family,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = align, lineHeight = lineHeight, softWrap = maxLines != 1,
)

@Composable
private fun Panel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(d(12f))).background(Card)
        .border(BorderStroke(d(1f), Line), RoundedCornerShape(d(12f))).padding(d(8f)), content = content)
}

@Composable
private fun Header(title: String, right: String, rightColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(d(3f)).height(d(12f)).background(Accent))
        Spacer(Modifier.width(d(5f)))
        Text(title, t(11f), TextHi, FontWeight.Black)
        Spacer(Modifier.weight(1f))
        Text(right, t(9f), rightColor, FontWeight.Bold)
    }
}

@Composable
private fun Pill(modifier: Modifier, pad: Float = 8f, content: @Composable RowScope.() -> Unit) {
    Row(modifier.clip(RoundedCornerShape(d(9f))).background(Card).border(BorderStroke(d(1f), Line), RoundedCornerShape(d(9f)))
        .padding(horizontal = d(pad)), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun Chip(modifier: Modifier, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(modifier.clip(RoundedCornerShape(d(9f))).background(Card).border(BorderStroke(d(1f), Line), RoundedCornerShape(d(9f)))
        .clickable(onClick = onClick).padding(horizontal = d(8f)), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun Toggle(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(d(9f))).background(if (on) Accent.copy(alpha = 0.18f) else Card)
        .border(BorderStroke(d(1f), if (on) Accent else Line), RoundedCornerShape(d(9f)))
        .clickable(onClick = onClick).padding(horizontal = d(8f)), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(d(8f)).clip(RoundedCornerShape(50)).background(if (on) Accent else TextLo.copy(alpha = 0.4f)))
        Spacer(Modifier.width(d(5f)))
        Text(label, t(11f), if (on) TextHi else TextLo, FontWeight.Bold)
    }
}

@Composable
private fun SmallBtn(label: String, onClick: () -> Unit) {
    Box(Modifier.size(d(28f)).clip(RoundedCornerShape(d(7f))).background(CardHi).clickable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(label, t(16f), TextHi, FontWeight.Bold)
    }
}

@Composable
private fun ActionButton(label: String, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(d(9f))).background(bg).border(BorderStroke(d(1f), if (bg == Accent) Accent else Line), RoundedCornerShape(d(9f)))
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, t(11.5f), TextHi, FontWeight.Black)
    }
}
