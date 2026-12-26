import SwiftUI
import TvrdyCore

struct Palette {
    let bg: Color, text: Color, card: Color, accent: Color
    static func of(_ model: GameModel) -> Palette {
        switch model.background {
        case "dark": return Palette(bg: Color(red: 0.08, green: 0.09, blue: 0.11), text: .white, card: Color.white.opacity(0.08), accent: Color(red: 0.4, green: 0.7, blue: 1))
        case "light": return Palette(bg: Color(red: 0.96, green: 0.96, blue: 0.97), text: .black, card: Color.black.opacity(0.06), accent: Color(red: 0.1, green: 0.4, blue: 0.8))
        default: return Palette(bg: Color(red: 0.09, green: 0.16, blue: 0.26), text: .white, card: Color.white.opacity(0.12), accent: Color(red: 0.55, green: 0.85, blue: 1))
        }
    }
}

struct RootView: View {
    @EnvironmentObject var model: GameModel
    var body: some View {
        let p = Palette.of(model)
        ZStack {
            if model.background == "ice" {
                Image("IceBackground").resizable().scaledToFill().ignoresSafeArea().overlay(Color.black.opacity(0.35).ignoresSafeArea())
            } else { p.bg.ignoresSafeArea() }
            Group {
                switch model.screen {
                case .home: HomeView()
                case .game: GameView()
                case .analysis: AnalysisView()
                case .history: HistoryView()
                case .settings: SettingsView()
                }
            }
            .foregroundColor(p.text)
        }
    }
}

struct Card<Content: View>: View {
    @EnvironmentObject var model: GameModel
    let content: Content
    init(@ViewBuilder _ c: () -> Content) { content = c() }
    var body: some View {
        content.padding(12).frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.of(model).card).cornerRadius(14)
    }
}

struct HomeView: View {
    @EnvironmentObject var model: GameModel
    var body: some View {
        let p = Palette.of(model)
        ScrollView {
            VStack(spacing: 14) {
                Text("Tvrdý Šachy").font(.largeTitle.bold()).padding(.top, 20)
                Text("Hodnocení: \(Int(model.rating.rating)) (\(model.rating.games) partií) · kniha: \(model.bookSize) pozic")
                    .font(.footnote).opacity(0.8)
                Card {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Obtížnost").font(.headline)
                        Toggle("Vlastní Elo", isOn: $model.useCustomElo).tint(p.accent)
                        if model.useCustomElo {
                            Text("Elo: \(model.customElo)")
                            Slider(value: Binding(get: { Double(model.customElo) }, set: { model.customElo = Int($0 / 50) * 50 == 0 ? 100 : Int($0 / 50) * 50 }),
                                   in: 100...3200).tint(p.accent)
                        } else {
                            ForEach(Preset.allCases) { pr in
                                Button { model.presetId = pr.rawValue } label: {
                                    HStack {
                                        Image(systemName: model.presetId == pr.rawValue ? "largecircle.fill.circle" : "circle")
                                        Text(pr.label)
                                        Spacer()
                                        Text(pr == .full ? "" : "\(pr.strength.elo)").opacity(0.7)
                                    }
                                }.foregroundColor(p.text)
                            }
                        }
                        Toggle("Adaptivní obtížnost", isOn: $model.adaptive).tint(p.accent)
                        Toggle("Trénink (rady, vracení tahů)", isOn: $model.training).tint(p.accent)
                    }
                }
                Card {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Hodiny").font(.headline)
                        Stepper("Minuty na hráče: \(model.timeMin == 0 ? "bez hodin" : String(model.timeMin))", value: $model.timeMin, in: 0...180, step: 1)
                        Stepper("Přídavek na tah: \(model.incSec) s", value: $model.incSec, in: 0...60)
                    }
                }
                HStack(spacing: 10) {
                    bigButton("Hrát bílými", p) { model.newGame(white: true) }
                    bigButton("Hrát černými", p) { model.newGame(white: false) }
                }
                HStack(spacing: 10) {
                    bigButton("Historie", p) { model.go(.history) }
                    bigButton("Nastavení", p) { model.go(.settings) }
                }
            }.padding(16)
        }
    }

    func bigButton(_ t: String, _ p: Palette, _ a: @escaping () -> Void) -> some View {
        Button(action: a) {
            Text(t).font(.headline).frame(maxWidth: .infinity).padding(.vertical, 14)
                .background(p.accent).foregroundColor(.black).cornerRadius(12)
        }
    }
}

func boardColors(_ theme: String) -> (Color, Color) {
    switch theme {
    case "ice": return (Color(red: 0.86, green: 0.93, blue: 0.98), Color(red: 0.42, green: 0.62, blue: 0.80))
    case "green": return (Color(red: 0.93, green: 0.93, blue: 0.82), Color(red: 0.46, green: 0.59, blue: 0.34))
    default: return (Color(red: 0.94, green: 0.85, blue: 0.71), Color(red: 0.71, green: 0.53, blue: 0.39))
    }
}

func pieceGlyph(_ p: Int) -> String {
    let g = ["♟\u{FE0E}", "♞", "♝", "♜", "♛", "♚"]
    return g[abs(p) - 1]
}

struct BoardView: View {
    let board: Board
    let whiteBottom: Bool
    let selected: Int
    let targets: Set<Int>
    let last: Move?
    let theme: String
    let onTap: (Int) -> Void

    var body: some View {
        GeometryReader { geo in
            let size = min(geo.size.width, geo.size.height)
            let cell = size / 8
            let (light, dark) = boardColors(theme)
            ZStack(alignment: .topLeading) {
                ForEach(0..<64, id: \.self) { i in
                    let col = i % 8, row = i / 8
                    let file = whiteBottom ? col : 7 - col
                    let rank = whiteBottom ? 7 - row : row
                    let sq = rank * 8 + file
                    ZStack {
                        Rectangle().fill((file + rank) % 2 == 0 ? dark : light)
                        if let l = last, l.from == sq || l.to == sq { Rectangle().fill(Color.yellow.opacity(0.4)) }
                        if sq == selected { Rectangle().fill(Color.green.opacity(0.45)) }
                        let p = board.at(sq)
                        if p != 0 {
                            Text(pieceGlyph(p)).font(.system(size: cell * 0.8))
                                .foregroundColor(p > 0 ? .white : .black)
                                .shadow(color: p > 0 ? .black : .white.opacity(0.6), radius: 0.8)
                        }
                        if targets.contains(sq) { Circle().fill(Color.green.opacity(0.6)).frame(width: cell * 0.3, height: cell * 0.3) }
                    }
                    .frame(width: cell, height: cell)
                    .offset(x: CGFloat(col) * cell, y: CGFloat(row) * cell)
                    .onTapGesture { onTap(sq) }
                }
            }
            .frame(width: size, height: size)
        }.aspectRatio(1, contentMode: .fit)
    }
}

func clockString(_ ms: Int) -> String {
    let s = max(0, ms) / 1000
    return String(format: "%d:%02d", s / 60, s % 60)
}

struct GameView: View {
    @EnvironmentObject var model: GameModel
    @State private var selected = -1

    var body: some View {
        let p = Palette.of(model)
        let b = model.board
        let targets: Set<Int> = selected >= 0 ? Set(b.legalMoves().filter { $0.from == selected }.map { $0.to }) : []
        VStack(spacing: 10) {
            HStack {
                Button("Zpět") { model.go(.home) }
                Spacer()
                Text(model.strength.limitStrength ? "Soupeř: \(model.strength.elo) Elo" : "Soupeř: plná síla").font(.subheadline)
                Spacer()
                if model.status.isEmpty { Button("Vzdát") { model.resign() } }
            }.padding(.horizontal)
            if model.clockEnabled {
                HStack {
                    Text("Bílý \(clockString(model.whiteMs))")
                    Spacer()
                    Text("Černý \(clockString(model.blackMs))")
                }.font(.title3.monospacedDigit()).padding(.horizontal)
            }
            BoardView(board: b, whiteBottom: model.userWhite, selected: selected, targets: targets, last: model.lastMove, theme: model.boardTheme) { sq in
                tap(sq, b)
            }.padding(.horizontal, 8)
            Text(model.status.isEmpty ? (model.thinking ? "Soupeř přemýšlí…" : (model.userToMove ? "Jste na tahu" : "")) : model.status)
                .font(.headline)
            if model.trainingGame && model.status.isEmpty {
                HStack {
                    Button("Rada") { model.requestHint() }.disabled(model.hintBusy)
                    Button("Vrátit tah") { model.takeBack(); selected = -1 }
                }
                if let h = model.hints {
                    Text(h.map { "\($0.san) (\($0.eval))" }.joined(separator: "   ")).font(.callout)
                }
            }
            if !model.status.isEmpty {
                Button("Rozbor partie") { if let g = model.shown { model.analyze(g) } }
                    .padding(.horizontal, 20).padding(.vertical, 10).background(p.accent).foregroundColor(.black).cornerRadius(10)
            }
            Spacer()
        }
    }

    func tap(_ sq: Int, _ b: Board) {
        guard model.status.isEmpty, model.userToMove, !model.thinking else { return }
        if selected >= 0, b.legalMoves().contains(where: { $0.from == selected && $0.to == sq }) {
            model.userMove(from: selected, to: sq); selected = -1; return
        }
        let piece = b.at(sq)
        selected = (piece != 0 && (piece > 0) == model.userWhite) ? sq : -1
    }
}

func classColor(_ c: MoveClass) -> Color {
    switch c {
    case .best: return .green
    case .good: return Color(red: 0.6, green: 0.8, blue: 0.4)
    case .inaccuracy: return .yellow
    case .mistake: return .orange
    case .blunder: return .red
    }
}

struct AnalysisView: View {
    @EnvironmentObject var model: GameModel
    @State private var index = 0

    var body: some View {
        let p = Palette.of(model)
        VStack(spacing: 8) {
            HStack {
                Button("Zpět") { model.go(.home) }
                Spacer()
                if let g = model.shown { ShareLink(item: g.pgn()) { Text("Export PGN") } }
            }.padding(.horizontal)
            if let prog = model.analysisProgress {
                Text("Analyzuji… \(prog.0)/\(prog.1)")
                ProgressView(value: Double(prog.0), total: Double(max(prog.1, 1))).padding(.horizontal)
            }
            if let g = model.shown, let a = g.analysis {
                ScrollView {
                    VStack(spacing: 10) {
                        summary(a, g)
                        Card { evalGraph(a).frame(height: 90) }
                        if let m = a.moves[safe: index] { detail(m) }
                        Card {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("Tahy").font(.headline)
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 70), spacing: 6)], spacing: 6) {
                                    ForEach(Array(a.moves.enumerated()), id: \.offset) { i, m in
                                        Button { index = i } label: {
                                            Text("\(m.white ? "\(i / 2 + 1)." : "") \(m.san)\(m.cls.symbol)").font(.caption)
                                                .padding(4).frame(maxWidth: .infinity)
                                                .background(i == index ? p.accent.opacity(0.6) : classColor(m.cls).opacity(0.25)).cornerRadius(6)
                                        }.foregroundColor(p.text)
                                    }
                                }
                            }
                        }
                    }.padding(.horizontal, 12)
                }
            } else if model.analysisProgress == nil {
                Text("Rozbor není k dispozici.")
            }
            Spacer(minLength: 0)
        }
    }

    func summary(_ a: GameAnalysis, _ g: SavedGame) -> some View {
        let me = a.summary(whiteSide: g.userWhite), opp = a.summary(whiteSide: !g.userWhite)
        return Card {
            VStack(alignment: .leading, spacing: 4) {
                Text("Přesnost tahů").font(.headline)
                row("", "Vy", "Soupeř", bold: true)
                row("Přesnost", String(format: "%.1f %%", me.accuracy), String(format: "%.1f %%", opp.accuracy), bold: true)
                row("Prům. ztráta (cp)", String(format: "%.0f", me.acpl), String(format: "%.0f", opp.acpl))
                row("Nejlepší", "\(me.best)", "\(opp.best)")
                row("Dobré", "\(me.good)", "\(opp.good)")
                row("Nepřesnosti", "\(me.inaccuracies)", "\(opp.inaccuracies)")
                row("Chyby", "\(me.mistakes)", "\(opp.mistakes)")
                row("Hrubé chyby", "\(me.blunders)", "\(opp.blunders)")
            }
        }
    }

    func row(_ l: String, _ a: String, _ b: String, bold: Bool = false) -> some View {
        HStack {
            Text(l).frame(maxWidth: .infinity, alignment: .leading)
            Text(a).frame(width: 80)
            Text(b).frame(width: 80)
        }.font(bold ? .subheadline.bold() : .subheadline)
    }

    func detail(_ m: MoveAnalysis) -> some View {
        Card {
            VStack(alignment: .leading, spacing: 4) {
                Text("\(m.ply). půltah: \(m.san)\(m.cls.symbol) – \(m.cls.label)").font(.headline).foregroundColor(classColor(m.cls))
                Text("Hodnocení před: \(evalText(m.evalBeforeCp)) · po: \(evalText(m.evalAfterCp)) · přesnost \(Int(m.accuracy)) %").font(.footnote)
                if let b = m.bestSan, m.bestUci != m.uci { Text("Nejlepší tah: \(b)  (\(m.bestLine.joined(separator: " ")))").font(.footnote) }
            }
        }
    }

    func evalGraph(_ a: GameAnalysis) -> some View {
        GeometryReader { geo in
            Path { path in
                let n = max(a.moves.count - 1, 1)
                for (i, m) in a.moves.enumerated() {
                    let w = Accuracy.winPercent(m.whiteEvalAfter)
                    let pt = CGPoint(x: geo.size.width * CGFloat(i) / CGFloat(n), y: geo.size.height * (1 - CGFloat(w / 100)))
                    if i == 0 { path.move(to: pt) } else { path.addLine(to: pt) }
                }
            }.stroke(Color.cyan, lineWidth: 2)
        }
    }
}

struct HistoryView: View {
    @EnvironmentObject var model: GameModel
    var body: some View {
        VStack {
            HStack { Button("Zpět") { model.go(.home) }; Spacer() }.padding(.horizontal)
            let games = model.history
            let scored = games.filter { !$0.training && $0.userScore != nil }
            Text("Partií: \(games.count) · výhry \(scored.filter { $0.userScore == 1 }.count) · remízy \(scored.filter { $0.userScore == 0.5 }.count) · prohry \(scored.filter { $0.userScore == 0 }.count)")
                .font(.footnote)
            let accs = games.compactMap { $0.analysis?.summary(whiteSide: $0.userWhite).accuracy }
            if !accs.isEmpty { Text(String(format: "Průměrná přesnost: %.1f %%", accs.reduce(0, +) / Double(accs.count))).font(.footnote) }
            ScrollView {
                VStack(spacing: 8) {
                    ForEach(games) { g in
                        Button { model.analyze(g) } label: {
                            Card {
                                HStack {
                                    VStack(alignment: .leading) {
                                        Text(Date(timeIntervalSince1970: g.startedAt / 1000).formatted(date: .abbreviated, time: .shortened)).font(.subheadline)
                                        Text("\(resultText(g)) · Stockfish \(g.engineElo)\(g.training ? " · trénink" : "")").font(.caption)
                                    }
                                    Spacer()
                                    if let a = g.analysis { Text(String(format: "%.0f %%", a.summary(whiteSide: g.userWhite).accuracy)) }
                                }
                            }
                        }
                    }
                }.padding(.horizontal, 12)
            }
        }
    }
    func resultText(_ g: SavedGame) -> String {
        switch g.userScore { case 1: return "výhra"; case 0.5: return "remíza"; case 0: return "prohra"; default: return "nedohráno" }
    }
}

struct SettingsView: View {
    @EnvironmentObject var model: GameModel
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Button("Zpět") { model.go(.home) }
            Text("Nastavení").font(.title.bold())
            Card {
                VStack(alignment: .leading) {
                    Text("Pozadí").font(.headline)
                    Picker("Pozadí", selection: $model.background) {
                        Text("Světlé").tag("light"); Text("Tmavé").tag("dark"); Text("Led").tag("ice")
                    }.pickerStyle(.segmented)
                }
            }
            Card {
                VStack(alignment: .leading) {
                    Text("Šachovnice").font(.headline)
                    Picker("Šachovnice", selection: $model.boardTheme) {
                        Text("Klasická").tag("classic"); Text("Ledová").tag("ice"); Text("Zelená").tag("green")
                    }.pickerStyle(.segmented)
                }
            }
            Spacer()
        }.padding(16)
    }
}
