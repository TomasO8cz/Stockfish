import Foundation
import SwiftUI
import TvrdyCore

struct Hint: Identifiable { let id = UUID(); let move: Move; let san: String; let eval: String }

enum Screen { case home, game, analysis, history, settings }

func evalText(_ cp: Int) -> String {
    if abs(cp) >= Accuracy.mateCp - 200 { return cp > 0 ? "mat" : "-mat" }
    return String(format: "%+.1f", Double(cp) / 100.0)
}

final class GameModel: ObservableObject {
    private let store = Store()
    private let defaults = UserDefaults.standard
    private let engine = SharedEngine.shared

    @Published var screen: Screen = .home
    @Published private(set) var game = ChessGame()
    @Published private(set) var version = 0
    @Published var userWhite = true
    @Published var strength = Preset.club.strength
    @Published var thinking = false
    @Published var status = ""
    @Published var hints: [Hint]? = nil
    @Published var hintBusy = false
    @Published var trainingGame = false
    @Published var whiteMs = 0
    @Published var blackMs = 0
    @Published var clockEnabled = false
    @Published var history: [SavedGame] = []
    @Published var shown: SavedGame? = nil
    @Published var analysisProgress: (Int, Int)? = nil
    @Published var rating: PlayerRating
    @Published var bookSize = 0

    // ---- settings (persisted) ----
    @Published var presetId: String { didSet { defaults.set(presetId, forKey: "preset") } }
    @Published var customElo: Int { didSet { defaults.set(customElo, forKey: "customElo") } }
    @Published var useCustomElo: Bool { didSet { defaults.set(useCustomElo, forKey: "useCustom") } }
    @Published var adaptive: Bool { didSet { defaults.set(adaptive, forKey: "adaptive") } }
    @Published var training: Bool { didSet { defaults.set(training, forKey: "training") } }
    @Published var timeMin: Int { didSet { defaults.set(timeMin, forKey: "timeMin") } }
    @Published var incSec: Int { didSet { defaults.set(incSec, forKey: "incSec") } }
    @Published var background: String { didSet { defaults.set(background, forKey: "bg") } }   // light | dark | ice
    @Published var boardTheme: String { didSet { defaults.set(boardTheme, forKey: "board") } } // classic | ice | green

    private var book: ExperienceBook
    private var gen = 0
    private var gameId = ""
    private var startedAt = 0.0
    private var clockTimer: Timer?

    init() {
        rating = store.loadRating()
        book = store.loadBook()
        bookSize = book.size
        presetId = defaults.string(forKey: "preset") ?? Preset.beginner.rawValue
        customElo = defaults.object(forKey: "customElo") as? Int ?? 1200
        useCustomElo = defaults.bool(forKey: "useCustom")
        adaptive = defaults.bool(forKey: "adaptive")
        training = defaults.bool(forKey: "training")
        timeMin = defaults.integer(forKey: "timeMin")
        incSec = defaults.integer(forKey: "incSec")
        background = defaults.string(forKey: "bg") ?? "ice"
        boardTheme = defaults.string(forKey: "board") ?? "classic"
        history = store.games()
        // Load the engine and network in the background so the first move is quick.
        DispatchQueue.global(qos: .utility).async { [engine] in _ = try? engine.withEngine { _ in } }
    }

    var preset: Preset { Preset(rawValue: presetId) ?? .beginner }
    var chosenStrength: Strength {
        useCustomElo ? Strength.forElo(customElo, moveTimeMs: 600) : preset.strength
    }

    var board: Board { _ = version; return game.board }
    var lastMove: Move? { _ = version; return game.moves.last }
    var userToMove: Bool { board.whiteToMove == userWhite }

    // ---- game flow ----
    func newGame(white: Bool) {
        userWhite = white
        let s = chosenStrength
        strength = (adaptive && rating.games > 0) ? rating.adaptiveStrength(moveTimeMs: s.moveTimeMs) : s
        game = ChessGame(); version += 1
        trainingGame = training; hints = nil; gen += 1
        clockEnabled = timeMin > 0
        whiteMs = timeMin * 60_000; blackMs = whiteMs
        gameId = String(Int(Date().timeIntervalSince1970 * 1000)); startedAt = Date().timeIntervalSince1970 * 1000
        status = ""; thinking = false; screen = .game
        startClock()
        if !white { engineMove() }
    }

    func userMove(from: Int, to: Int) {
        guard !thinking, userToMove, game.result() == "*" else { return }
        let m = game.board.legalMoves().first { $0.from == from && $0.to == to && $0.promo == Piece.Q }
            ?? Move(from: from, to: to)
        guard game.play(m.uci) else { return }
        hints = nil
        addIncrement(white: userWhite)
        version += 1
        afterMove()
    }

    private func afterMove() {
        if game.result() != "*" { finishGame(); return }
        if !userToMove { engineMove() }
    }

    private func addIncrement(white: Bool) {
        guard clockEnabled else { return }
        if white { whiteMs += incSec * 1000 } else { blackMs += incSec * 1000 }
    }

    private func startClock() {
        clockTimer?.invalidate(); clockTimer = nil
        guard clockEnabled else { return }
        clockTimer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in
            self?.tick()
        }
    }

    private func tick() {
        guard status.isEmpty, clockEnabled else { return }
        if board.whiteToMove { whiteMs -= 100 } else { blackMs -= 100 }
        if whiteMs <= 0 || blackMs <= 0 {
            let whiteFlag = whiteMs <= 0
            if whiteFlag { whiteMs = 0 } else { blackMs = 0 }
            finishGame(forced: whiteFlag ? "0-1" : "1-0", note: " (vypršel čas)")
        }
    }

    private func engineMove() {
        thinking = true
        let g = gen
        var st = strength
        let remaining = userWhite ? blackMs : whiteMs
        if clockEnabled { st.moveTimeMs = min(st.moveTimeMs, max(100, remaining / 30)) }
        let snapshot = game.uciMoves, fen = game.board.fen(), b = game.board
        let book = self.book
        DispatchQueue.global(qos: .userInitiated).async { [engine] in
            let legal: (String) -> Bool = { b.parseUci($0) != nil }
            var uci: String?
            if !(st.limitStrength && st.elo < 2200) { uci = book.probe(fen, legal: legal) }
            if uci == nil {
                let best = try? engine.withEngine { try $0.chooseMove(snapshot, st) }
                let fallback = b.legalMoves().first?.uci
                if st.blunderPct > 0 || st.randomPct > 0 { uci = best ?? fallback }
                else { uci = book.correct(fen, searched: (best ?? fallback) ?? "", legal: legal) }
            }
            DispatchQueue.main.async {
                guard g == self.gen, self.status.isEmpty else { if g == self.gen { self.thinking = false }; return }
                if let u = uci { self.game.play(u) }
                self.addIncrement(white: !self.userWhite)
                self.version += 1; self.thinking = false
                self.afterMove()
            }
        }
    }

    // ---- training ----
    func requestHint() {
        guard trainingGame, !thinking, !hintBusy, userToMove, game.result() == "*" else { return }
        hintBusy = true
        let moves = game.uciMoves, b = game.board
        DispatchQueue.global(qos: .userInitiated).async { [engine] in
            let lines = (try? engine.withEngine { e -> [EngineLine] in
                try e.applyStrength(.full)
                return try e.search(nil, moves, SearchLimit(moveTimeMs: 1000), multiPv: 3).lines
            }) ?? []
            DispatchQueue.main.async {
                if self.game.moves.count == moves.count {
                    self.hints = lines.compactMap { l in
                        guard let u = l.pv.first, let m = b.parseUci(u) else { return nil }
                        return Hint(move: m, san: b.san(m), eval: evalText(l.score))
                    }
                }
                self.hintBusy = false
            }
        }
    }

    func takeBack() {
        guard trainingGame, !thinking, status.isEmpty, userToMove, game.moves.count >= 2 else { return }
        game.undo(2); hints = nil; version += 1
    }

    func resign() {
        guard game.result() == "*" else { return }
        finishGame(forced: userWhite ? "0-1" : "1-0")
    }

    // ---- finishing and analysis ----
    private func finishGame(forced: String? = nil, note: String = "") {
        clockTimer?.invalidate(); clockTimer = nil
        let result = forced ?? game.result()
        let won = (result == "1-0") == userWhite
        status = (result == "1/2-1/2" ? "Remíza" : (won ? "Vyhráli jste" : "Prohráli jste")) + note
        let saved = SavedGame(id: gameId, startedAt: startedAt, userWhite: userWhite, engineElo: strength.elo,
                              moves: game.uciMoves, result: result, training: trainingGame)
        store.save(saved)
        if !trainingGame, let score = saved.userScore {
            rating = rating.after(opponentElo: strength.limitStrength ? strength.elo : Strength.maxElo, score: score)
            store.saveRating(rating)
        }
        shown = saved
        analyze(saved)
    }

    func analyze(_ g: SavedGame) {
        shown = g; screen = .analysis
        if g.analysis != nil { return }
        analysisProgress = (0, g.moves.count + 1)
        DispatchQueue.global(qos: .utility).async { [engine] in
            let result = try? engine.withEngine { e -> GameAnalysis in
                try e.applyStrength(.full)
                return try GameAnalyzer(engine: e, depth: 14).analyze(g.moves) { d, t in
                    DispatchQueue.main.async { self.analysisProgress = (d, t) }
                }
            }
            DispatchQueue.main.async {
                self.analysisProgress = nil
                guard let result = result else { return }
                var done = g; done.analysis = result
                self.store.save(done)
                self.book.learn(result, engineWhite: !g.userWhite)
                self.store.saveBook(self.book); self.bookSize = self.book.size
                if self.shown?.id == g.id { self.shown = done }
                self.history = self.store.games()
            }
        }
    }

    func go(_ s: Screen) { screen = s; if s == .history { history = store.games() } }
}
