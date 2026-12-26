package cz.tvrdysachy.core

import kotlin.math.abs
import kotlin.test.*

/** Scripted engine: answers `go` from a map of "moves so far" -> (cp, best, pv). */
class FakeEngine(private val script: (List<String>) -> Triple<Int, String, List<String>>) : EngineIo {
    private val out = ArrayDeque<String>()
    private var moves = listOf<String>()
    val sent = mutableListOf<String>()
    override fun send(line: String) {
        sent += line
        when {
            line == "uci" -> { out += "id name FakeFish"; out += "uciok" }
            line == "isready" -> out += "readyok"
            line.startsWith("position") -> moves = line.substringAfter("moves ", "").split(" ").filter { it.isNotEmpty() }
            line.startsWith("go") -> {
                val (cp, best, pv) = script(moves)
                out += "info depth 3 multipv 1 score cp 5 pv $best"
                out += "info depth 18 multipv 1 score cp $cp nodes 1 pv ${pv.joinToString(" ")}"
                out += "bestmove $best"
            }
        }
    }
    override fun readLine(): String? = out.removeFirstOrNull()
    override fun close() {}
}

class CoreTest {
    @Test fun winPercentIsSymmetricAndMonotonic() {
        assertEquals(50.0, Accuracy.winPercent(0), 1e-9)
        assertEquals(100.0, Accuracy.winPercent(300) + Accuracy.winPercent(-300), 1e-9)
        assertTrue(Accuracy.winPercent(100) > Accuracy.winPercent(50))
        assertTrue(Accuracy.winPercent(90) in 57.0..59.5)
    }

    @Test fun moveAccuracyAndClasses() {
        assertEquals(100.0, Accuracy.moveAccuracy(0.0), 1e-6)
        assertTrue(Accuracy.moveAccuracy(10.0) < Accuracy.moveAccuracy(5.0))
        assertEquals(MoveClass.BEST, Accuracy.classify(0.0, true))
        assertEquals(MoveClass.GOOD, Accuracy.classify(5.0, false))
        assertEquals(MoveClass.INACCURACY, Accuracy.classify(10.0, false))
        assertEquals(MoveClass.MISTAKE, Accuracy.classify(20.0, false))
        assertEquals(MoveClass.BLUNDER, Accuracy.classify(35.0, false))
        assertTrue(Accuracy.gameAccuracy(listOf(100.0, 100.0, 5.0)) < Accuracy.gameAccuracy(listOf(70.0, 70.0, 70.0)) + 20)
    }

    @Test fun parsesInfoLines() {
        val l = UciEngine.parseInfo("info depth 20 seldepth 30 multipv 2 score cp -34 nodes 5 nps 1 pv e2e4 e7e5")!!
        assertEquals(2, l.multiPv); assertEquals(20, l.depth); assertEquals(-34, l.cp); assertEquals(listOf("e2e4", "e7e5"), l.pv)
        val m = UciEngine.parseInfo("info depth 5 score mate 3 pv a1a2")!!
        assertEquals(Accuracy.MATE_CP - 3, m.score)
        assertNull(UciEngine.parseInfo("info depth 5 score cp 10 lowerbound pv a1a2"))
        assertNull(UciEngine.parseInfo("info string hello"))
    }

    @Test fun strengthMapping() {
        val s = Strength.forElo(1700, 500)
        assertTrue(s.limitStrength); assertEquals(1700, s.elo)
        assertFalse(Strength.forElo(3500).limitStrength)
        assertEquals(100, Strength.MIN_ELO); assertEquals(100, Strength.forElo(0).elo)
        assertTrue(Strength.forElo(100).randomPct >= 85 && Strength.forElo(1000).randomPct == 0)
        assertEquals(100, Preset.BEGINNER.strength.elo)
        val weak = Strength.forElo(700, 100)
        assertTrue(weak.blunderPct > 40 && weak.depth == 1 && weak.limitStrength)
        assertTrue(Strength.forElo(1500).blunderPct == 0)
        val io = FakeEngine { Triple(0, "e2e4", listOf("e2e4")) }
        UciEngine(io).apply { start(); applyStrength(s) }
        assertTrue("setoption name UCI_Elo value 1700" in io.sent)
    }

    @Test fun ratingMovesTowardResults() {
        var r = PlayerRating()
        repeat(5) { r = r.after(1200, 1.0) }
        assertTrue(r.rating > 1250)
        val after = r.after(r.rating.toInt(), 0.0)
        assertTrue(after.rating < r.rating)
    }

    // 1.e4 e5 2.Qh5 Nc6 3.Qxf7# : White's engine-best Qh5?? is scripted as a mistake only for illustration.
    @Test fun analyzesBlunderAndSummarizes() {
        // Fool's mate: 1.f3 e5 2.g4?? Qh4#. White's g4 blunders (eval swings), Black's replies are best.
        val moves = listOf("f2f3", "e7e5", "g2g4", "d8h4")
        val engine = FakeEngine { m ->
            when (m.size) {
                0 -> Triple(0, "e2e4", listOf("e2e4"))
                1 -> Triple(30, "e7e5", listOf("e7e5"))        // black to move, +30 for black
                2 -> Triple(10, "e2e4", listOf("e2e4"))        // white to move, +10
                3 -> Triple(900, "d8h4", listOf("d8h4"))       // black to move, winning
                else -> error("unexpected")
            }
        }
        val uci = UciEngine(engine).also { it.start() }
        val a = GameAnalyzer(uci, 18).analyze(moves)
        assertEquals(4, a.moves.size)
        assertEquals("f3", a.moves[0].san); assertEquals("Qh4#", a.moves[3].san)
        val g4 = a.moves[2]
        // before +10 for white, after black wins: -900 -> huge drop
        assertEquals(MoveClass.BLUNDER, g4.cls)
        assertEquals("e4", g4.bestSan)
        assertEquals(MoveClass.BEST, a.moves[1].cls)
        assertEquals(MoveClass.BEST, a.moves[3].cls)
        assertTrue(a.white.accuracy < a.black.accuracy)
        assertEquals(1, a.white.blunders)
        assertEquals(100.0, a.black.accuracy, 0.01)
    }

    @Test fun bookLearnsAndCorrects() {
        val moves = listOf("f2f3", "e7e5", "g2g4", "d8h4")
        val engine = FakeEngine { m -> if (m.size == 2) Triple(10, "e2e4", listOf("e2e4")) else if (m.size == 3) Triple(900, "d8h4", listOf("d8h4")) else Triple(0, moves.getOrElse(m.size) { "a2a3" }, listOf("x")) }
        val a = GameAnalyzer(UciEngine(engine).also { it.start() }).analyze(moves)
        val book = ExperienceBook()
        book.learn(a, engineWhite = true)
        val fen = a.moves[2].fenBefore
        assertEquals("e2e4", book.probe(fen, minDepth = 10)) // engine's own blunder g4 is avoided, best stored
        assertEquals("e2e4", book.correct(fen, "g2g4"))
        assertEquals("a2a3", book.correct(fen, "a2a3"))
        val copy = ExperienceBook.deserialize(book.serialize())
        assertEquals(book.size, copy.size)
        assertEquals("e2e4", copy.correct(fen, "g2g4"))
        val other = ExperienceBook(); other.learn(a, engineWhite = false)
        assertEquals(1, other.troublePositions().size) // human (white) erred once
    }

    @Test fun gameRoundTripAndPgn() {
        val g = SavedGame("1", 0L, true, 1700, listOf("e2e4", "e7e5"), "*")
        assertEquals(g, GameStore.decode(GameStore.encode(g)))
        assertTrue(GameStore.pgn(g).contains("1. e4 e5"))
        assertEquals(null, g.userScore())
    }

    /** Runs against a real desktop Stockfish when STOCKFISH_PATH / -Dstockfish.path is set. */
    @Test fun realStockfishAnalysis() {
        val path = System.getProperty("stockfish.path").orEmpty()
        if (path.isBlank()) return
        UciEngine(ProcessEngineIo(listOf(path))).use { e ->
            e.start()
            assertTrue(e.name.startsWith("Stockfish"))
            e.applyStrength(Strength.forElo(1500, 100))
            val r = e.search(null, emptyList(), SearchLimit(moveTimeMs = 100))
            assertNotNull(r.best)
            // weakest level: always returns a legal move, and over many tries not always the best one
            val start = Board.start()
            val picks = (1..30).map { e.chooseMove(emptyList(), Strength.forElo(700, 100))!! }
            assertTrue(picks.all { start.parseUci(it) != null })
            assertTrue(picks.toSet().size > 1)
            e.applyStrength(Strength.FULL)
            val a = GameAnalyzer(e, depth = 12).analyze(listOf("f2f3", "e7e5", "g2g4", "d8h4"))
            assertEquals(MoveClass.BLUNDER, a.moves[2].cls)
            assertTrue(a.moves[3].san == "Qh4#")
            assertTrue(abs(a.black.accuracy - 100.0) < 15.0)
        }
    }

    @Test
    fun undoTakesBackMoves() {
        val g = ChessGame()
        g.play("e2e4"); g.play("e7e5"); g.play("g1f3")
        g.undo(2)
        assertEquals(listOf("e2e4"), g.uciMoves)
        assertEquals(Board.start().play(Board.start().parseUci("e2e4")!!).fen(), g.board.fen())
        g.undo(10)
        assertEquals(Board.START_FEN, g.board.fen())
    }

    @Test
    fun peerLinkExchangesMessages() {
        PeerServer(0).use { server ->
            var hostSaw: PeerMsg? = null
            val t = Thread {
                server.accept().use { l ->
                    l.send(PeerMsg.Hello("Host")); l.send(PeerMsg.Start(true, 5, 3))
                    hostSaw = l.receive(); l.send(PeerMsg.Move("e7e5")); l.send(PeerMsg.Resign)
                }
            }
            t.start()
            PeerLink.connect("127.0.0.1", server.port).use { c ->
                assertEquals(PeerMsg.Hello("Host"), c.receive())
                assertEquals(PeerMsg.Start(true, 5, 3), c.receive())
                c.send(PeerMsg.Move("e2e4"))
                assertEquals(PeerMsg.Move("e7e5"), c.receive())
                assertEquals(PeerMsg.Resign, c.receive())
                assertNull(c.receive())
            }
            t.join(2000)
            assertEquals(PeerMsg.Move("e2e4"), hostSaw)
        }
        assertNull(PeerMsg.decode("MOVE"))
        assertNull(PeerMsg.decode("garbage"))
    }
}
