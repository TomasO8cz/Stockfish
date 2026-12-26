import XCTest
@testable import TvrdyCore

final class ProcessIO: EngineIO {
    let p = Process(), inp = Pipe(), out = Pipe()
    var buf = Data()
    init(path: String) {
        p.executableURL = URL(fileURLWithPath: path); p.standardInput = inp; p.standardOutput = out
        try! p.run()
    }
    func send(_ line: String) { inp.fileHandleForWriting.write((line + "\n").data(using: .utf8)!) }
    func readLine() -> String? {
        while true {
            if let i = buf.firstIndex(of: 10) {
                let l = String(data: buf[..<i], encoding: .utf8); buf.removeSubrange(...i); return l
            }
            let d = out.fileHandleForReading.availableData
            if d.isEmpty { return nil }
            buf.append(d)
        }
    }
    func close() { p.terminate() }
}

final class CoreTests: XCTestCase {
    func testPerft() {
        XCTAssertEqual(Board.start().perft(3), 8902)
        let kiwipete = try! Board.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1")
        XCTAssertEqual(kiwipete.perft(3), 97862)
        let pos3 = try! Board.fromFen("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1")
        XCTAssertEqual(pos3.perft(4), 43238)
    }
    func testSanAndResult() {
        let g = ChessGame()
        for m in ["f2f3", "e7e5", "g2g4", "d8h4"] { XCTAssertTrue(g.play(m)) }
        XCTAssertEqual(g.result(), "0-1")
        var b = Board.start()
        var sans = [String]()
        for m in ["e2e4", "e7e5", "g1f3", "b8c6", "f1b5"] { let mv = b.parseUci(m)!; sans.append(b.san(mv)); b = b.play(mv) }
        XCTAssertEqual(sans, ["e4", "e5", "Nf3", "Nc6", "Bb5"])
    }
    func testAccuracyAndStrength() {
        XCTAssertEqual(Accuracy.winPercent(0), 50, accuracy: 0.01)
        XCTAssertEqual(Strength.forElo(100).randomPct, 90)
        XCTAssertEqual(Strength.forElo(1400).limitStrength, true)
        XCTAssertFalse(Strength.forElo(3500).limitStrength)
    }
    func testBookRoundTrip() {
        let b = ExperienceBook.deserialize("a b c d|e2e4|20|16|2|1|e2e3:2")
        XCTAssertEqual(b.size, 1)
        XCTAssertEqual(ExperienceBook.deserialize(b.serialize()).serialize(), b.serialize())
    }
    func testRealEngineAnalysis() throws {
        guard let path = ProcessInfo.processInfo.environment["STOCKFISH_PATH"] else { throw XCTSkip("STOCKFISH_PATH not set") }
        let e = UciEngine(io: ProcessIO(path: path))
        try e.start(); defer { e.close() }
        let a = try GameAnalyzer(engine: e, depth: 8).analyze(["e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6"])
        XCTAssertEqual(a.moves.count, 6)
        let s = try e.chooseMove(["e2e4"], Strength.forElo(1500, moveTimeMs: 100))
        XCTAssertNotNil(s)
    }
}
