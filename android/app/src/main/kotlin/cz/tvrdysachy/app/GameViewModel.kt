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

enum class Screen { HOME, GAME, ANALYSIS, HISTORY }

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
    var strength by mutableStateOf(Preset.CLUB.strength); private set
    private val prefs = app.getSharedPreferences("settings", 0)
    var adaptive by mutableStateOf(prefs.getBoolean("adaptive", false))
    var training by mutableStateOf(prefs.getBoolean("training", false))   // home-screen choice for the next game
    var timeMin by mutableIntStateOf(prefs.getInt("timeMin", 0))         // minutes per side, 0 = no clock
    var incSec by mutableIntStateOf(prefs.getInt("incSec", 0))           // seconds added after each move
    var clockEnabled by mutableStateOf(false); private set
    var whiteMs by mutableLongStateOf(0L); private set
    var blackMs by mutableLongStateOf(0L); private set
    private var clockJob: Job? = null
    private var gen = 0
    fun persistSettings() = prefs.edit().putBoolean("adaptive", adaptive).putBoolean("training", training)
        .putInt("timeMin", timeMin).putInt("incSec", incSec).apply()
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
                    finishGame(if (whiteFlag) "0-1" else "1-0", " (vypršel čas)")
                }
            }
        }
    }

    private fun addIncrement(white: Boolean) {
        if (!clockEnabled) return
        val d = incSec * 1000L
        if (white) whiteMs += d else blackMs += d
    }

    fun go(s: Screen) { screen = s; if (s == Screen.HISTORY) history = repo.games() }

    fun newGame(white: Boolean, s: Strength) {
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
        if (!userToMove) engineMove()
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
                    e.applyStrength(st)
                    val r = e.search(null, snapshot, st.limit())
                    book.correct(fen, r.best ?: b.legalMoves().first().uci, legal)
                }
            }
            if (g != gen || status.isNotEmpty()) { if (g == gen) thinking = false; return@launch }
            game.play(uci); addIncrement(!userWhite); version++; thinking = false
            afterMove()
        }
    }

    fun resign() {
        if (game.result() != "*") return
        finishGame(if (userWhite) "0-1" else "1-0")
    }

    private fun finishGame(forced: String? = null, note: String = "") {
        clockJob?.cancel()
        val result = forced ?: game.result()
        status = when (result) { "1/2-1/2" -> "Remíza"; else -> if ((result == "1-0") == userWhite) "Vyhráli jste" else "Prohráli jste" } + note
        val saved = SavedGame(gameId, startedAt, userWhite, strength.elo, game.uciMoves, result, training = trainingGame)
        repo.saveGame(saved)
        if (!trainingGame) saved.userScore()?.let { rating = rating.after(if (strength.limitStrength) strength.elo else Strength.MAX_ELO, it); repo.saveRating(rating) }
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
            book.learn(result, engineWhite = !g.userWhite); repo.saveBook(book); bookSize = book.size
            analysisProgress = null
            if (shown?.id == g.id) shown = done
            history = repo.games()
        }
    }

    fun exportPgn(g: SavedGame) = GameStore.pgn(g)

    override fun onCleared() { playEngine?.close() }
}
