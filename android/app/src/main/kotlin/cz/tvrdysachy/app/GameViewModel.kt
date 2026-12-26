package cz.tvrdysachy.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.tvrdysachy.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class Hint(val move: Move, val san: String, val eval: String)

data class Friend(val name: String, val host: String)

enum class Screen { HOME, GAME, ANALYSIS, HISTORY, ONLINE, SETTINGS }

class GameViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Repository(app)
    private val enginePath = File(app.applicationInfo.nativeLibraryDir, "libstockfish.so").path
    private val engineLock = Mutex()
    private val analysisLock = Mutex()
    private var playEngine: UciEngine? = null

    var screen by mutableStateOf(Screen.HOME); private set
    var game by mutableStateOf(ChessGame()); private set
    private var version by mutableStateOf(0)          // bump to recompose after mutating [game]
    var userWhite by mutableStateOf(true); private set
    var strength by mutableStateOf(Preset.BEGINNER.strength); private set
    private val prefs = app.getSharedPreferences("settings", 0)
    var adaptive by mutableStateOf(prefs.getBoolean("adaptive", false))
    var training by mutableStateOf(prefs.getBoolean("training", false))   // home-screen choice for the next game
    /** Chosen difficulty: a [Preset] name or "CUSTOM". New installs and updates from versions that did not save it start at the weakest level. */
    var difficulty by mutableStateOf(prefs.getString("difficulty", null)?.takeIf { it == "CUSTOM" || Preset.entries.any { p -> p.name == it } } ?: Preset.BEGINNER.name)
    var customElo by mutableIntStateOf(prefs.getInt("customElo", 1000))
    var timeMin by mutableIntStateOf(prefs.getInt("timeMin", 0))         // minutes per side, 0 = no clock
    var incSec by mutableIntStateOf(prefs.getInt("incSec", 0))           // seconds added after each move
    var clockEnabled by mutableStateOf(false); private set
    var whiteMs by mutableLongStateOf(0L); private set
    var blackMs by mutableLongStateOf(0L); private set
    private var clockJob: Job? = null

    // ---- appearance ----
    var appIcon by mutableStateOf(prefs.getString("icon", "king")!!)    // king | rounded | badge | flat
    /** Switches the launcher icon by enabling one activity-alias and disabling the others (the launcher may take a moment to refresh). */
    fun chooseIcon(key: String) {
        val app = getApplication<Application>()
        val names = mapOf("king" to "IconKing", "rounded" to "IconRounded", "badge" to "IconBadge", "flat" to "IconFlat")
        val target = names[key] ?: return
        val pm = app.packageManager
        fun comp(n: String) = android.content.ComponentName(app.packageName, "cz.tvrdysachy.app.$n")
        pm.setComponentEnabledSetting(comp(target), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
        names.values.filter { it != target }.forEach {
            pm.setComponentEnabledSetting(comp(it), android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
        }
        appIcon = key; prefs.edit().putString("icon", key).apply()
    }
    var background by mutableStateOf(prefs.getString("bg", "ice")!!)       // light | dark | ice | custom
    var boardTheme by mutableStateOf(prefs.getString("board", "classic")!!) // classic | ice | green
    var customBgVersion by mutableIntStateOf(0); private set
    val customBgFile: File get() = File(getApplication<Application>().filesDir, "bg_custom.jpg")
    fun chooseBackground(b: String) { background = b; prefs.edit().putString("bg", b).apply() }
    fun chooseBoardTheme(t: String) { boardTheme = t; prefs.edit().putString("board", t).apply() }
    fun importBackground(uri: android.net.Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)!!.use { i -> customBgFile.outputStream().use { o -> i.copyTo(o) } }
                }.isSuccess
            }
            if (ok) { customBgVersion++; chooseBackground("custom") }
        }
    }

    // ---- phone-to-phone game (no server): one phone hosts, the other connects by IP over Wi-Fi ----
    var playerName by mutableStateOf(prefs.getString("name", "Hráč")!!)
    var friends by mutableStateOf(loadFriends()); private set
    var peerMode by mutableStateOf(false); private set
    var opponentName by mutableStateOf(""); private set
    var onlineStatus by mutableStateOf(""); private set
    var hostAddresses by mutableStateOf<List<String>>(emptyList()); private set
    var waiting by mutableStateOf(false); private set
    private var peer: PeerLink? = null
    private var server: PeerServer? = null
    private var hostCancelled = false

    private fun loadFriends(): List<Friend> = prefs.getString("friends", "").orEmpty().lines()
        .mapNotNull { l -> l.split("\t").takeIf { it.size == 2 && it[1].isNotBlank() }?.let { Friend(it[0], it[1]) } }
    private fun storeFriends(f: List<Friend>) { friends = f; prefs.edit().putString("friends", f.joinToString("\n") { "${it.name.replace('\t', ' ').replace('\n', ' ')}\t${it.host}" }).apply() }
    fun removeFriend(f: Friend) = storeFriends(friends - f)
    private fun saveFriend(name: String, host: String) {
        if (name.isBlank() || host.isBlank()) return
        storeFriends(friends.filter { it.name != name } + Friend(name, host))
    }
    fun setName(n: String) { playerName = n; prefs.edit().putString("name", n).apply() }

    private fun closePeerKeepMode() { peer?.close(); peer = null }
    private fun closePeer() { peer?.close(); peer = null; peerMode = false }

    fun hostGame(color: Boolean?) {
        if (waiting) return
        waiting = true; hostCancelled = false; onlineStatus = ""
        hostAddresses = PeerLink.localAddresses()
        val me = playerName.ifBlank { "Hráč" }; val tm = timeMin; val inc = incSec
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val srv = PeerServer().also { server = it }
                    val link = try { srv.accept() } finally { srv.close(); server = null }
                    try {
                        link.send(PeerMsg.Hello(me))
                        val hello = link.receive() as? PeerMsg.Hello ?: error("Přítel neodpověděl")
                        val hostWhite = color ?: kotlin.random.Random.nextBoolean()
                        link.send(PeerMsg.Start(hostWhite, tm, inc))
                        Triple(link, hello.name, hostWhite)
                    } catch (e: Throwable) { link.close(); throw e }
                }
            }
            waiting = false
            res.onSuccess { (link, name, hostWhite) -> startPeerGame(link, name, hostWhite, tm, inc) }
                .onFailure { if (!hostCancelled) onlineStatus = "Hostování selhalo: ${it.message}" }
        }
    }

    fun cancelHost() { hostCancelled = true; server?.close() }

    fun joinGame(host: String) {
        if (host.isBlank() || waiting) return
        waiting = true; onlineStatus = "Připojuji se…"
        val me = playerName.ifBlank { "Hráč" }
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val link = PeerLink.connect(host.trim())
                    try {
                        val hello = link.receive() as? PeerMsg.Hello ?: error("Soupeř neodpověděl")
                        link.send(PeerMsg.Hello(me))
                        val start = link.receive() as? PeerMsg.Start ?: error("Soupeř nezahájil partii")
                        Triple(link, hello.name, start)
                    } catch (e: Throwable) { link.close(); throw e }
                }
            }
            waiting = false
            res.onSuccess { (link, name, st) -> onlineStatus = ""; startPeerGame(link, name, !st.hostWhite, st.timeMin, st.incSec, host.trim()) }
                .onFailure { onlineStatus = "Připojení selhalo: ${it.message ?: it.javaClass.simpleName}" }
        }
    }

    private fun startPeerGame(link: PeerLink, name: String, userIsWhite: Boolean, tm: Int, inc: Int, address: String = link.remoteHost) {
        closePeer(); peer = link; peerMode = true; opponentName = name
        userWhite = userIsWhite
        strength = Strength(false, 0, 20, 0)
        game = ChessGame(); version++
        trainingGame = false; hints = null; gen++
        clockEnabled = tm > 0; whiteMs = tm * 60_000L; blackMs = whiteMs; peerInc = inc
        gameId = System.currentTimeMillis().toString(); startedAt = System.currentTimeMillis()
        status = ""; screen = Screen.GAME; thinking = false
        startClock()
        saveFriend(name, address)
        listenToPeer(link)
    }

    private var peerInc = 0

    private fun listenToPeer(link: PeerLink) {
        viewModelScope.launch {
            while (true) {
                val m = withContext(Dispatchers.IO) { link.receive() }
                if (peer !== link) return@launch
                when (m) {
                    null -> { if (status.isEmpty()) { status = "Soupeř se odpojil"; clockJob?.cancel() }; return@launch }
                    is PeerMsg.Move -> if (status.isEmpty() && !userToMove && game.play(m.uci)) { addIncrement(!userWhite); version++; afterMove() }
                    PeerMsg.Resign -> if (status.isEmpty()) finishGame(if (userWhite) "1-0" else "0-1", " (soupeř se vzdal)")
                    PeerMsg.Flag -> if (status.isEmpty()) finishGame(if (userWhite) "1-0" else "0-1", " (soupeři vypršel čas)")
                    else -> {}
                }
            }
        }
    }

    private fun sendToPeer(m: PeerMsg) {
        val p = peer ?: return
        viewModelScope.launch(Dispatchers.IO) { runCatching { p.send(m) } }
    }
    private var gen = 0
    fun persistSettings() = prefs.edit().putBoolean("adaptive", adaptive).putBoolean("training", training)
        .putInt("timeMin", timeMin).putInt("incSec", incSec)
        .putString("difficulty", difficulty).putInt("customElo", customElo).apply()
    var trainingGame by mutableStateOf(false); private set // the running game is a practice game
    var hints by mutableStateOf<List<Hint>?>(null); private set
    var hintBusy by mutableStateOf(false); private set
    var rating by mutableStateOf(repo.loadRating()); private set
    var thinking by mutableStateOf(false); private set
    var status by mutableStateOf(""); private set
    var history by mutableStateOf(repo.games()); private set
    var shown by mutableStateOf<SavedGame?>(null); private set
    var analysisProgress by mutableStateOf<Pair<Int, Int>?>(null); private set
    var book = repo.loadBook(); private set
    var bookSize by mutableStateOf(book.size); private set
    private var gameId = ""
    private var startedAt = 0L

    val board: Board get() { version; return game.board }
    val lastMove: Move? get() { version; return game.moves.lastOrNull() }
    val userToMove get() = board.whiteToMove == userWhite

    private fun startClock() {
        clockJob?.cancel()
        if (!clockEnabled) return
        clockJob = viewModelScope.launch {
            var last = System.currentTimeMillis()
            while (isActive && status.isEmpty()) {
                delay(100)
                val now = System.currentTimeMillis(); val dt = now - last; last = now
                if (board.whiteToMove) whiteMs -= dt else blackMs -= dt
                if (whiteMs <= 0 || blackMs <= 0) {
                    val whiteFlag = whiteMs <= 0
                    if (whiteFlag) whiteMs = 0 else blackMs = 0
                    if (peerMode && whiteFlag == userWhite) sendToPeer(PeerMsg.Flag)
                    finishGame(if (whiteFlag) "0-1" else "1-0", " (vypršel čas)")
                }
            }
        }
    }

    private fun addIncrement(white: Boolean) {
        if (!clockEnabled) return
        val d = (if (peerMode) peerInc else incSec) * 1000L
        if (white) whiteMs += d else blackMs += d
    }

    fun go(s: Screen) { screen = s; if (s == Screen.HISTORY) history = repo.games() }

    fun newGame(white: Boolean, s: Strength) {
        closePeer()
        userWhite = white
        strength = if (adaptive && rating.games > 0) rating.adaptiveStrength(s.moveTimeMs) else s
        game = ChessGame(); version++
        trainingGame = training; hints = null
        gen++
        clockEnabled = timeMin > 0
        whiteMs = timeMin * 60_000L; blackMs = whiteMs
        gameId = System.currentTimeMillis().toString(); startedAt = System.currentTimeMillis()
        status = ""; screen = Screen.GAME
        thinking = false; startClock()
        viewModelScope.launch { withContext(Dispatchers.Default) { engineLock.withLock { engine().newGame() } } }
        if (!white) engineMove()
    }

    /** Called by the board UI with a UCI move (promotion defaults to queen). */
    fun userMove(from: Int, to: Int) {
        if (thinking || !userToMove || game.result() != "*") return
        val promo = game.board.legalMoves().firstOrNull { it.from == from && it.to == to && it.promo == Piece.Q }
        val uci = (promo ?: Move(from, to)).uci
        if (!game.play(uci)) return
        hints = null
        if (peerMode) sendToPeer(PeerMsg.Move(uci))
        addIncrement(userWhite)
        version++
        afterMove()
    }

    /** Training mode: the three best moves with evaluations (full-strength engine, ~1 s). */
    fun requestHint() {
        if (!trainingGame || thinking || hintBusy || !userToMove || game.result() != "*") return
        hintBusy = true
        val moves = game.uciMoves; val b = game.board
        viewModelScope.launch {
            val lines = withContext(Dispatchers.Default) {
                engineLock.withLock {
                    val e = engine()
                    e.applyStrength(Strength.FULL)
                    e.search(null, moves, SearchLimit(moveTimeMs = 1000), multiPv = 3).lines
                }
            }
            if (game.moves.size == moves.size) hints = lines.mapNotNull { l ->
                val m = l.pv.firstOrNull()?.let { b.parseUci(it) } ?: return@mapNotNull null
                Hint(m, b.san(m), evalText(l.score))
            }
            hintBusy = false
        }
    }

    /** Training mode: takes back your last move together with the engine's reply. */
    fun takeBack() {
        if (!trainingGame || thinking || status.isNotEmpty() || !userToMove || game.moves.size < 2) return
        game.undo(2); hints = null; version++
    }

    private fun afterMove() {
        if (game.result() != "*") { finishGame(); return }
        if (!userToMove && !peerMode) engineMove()
    }

    private fun engine(): UciEngine = playEngine ?: UciEngine(ProcessEngineIo(listOf(enginePath))).also {
        it.start(); it.setOption("Hash", 32); it.setOption("Threads", 2); playEngine = it
    }

    private fun engineMove() {
        thinking = true
        val g = gen
        val remaining = if (userWhite) blackMs else whiteMs
        val st = if (clockEnabled) strength.copy(moveTimeMs = minOf(strength.moveTimeMs.toLong(), maxOf(100L, remaining / 30)).toInt()) else strength
        val snapshot = game.uciMoves; val fen = game.board.fen(); val b = game.board
        viewModelScope.launch {
            val uci = withContext(Dispatchers.Default) {
                val legal = { u: String -> b.parseUci(u) != null }
                // Full-strength games use the book; weaker levels would play it too perfectly.
                val fromBook = if (st.limitStrength && st.elo < 2200) null else book.probe(fen, legal = legal)
                fromBook ?: engineLock.withLock {
                    val e = engine()
                    val best = e.chooseMove(snapshot, st)
                    // The experience book only corrects moves of strong levels; weak ones should keep their mistakes.
                    if (st.blunderPct > 0) best ?: b.legalMoves().first().uci
                    else book.correct(fen, best ?: b.legalMoves().first().uci, legal)
                }
            }
            if (g != gen || status.isNotEmpty()) { if (g == gen) thinking = false; return@launch }
            game.play(uci); addIncrement(!userWhite); version++; thinking = false
            afterMove()
        }
    }

    fun resign() {
        if (game.result() != "*") return
        if (peerMode) sendToPeer(PeerMsg.Resign)
        finishGame(if (userWhite) "0-1" else "1-0")
    }

    private fun finishGame(forced: String? = null, note: String = "") {
        clockJob?.cancel()
        peer?.let { l -> viewModelScope.launch { delay(1500); if (peer === l) closePeerKeepMode() } }
        val result = forced ?: game.result()
        status = when (result) { "1/2-1/2" -> "Remíza"; else -> if ((result == "1-0") == userWhite) "Vyhráli jste" else "Prohráli jste" } + note
        val saved = SavedGame(gameId, startedAt, userWhite, strength.elo, game.uciMoves, result, opponent = if (peerMode) opponentName else null, training = trainingGame)
        repo.saveGame(saved)
        if (!trainingGame && !peerMode) saved.userScore()?.let { rating = rating.after(if (strength.limitStrength) strength.elo else Strength.MAX_ELO, it); repo.saveRating(rating) }
        shown = saved
        analyze(saved)
    }

    /** Analyses a game on a second engine instance, stores it and teaches the experience book. */
    fun analyze(g: SavedGame) {
        shown = g; screen = Screen.ANALYSIS
        if (g.analysis != null) return
        analysisProgress = 0 to g.moves.size + 1
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                analysisLock.withLock {
                    UciEngine(ProcessEngineIo(listOf(enginePath))).use { e ->
                        e.start(); e.setOption("Hash", 32); e.setOption("Threads", 2)
                        e.applyStrength(Strength.FULL)
                        GameAnalyzer(e, depth = 14).analyze(g.moves) { d, t -> analysisProgress = d to t }
                    }
                }
            }
            val done = g.copy(analysis = result)
            repo.saveGame(done)
            if (g.opponent == null) { book.learn(result, engineWhite = !g.userWhite); repo.saveBook(book); bookSize = book.size }
            analysisProgress = null
            if (shown?.id == g.id) shown = done
            history = repo.games()
        }
    }

    fun exportPgn(g: SavedGame) = GameStore.pgn(g)

    override fun onCleared() { playEngine?.close() }
}
