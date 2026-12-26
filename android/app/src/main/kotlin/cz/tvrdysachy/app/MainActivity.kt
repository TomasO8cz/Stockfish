package cz.tvrdysachy.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.tvrdysachy.core.*
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Root(vm) }
    }
}

@Composable
fun Root(vm: GameViewModel) {
    BackHandler(vm.screen != Screen.HOME) { vm.go(Screen.HOME) }
    val scrolls = vm.screen == Screen.HOME || vm.screen == Screen.ONLINE || vm.screen == Screen.SETTINGS
    val dark = vm.background != "light"
    val boardColors = when (vm.boardTheme) {
        "ice" -> BoardColors(Color(0xFFDCEBF2), Color(0xFF4F86A3))
        "green" -> BoardColors(Color(0xFFEEEED2), Color(0xFF769656))
        else -> BoardColors(Color(0xFFF0D9B5), Color(0xFFB58863))
    }
    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
    CompositionLocalProvider(LocalBoard provides boardColors) {
    Box(Modifier.fillMaxSize()) {
    Background(vm)
    Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp).then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
        when (vm.screen) {
            Screen.SETTINGS -> SettingsScreen(vm)
            Screen.HOME -> HomeScreen(vm)
            Screen.GAME -> GameScreen(vm)
            Screen.ANALYSIS -> AnalysisScreen(vm)
            Screen.HISTORY -> HistoryScreen(vm)
            Screen.ONLINE -> OnlineScreen(vm)
        }
    }
    }
    }
    }
    }
}

data class BoardColors(val light: Color, val dark: Color)
val LocalBoard = compositionLocalOf { BoardColors(Color(0xFFF0D9B5), Color(0xFFB58863)) }

@Composable
fun Background(vm: GameViewModel) {
    val full = Modifier.fillMaxSize()
    when (vm.background) {
        "ice" -> {
            Image(painterResource(R.drawable.bg_ice), null, full, contentScale = ContentScale.Crop)
            Box(full.background(Color(0xAA001622)))
        }
        "custom" -> {
            val bmp = remember(vm.customBgVersion) {
                runCatching {
                    val f = vm.customBgFile.path
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f, o)
                    var sample = 1
                    while (o.outWidth / sample > 1600) sample *= 2
                    BitmapFactory.decodeFile(f, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                }.getOrNull()
            }
            if (bmp != null) { Image(bmp, null, full, contentScale = ContentScale.Crop); Box(full.background(Color(0xAA000000))) }
            else Box(full.background(Color(0xFF121212)))
        }
        "dark" -> Box(full.background(Color(0xFF121212)))
        else -> Box(full.background(Color(0xFFFFFBFE)))
    }
}

@Composable
fun SettingsScreen(vm: GameViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importBackground(it) } }
    Text("Nastavení", fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(vm.playerName, { vm.setName(it) }, label = { Text("Vaše jméno (pro hru s přítelem)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp))
    Text("Pozadí", fontWeight = FontWeight.Bold)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf("light" to "Světlé", "dark" to "Tmavé", "ice" to "Led (návrh)", "custom" to "Vlastní").forEach { (k, label) ->
            FilterChip(vm.background == k, { if (k != "custom" || vm.customBgFile.exists()) vm.chooseBackground(k) else picker.launch(arrayOf("image/*")) }, { Text(label) })
            Spacer(Modifier.width(6.dp))
        }
    }
    OutlinedButton({ picker.launch(arrayOf("image/*")) }) { Text("Vybrat vlastní obrázek z galerie") }
    Spacer(Modifier.height(12.dp))
    Text("Ikona aplikace", fontWeight = FontWeight.Bold)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf("king" to ("Král" to R.mipmap.ic_king), "rounded" to ("Zaoblená" to R.mipmap.ic_rounded),
            "badge" to ("Odznak" to R.mipmap.ic_badge), "flat" to ("Plochá" to R.mipmap.ic_flat)).forEach { (k, v) ->
            Column(Modifier.clickable { vm.chooseIcon(k) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(v.second), v.first, Modifier.size(64.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                    .border(if (vm.appIcon == k) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.RoundedCornerShape(14.dp)))
                Text(v.first, fontSize = 12.sp, fontWeight = if (vm.appIcon == k) FontWeight.Bold else FontWeight.Normal)
            }
            Spacer(Modifier.width(6.dp))
        }
    }
    Text("Ikona na ploše se změní hned nebo po chvíli podle launcheru. U některých telefonů se aplikace při změně krátce zavře.", fontSize = 12.sp)
    Spacer(Modifier.height(12.dp))
    Text("Šachovnice", fontWeight = FontWeight.Bold)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        listOf("classic" to ("Klasická" to BoardColors(Color(0xFFF0D9B5), Color(0xFFB58863))),
            "ice" to ("Ledová" to BoardColors(Color(0xFFDCEBF2), Color(0xFF4F86A3))),
            "green" to ("Zelená" to BoardColors(Color(0xFFEEEED2), Color(0xFF769656)))).forEach { (k, v) ->
            FilterChip(vm.boardTheme == k, { vm.chooseBoardTheme(k) }, { Text(v.first) },
                leadingIcon = { Row { Box(Modifier.size(12.dp).background(v.second.light)); Box(Modifier.size(12.dp).background(v.second.dark)) } })
            Spacer(Modifier.width(6.dp))
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("Výchozí chování hry", fontWeight = FontWeight.Bold)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(vm.adaptive, { vm.adaptive = it; vm.persistSettings() }); Spacer(Modifier.width(8.dp)); Text("Adaptivní režim")
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(vm.training, { vm.training = it; vm.persistSettings() }); Spacer(Modifier.width(8.dp)); Text("Trénink s nápovědami")
    }
    Text("Čas: " + (if (vm.timeMin > 0) "${vm.timeMin} min + ${vm.incSec} s" else "bez limitu") + " (mění se na úvodní obrazovce)", fontSize = 13.sp)
    Spacer(Modifier.height(12.dp))
    OutlinedButton({ vm.go(Screen.HOME) }) { Text("Zpět do menu") }
}

@Composable
fun HomeScreen(vm: GameViewModel) {
    var white by remember { mutableStateOf(true) }
    val custom = vm.difficulty == "CUSTOM"
    val preset = Preset.entries.firstOrNull { it.name == vm.difficulty } ?: Preset.BEGINNER
    val elo = vm.customElo.toFloat()
    Text("Tvrdý Šachy", fontSize = 28.sp, fontWeight = FontWeight.Bold)
    Text("Váš odhadovaný rating: ${vm.rating.rating.roundToInt()} (${vm.rating.games} partií) · kniha zkušeností: ${vm.bookSize} pozic")
    Spacer(Modifier.height(12.dp))
    Text("Barva", fontWeight = FontWeight.Bold)
    Row { FilterChip(white, { white = true }, { Text("Bílé") }); Spacer(Modifier.width(8.dp)); FilterChip(!white, { white = false }, { Text("Černé") }) }
    Spacer(Modifier.height(8.dp))
    Text("Obtížnost", fontWeight = FontWeight.Bold)
    Preset.entries.forEach { p ->
        Row(Modifier.fillMaxWidth().clickable { vm.difficulty = p.name; vm.persistSettings() }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(!custom && preset == p, { vm.difficulty = p.name; vm.persistSettings() })
            Text("${p.label}${if (p.strength.limitStrength) " (~${p.strength.elo})" else ""}")
        }
    }
    Row(Modifier.fillMaxWidth().clickable { vm.difficulty = "CUSTOM"; vm.persistSettings() }, verticalAlignment = Alignment.CenterVertically) {
        RadioButton(custom, { vm.difficulty = "CUSTOM"; vm.persistSettings() }); Text("Vlastní: Elo ${elo.roundToInt()}")
    }
    if (custom) Slider(elo, { vm.customElo = it.roundToInt() }, onValueChangeFinished = { vm.persistSettings() }, valueRange = Strength.MIN_ELO.toFloat()..Strength.MAX_ELO.toFloat())
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(vm.adaptive, { vm.adaptive = it; vm.persistSettings() }); Spacer(Modifier.width(8.dp))
        Text("Adaptivní režim (nezávislý na obtížnosti)")
    }
    Text(if (vm.adaptive) "První partie běží na zvolené obtížnosti, další se soupeř přizpůsobuje vašemu ratingu (nyní ~${vm.rating.rating.roundToInt()})."
        else "Soupeř vždy hraje na zvolené obtížnosti.", fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Switch(vm.training, { vm.training = it; vm.persistSettings() }); Spacer(Modifier.width(8.dp))
        Text("Trénink s nápovědami")
    }
    Text(if (vm.training) "Máte nápovědu (3 nejlepší tahy) a tah zpět. Trénink nemění váš rating."
        else "Běžná partie bez nápověd.", fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    Text("Časová kontrola", fontWeight = FontWeight.Bold)
    val presets = listOf("Bez limitu" to (0 to 0), "3+2" to (3 to 2), "5+3" to (5 to 3), "10+0" to (10 to 0), "15+10" to (15 to 10))
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        presets.forEach { (label, v) ->
            FilterChip(vm.timeMin == v.first && vm.incSec == v.second, { vm.timeMin = v.first; vm.incSec = v.second; vm.persistSettings() }, { Text(label) })
            Spacer(Modifier.width(6.dp))
        }
    }
    if (vm.timeMin > 0) {
        Text("Čas: ${vm.timeMin} min na hráče · přídavek ${vm.incSec} s za tah", fontSize = 13.sp)
        Slider(vm.timeMin.toFloat(), { vm.timeMin = it.roundToInt().coerceAtLeast(1) }, onValueChangeFinished = { vm.persistSettings() }, valueRange = 1f..60f)
        Slider(vm.incSec.toFloat(), { vm.incSec = it.roundToInt() }, onValueChangeFinished = { vm.persistSettings() }, valueRange = 0f..30f)
    }
    Spacer(Modifier.height(12.dp))
    Button({ vm.newGame(white, if (custom) Strength.forElo(elo.roundToInt()) else preset.strength) }, Modifier.fillMaxWidth()) { Text("Nová partie") }
    OutlinedButton({ vm.go(Screen.ONLINE) }, Modifier.fillMaxWidth()) { Text("Hra s přítelem (Wi-Fi)") }
    OutlinedButton({ vm.go(Screen.SETTINGS) }, Modifier.fillMaxWidth()) { Text("Nastavení a vzhled") }
    OutlinedButton({ vm.go(Screen.HISTORY) }, Modifier.fillMaxWidth()) { Text("Historie a rozbory") }
}

@Composable
fun OnlineScreen(vm: GameViewModel) {
    var hostColor by remember { mutableStateOf<Boolean?>(null) }
    var host by remember { mutableStateOf("") }
    Text("Hra s přítelem", fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Text("Bez serveru: jeden telefon hostuje, druhý se připojí na jeho IP adresu. Oba musí být ve stejné Wi-Fi, nebo jeden v hotspotu druhého.", fontSize = 12.sp)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(vm.playerName, { vm.setName(it) }, label = { Text("Vaše jméno") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Text("Čas: " + (if (vm.timeMin > 0) "${vm.timeMin} min + ${vm.incSec} s" else "bez limitu") + " (nastavuje hostitel na úvodní obrazovce)", fontSize = 13.sp)
    Spacer(Modifier.height(12.dp))
    Text("Hostovat partii", fontWeight = FontWeight.Bold)
    Row {
        FilterChip(hostColor == true, { hostColor = true }, { Text("Bílé") }); Spacer(Modifier.width(6.dp))
        FilterChip(hostColor == false, { hostColor = false }, { Text("Černé") }); Spacer(Modifier.width(6.dp))
        FilterChip(hostColor == null, { hostColor = null }, { Text("Náhodně") })
    }
    if (vm.waiting && vm.hostAddresses.isNotEmpty()) {
        Text("Čekám na přítele… Řekněte mu adresu:", fontWeight = FontWeight.Bold)
        vm.hostAddresses.forEach { Text(it, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        OutlinedButton({ vm.cancelHost() }) { Text("Zrušit čekání") }
    } else if (!vm.waiting) {
        Button({ vm.hostGame(hostColor) }) { Text("Hostovat") }
    }
    Spacer(Modifier.height(12.dp))
    Text("Připojit se k příteli", fontWeight = FontWeight.Bold)
    OutlinedTextField(host, { host = it }, label = { Text("IP adresa přítele, např. 192.168.1.20") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Button({ vm.joinGame(host) }, enabled = host.isNotBlank() && !vm.waiting) { Text("Připojit") }
    if (vm.friends.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text("Přátelé (po první partii se uloží automaticky)", fontWeight = FontWeight.Bold)
        vm.friends.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ host = f.host }) { Text("${f.name} · ${f.host}") }
                TextButton({ vm.removeFriend(f) }) { Text("Smazat") }
            }
        }
    }
    if (vm.onlineStatus.isNotEmpty()) Text(vm.onlineStatus, color = Color(0xFFB00020))
    Spacer(Modifier.height(8.dp))
    OutlinedButton({ vm.go(Screen.HOME) }) { Text("Menu") }
}

@Composable
fun ColumnScope.GameScreen(vm: GameViewModel) {
    var selected by remember { mutableIntStateOf(-1) }
    val board = vm.board
    val finished = vm.status.isNotEmpty()
    val targets = if (selected >= 0) board.legalMoves().filter { it.from == selected }.map { it.to }.toSet() else emptySet()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(if (vm.peerMode) vm.opponentName else "Stockfish ${if (vm.strength.limitStrength) "~${vm.strength.elo}" else "plná síla"}" + if (vm.thinking) " · přemýšlí…" else "")
        if (vm.clockEnabled) ClockText(if (vm.userWhite) vm.blackMs else vm.whiteMs, active = !vm.userToMove && !finished)
    }
    BoardView(board, vm.userWhite, selected, targets, vm.lastMove, Modifier.fillMaxWidth().aspectRatio(1f), arrow = vm.hints?.firstOrNull()?.move) { sq ->
        if (finished) return@BoardView
        val p = board.at(sq)
        // Castling can also be done by tapping your own rook while the king is selected.
        val castleTo = if (selected >= 0 && p != 0 && (p > 0) == vm.userWhite && kotlin.math.abs(p) == Piece.R && kotlin.math.abs(board.at(selected)) == Piece.K && sq / 8 == selected / 8)
            (if (sq % 8 > selected % 8) selected + 2 else selected - 2).takeIf { it in targets } else null
        when {
            castleTo != null -> { vm.userMove(selected, castleTo); selected = -1 }
            selected == sq -> selected = -1
            p != 0 && (p > 0) == vm.userWhite && vm.userToMove -> selected = sq
            selected >= 0 && sq in targets -> { vm.userMove(selected, sq); selected = -1 }
            else -> selected = -1
        }
    }
    Spacer(Modifier.height(8.dp))
    if (vm.clockEnabled) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Vy")
        ClockText(if (vm.userWhite) vm.whiteMs else vm.blackMs, active = vm.userToMove && !finished)
    }
    if (board.isCheck() && !finished) Text("Šach!", color = Color(0xFFB00020))
    if (finished) Text(vm.status, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    if (vm.trainingGame && !finished) {
        Row {
            Button({ vm.requestHint() }, enabled = vm.userToMove && !vm.thinking && !vm.hintBusy) { Text(if (vm.hintBusy) "Počítám…" else "Nápověda") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton({ vm.takeBack() }, enabled = vm.userToMove && !vm.thinking && vm.game.moves.size >= 2) { Text("Tah zpět") }
        }
        vm.hints?.let { hs ->
            hs.forEachIndexed { i, h -> Text("${i + 1}. ${h.san}  (${h.eval})", fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal) }
            Text("Šipka ukazuje nejlepší tah. Hodnocení je z vašeho pohledu (+ = výhoda).", fontSize = 12.sp)
        }
    }
    Text(vm.game.moves.let { ms -> var b = Board.fromFen(vm.game.startFen); ms.mapIndexed { i, m -> val s = b.san(m); b = b.play(m); if (i % 2 == 0) "${i / 2 + 1}. $s" else s }.joinToString(" ") },
        Modifier.weight(1f))
    Row {
        if (!finished) OutlinedButton({ vm.resign() }) { Text("Vzdát se") }
        Spacer(Modifier.width(8.dp))
        OutlinedButton({ vm.go(Screen.HOME) }) { Text("Menu") }
    }
}

private val GLYPHS = mapOf(1 to "♙", 2 to "♘", 3 to "♗", 4 to "♖", 5 to "♕", 6 to "♔")

@Composable
fun BoardView(board: Board, whiteBottom: Boolean, selected: Int, targets: Set<Int>, last: Move?, modifier: Modifier, arrow: Move? = null, onClick: (Int) -> Unit) {
    val colors = LocalBoard.current
    Box(modifier) {
        Column(Modifier.fillMaxSize()) {
            for (row in 0..7) Row(Modifier.weight(1f).fillMaxWidth()) {
                for (col in 0..7) {
                    val rank = if (whiteBottom) 7 - row else row
                    val file = if (whiteBottom) col else 7 - col
                    val sq = rank * 8 + file
                    val base = if ((rank + file) % 2 == 0) colors.dark else colors.light
                    val bg = when {
                        sq == selected -> Color(0xFFF6F669)
                        last != null && (sq == last.from || sq == last.to) -> Color(0xFFCDD26A)
                        else -> base
                    }
                    Box(Modifier.weight(1f).fillMaxHeight().background(bg).clickable { onClick(sq) }, contentAlignment = Alignment.Center) {
                        val p = board.at(sq)
                        if (p != 0) Text(GLYPHS.getValue(kotlin.math.abs(p)), fontSize = 30.sp, color = if (p > 0) Color.White else Color.Black,
                            // outline trick: dark glyph shadow so white pieces stay visible on light squares
                            style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black, Offset(0f, 0f), 6f)))
                        if (sq in targets) Box(Modifier.size(10.dp).background(Color(0x66000000), androidx.compose.foundation.shape.CircleShape))
                    }
                }
            }
        }
        if (arrow != null) Canvas(Modifier.fillMaxSize()) {
            val s = size.width / 8
            fun c(sq: Int): Offset {
                val f = sq % 8; val r = sq / 8
                val col = if (whiteBottom) f else 7 - f; val row = if (whiteBottom) 7 - r else r
                return Offset((col + 0.5f) * s, (row + 0.5f) * s)
            }
            drawLine(Color(0xCC1B8A3A), c(arrow.from), c(arrow.to), strokeWidth = s * 0.16f)
            drawCircle(Color(0xCC1B8A3A), s * 0.18f, c(arrow.to))
        }
    }
}

private fun clsColor(c: MoveClass) = when (c) {
    MoveClass.BEST -> Color(0xFF2E7D32); MoveClass.GOOD -> Color(0xFF558B2F)
    MoveClass.INACCURACY -> Color(0xFFF9A825); MoveClass.MISTAKE -> Color(0xFFEF6C00); MoveClass.BLUNDER -> Color(0xFFC62828)
}

@Composable
fun ColumnScope.AnalysisScreen(vm: GameViewModel) {
    val g = vm.shown ?: return
    val ctx = LocalContext.current
    var sel by remember(g.id) { mutableIntStateOf(-1) }
    Text("Rozbor partie", fontSize = 24.sp, fontWeight = FontWeight.Bold)
    val progress = vm.analysisProgress
    val a = g.analysis
    if (a == null) {
        Text(if (progress != null) "Analyzuji tahy: ${progress.first} / ${progress.second}" else "Čekám na rozbor…")
        if (progress != null) LinearProgressIndicator({ progress.first / progress.second.toFloat() }, Modifier.fillMaxWidth())
    } else {
        val me = a.summary(g.userWhite); val opp = a.summary(!g.userWhite)
        SummaryTable(me, opp)
        EvalGraph(a.moves, Modifier.fillMaxWidth().height(80.dp)) { sel = it }
        val worst = a.moves.filter { it.white == g.userWhite && it.cls >= MoveClass.INACCURACY }.sortedByDescending { it.cpLoss }.take(3)
        if (worst.isNotEmpty()) {
            Text("Vaše nejhorší tahy (klepnutím zobrazíte)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Row { worst.forEach { w ->
                AssistChip({ sel = w.ply - 1 }, { Text("${(w.ply + 1) / 2}. ${w.san}${w.cls.symbol}") }); Spacer(Modifier.width(6.dp))
            } }
        }
        val m = a.moves.getOrNull(sel)
        if (m != null) {
            val b = Board.fromFen(m.fenBefore)
            val after = b.parseUci(m.uci)?.let { b.play(it) } ?: b
            BoardView(after, g.userWhite, -1, emptySet(), b.parseUci(m.uci), Modifier.fillMaxWidth(0.6f).aspectRatio(1f), arrow = m.bestUci?.let { b.parseUci(it) }.takeIf { m.cls != MoveClass.BEST }) {}
            Text("${(m.ply + 1) / 2}${if (m.white) "." else "..."} ${m.san}${m.cls.symbol} – ${m.cls.label} (ztráta ${"%.1f".format(m.cpLoss / 100.0)} pěšce, přesnost ${m.accuracy.roundToInt()} %)", color = clsColor(m.cls), fontWeight = FontWeight.Bold)
            if (m.cls != MoveClass.BEST && m.bestSan != null) Text("Lepší bylo ${m.bestSan}: ${m.bestLine.joinToString(" ")}")
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(a.moves) { i, mv ->
                Row(Modifier.fillMaxWidth().clickable { sel = i }.background(if (i == sel) Color(0x22000000) else Color.Transparent).padding(vertical = 4.dp)) {
                    val mine = mv.white == g.userWhite
                    Text(if (mv.white) "${(mv.ply + 1) / 2}." else "", Modifier.width(36.dp))
                    Text("${mv.san}${mv.cls.symbol}", Modifier.width(90.dp), color = clsColor(mv.cls), fontWeight = if (mine) FontWeight.Bold else FontWeight.Normal)
                    Text(if (mine) "vy" else "motor", Modifier.width(50.dp), fontSize = 12.sp)
                    Text("${mv.accuracy.roundToInt()} %", Modifier.width(54.dp))
                    Text(evalText(mv.whiteEvalAfter))
                }
            }
        }
    }
    Row {
        OutlinedButton({ vm.go(Screen.HOME) }) { Text("Menu") }
        Spacer(Modifier.width(8.dp))
        OutlinedButton({
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, vm.exportPgn(g))
            ctx.startActivity(Intent.createChooser(i, "Exportovat PGN"))
        }) { Text("Export PGN") }
    }
}

fun evalText(cp: Int) = if (kotlin.math.abs(cp) >= Accuracy.MATE_CP - 200) (if (cp > 0) "mat" else "-mat") else "%+.1f".format(cp / 100.0)

@Composable
fun SummaryTable(me: SideSummary, opp: SideSummary) {
    @Composable fun row(label: String, a: String, b: String, color: Color = Color.Unspecified, bold: Boolean = false) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(label, Modifier.weight(1.6f), color = color, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
            Text(a, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
            Text(b, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        }
    }
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
        row("", "Vy", "Stockfish", bold = true)
        Row(Modifier.fillMaxWidth()) {
            Text("Přesnost partie", Modifier.weight(1.6f).align(Alignment.CenterVertically))
            Text("${me.accuracy.roundToInt()} %", Modifier.weight(1f), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("${opp.accuracy.roundToInt()} %", Modifier.weight(1f), fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        row("Průměrná ztráta na tah", "${"%.2f".format(me.acpl / 100.0)} pěšce", "${"%.2f".format(opp.acpl / 100.0)} pěšce")
        Spacer(Modifier.height(4.dp))
        row("Nejlepší tahy", "${me.best}", "${opp.best}", clsColor(MoveClass.BEST))
        row("Dobré tahy", "${me.good}", "${opp.good}", clsColor(MoveClass.GOOD))
        row("Nepřesnosti", "${me.inaccuracies}", "${opp.inaccuracies}", clsColor(MoveClass.INACCURACY))
        row("Chyby", "${me.mistakes}", "${opp.mistakes}", clsColor(MoveClass.MISTAKE))
        row("Hrubé chyby", "${me.blunders}", "${opp.blunders}", clsColor(MoveClass.BLUNDER))
        Spacer(Modifier.height(6.dp))
        ClassBar(me)
    } }
}

/** Share of move classes as one coloured bar. */
@Composable
fun ClassBar(s: SideSummary) {
    val parts = listOf(MoveClass.BEST to s.best, MoveClass.GOOD to s.good, MoveClass.INACCURACY to s.inaccuracies,
        MoveClass.MISTAKE to s.mistakes, MoveClass.BLUNDER to s.blunders).filter { it.second > 0 }
    if (parts.isEmpty()) return
    Row(Modifier.fillMaxWidth().height(10.dp)) { parts.forEach { (c, n) -> Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(clsColor(c))) } }
}

/** Evaluation over the game (White's view); tap to pick a move. */
@Composable
fun EvalGraph(moves: List<MoveAnalysis>, modifier: Modifier, onPick: (Int) -> Unit) {
    if (moves.isEmpty()) return
    Canvas(modifier.background(Color(0xFFEEEEEE))) {
        val w = size.width; val h = size.height
        fun y(cp: Int) = h * (1f - (Accuracy.winPercent(cp) / 100f).toFloat())
        val path = Path()
        moves.forEachIndexed { i, m ->
            val x = if (moves.size == 1) w / 2 else w * i / (moves.size - 1)
            if (i == 0) path.moveTo(x, y(m.whiteEvalAfter)) else path.lineTo(x, y(m.whiteEvalAfter))
        }
        drawLine(Color.Gray, Offset(0f, h / 2), Offset(w, h / 2))
        drawPath(path, Color(0xFF1565C0), style = Stroke(width = 4f))
    }
    var start by remember { mutableIntStateOf(0) }
    Slider(start.toFloat(), { start = it.roundToInt(); onPick(start) }, valueRange = 0f..(moves.size - 1).coerceAtLeast(1).toFloat())
}

@Composable
fun ColumnScope.HistoryScreen(vm: GameViewModel) {
    Text("Historie partií", fontSize = 24.sp, fontWeight = FontWeight.Bold)
    if (vm.history.isEmpty()) Text("Zatím žádná odehraná partie.") else HistoryOverview(vm)
    LazyColumn(Modifier.weight(1f)) {
        items(vm.history) { g ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { vm.analyze(g) }) {
                Column(Modifier.padding(12.dp)) {
                    Text(DateFormat.getDateTimeInstance().format(Date(g.startedAt)), fontWeight = FontWeight.Bold)
                    Text("${if (g.userWhite) "Bílé" else "Černé"} · ${g.opponent ?: "Stockfish ${g.engineElo}"} · ${(g.moves.size + 1) / 2} tahů · ${resultText(g)}${if (g.training) " · trénink" else ""}")
                    g.analysis?.summary(g.userWhite)?.let { Text("Přesnost ${it.accuracy.roundToInt()} %, ACPL ${it.acpl.roundToInt()}") }
                        ?: Text("Rozbor zatím není (klepnutím spustíte)")
                }
            }
        }
    }
    OutlinedButton({ vm.go(Screen.HOME) }) { Text("Menu") }
}

fun resultText(g: SavedGame) = when (g.userScore()) { 1.0 -> "výhra"; 0.5 -> "remíza"; 0.0 -> "prohra"; else -> "nedohráno" }

@Composable
fun HistoryOverview(vm: GameViewModel) {
    val played = vm.history.filter { it.userScore() != null }
    val rated = played.filter { !it.training }
    val w = rated.count { it.userScore() == 1.0 }; val d = rated.count { it.userScore() == 0.5 }; val l = rated.count { it.userScore() == 0.0 }
    // history is newest first; the chart goes oldest to newest
    val acc = vm.history.reversed().mapNotNull { g -> g.analysis?.summary(g.userWhite)?.accuracy }
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) {
        Text("Celkový přehled", fontWeight = FontWeight.Bold)
        Text("Rating ${vm.rating.rating.roundToInt()} · partií ${played.size} (z toho trénink ${played.size - rated.size})")
        Text("Bilance: $w výher · $d remíz · $l proher")
        if (acc.isNotEmpty()) {
            Text("Průměrná přesnost ${acc.average().roundToInt()} % · poslední partie ${acc.last().roundToInt()} %")
            Text("Vývoj přesnosti (nejstarší → nejnovější)", fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.Bottom) {
                acc.takeLast(20).forEach { a ->
                    Box(Modifier.weight(1f).padding(horizontal = 1.dp).fillMaxHeight((a / 100.0).toFloat().coerceIn(0.03f, 1f)).background(Color(0xFF1565C0)))
                }
            }
        }
    } }
}

@Composable
fun ClockText(ms: Long, active: Boolean) {
    val t = (ms.coerceAtLeast(0) + 999) / 1000
    val low = ms < 20_000
    Text("%d:%02d".format(t / 60, t % 60), fontSize = 22.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        color = if (low) Color(0xFFC62828) else Color.Unspecified,
        modifier = Modifier.background(if (active) Color(0x22000000) else Color.Transparent).padding(horizontal = 8.dp, vertical = 2.dp))
}
