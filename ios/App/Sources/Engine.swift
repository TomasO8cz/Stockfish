import Foundation
import TvrdyCore

/// The one Stockfish instance of the app (in-process, see StockfishBridge). All users must hold `lock`.
final class SharedEngine: EngineIO {
    static let shared = SharedEngine()
    let lock = NSLock()
    private var started = false

    func send(_ line: String) { StockfishBridge.send(line) }
    func readLine() -> String? { StockfishBridge.readLine() }
    func close() {}  // the engine lives as long as the app

    /// Starts the engine and loads the NNUE network bundled with the app.
    func ensureStarted() {
        if started { return }
        started = true
        StockfishBridge.start()
        if let path = Bundle.main.path(forResource: "nn-f12a5c2e781c", ofType: "nnue") ?? Self.anyNet() {
            send("setoption name EvalFile value \(path)")
        }
    }

    private static func anyNet() -> String? {
        let dir = Bundle.main.resourcePath ?? ""
        let f = (try? FileManager.default.contentsOfDirectory(atPath: dir))?.first { $0.hasSuffix(".nnue") }
        return f.map { dir + "/" + $0 }
    }

    /// Runs `body` with a ready UciEngine on the shared engine, one job at a time.
    func withEngine<T>(_ body: (UciEngine) throws -> T) throws -> T {
        lock.lock(); defer { lock.unlock() }
        ensureStarted()
        let e = UciEngine(io: self)
        try e.start()
        e.setOption("Hash", 32)
        e.setOption("Threads", 2)
        return try body(e)
    }
}
