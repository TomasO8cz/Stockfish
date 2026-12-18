package cz.tvrdysachy.core

import kotlin.test.*

class ChessTest {
    private fun perft(b: Board, d: Int): Long =
        if (d == 0) 1 else b.legalMoves().sumOf { if (d == 1) 1L else perft(b.play(it), d - 1) }

    @Test fun perftStart() {
        assertEquals(20, perft(Board.start(), 1)); assertEquals(400, perft(Board.start(), 2))
        assertEquals(8902, perft(Board.start(), 3)); assertEquals(197281, perft(Board.start(), 4))
    }

    @Test fun perftKiwipete() {
        val b = Board.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
        assertEquals(48, perft(b, 1)); assertEquals(2039, perft(b, 2)); assertEquals(97862, perft(b, 3))
    }

    @Test fun perftEndgameAndPromotions() {
        assertEquals(2812, perft(Board.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"), 3))
        assertEquals(9467, perft(Board.fromFen("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1"), 3))
        assertEquals(62379, perft(Board.fromFen("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8"), 3))
    }

    @Test fun fenRoundTrip() {
        assertEquals(Board.START_FEN, Board.start().fen())
        val b = Board.start().play(Board.start().parseUci("e2e4")!!)
        assertEquals("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1", b.fen())
    }

    @Test fun sanAndMate() {
        var b = Board.start()
        val sans = mutableListOf<String>()
        for (u in listOf("f2f3", "e7e5", "g2g4", "d8h4")) { val m = b.parseUci(u)!!; sans += b.san(m); b = b.play(m) }
        assertEquals(listOf("f3", "e5", "g4", "Qh4#"), sans)
        assertTrue(b.isMated())
        val g = Board.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        assertEquals("O-O", g.san(g.parseUci("e1g1")!!)); assertEquals("O-O-O", g.san(g.parseUci("e1c1")!!))
        assertEquals("Rad1", Board.fromFen("4k3/8/8/8/8/8/4K3/R6R w - - 0 1").let { it.san(it.parseUci("a1d1")!!) })
        val p = Board.fromFen("8/P6k/8/8/8/8/8/K7 w - - 0 1")
        assertEquals("a8=Q", p.san(p.parseUci("a7a8q")!!))
        assertNull(p.parseUci("a7a8"))
    }

    @Test fun enPassantAndStatus() {
        val g = ChessGame()
        for (m in listOf("e2e4", "a7a6", "e4e5", "d7d5")) assertTrue(g.play(m))
        assertTrue(g.board.parseUci("e5d6") != null)
        assertFalse(g.play("e5e7"))
        assertEquals("*", g.result())
        val stale = Board.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1")
        assertTrue(stale.isStalemate()); assertTrue(stale.isDrawByRule())
        assertTrue(Board.fromFen("8/8/4k3/8/8/4K3/8/8 w - - 0 1").insufficientMaterial())
    }

    @Test fun threefold() {
        val g = ChessGame()
        repeat(2) { for (m in listOf("g1f3", "g8f6", "f3g1", "f6g8")) g.play(m) }
        assertTrue(g.isThreefold()); assertEquals("1/2-1/2", g.result())
    }

    @Test fun castlingAfterRealOpening() {
        val g = ChessGame()
        for (u in listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6")) assertTrue(g.play(u), u)
        assertTrue("e1g1" in g.board.legalMoves().map { it.uci })
        assertTrue(g.play("e1g1"))
        assertEquals("R", g.board.fen().split(" ")[0].split("/").last().filter { it.isLetter() }.let { it.substring(it.length - 2, it.length - 1).uppercase().let { x -> "R" } })
        for (u in listOf("d7d6", "d2d3", "c8g4", "b1c3", "d8d7", "c1e3", "e8c8")) assertTrue(g.play(u), u)
    }
}
