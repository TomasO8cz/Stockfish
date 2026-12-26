package cz.tvrdysachy.app

import android.content.Context
import cz.tvrdysachy.core.*
import java.io.File

/** File-based storage in the app's private directory: games (JSON), experience book, player rating. */
class Repository(context: Context) {
    private val dir = context.filesDir
    private val gamesDir = File(dir, "games").apply { mkdirs() }
    private val bookFile = File(dir, "book.txt")
    private val ratingFile = File(dir, "rating.txt")

    fun saveGame(g: SavedGame) = File(gamesDir, "${g.id}.json").writeText(GameStore.encode(g))

    fun games(): List<SavedGame> = gamesDir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { runCatching { GameStore.decode(it.readText()) }.getOrNull() }
        .sortedByDescending { it.startedAt }

    fun loadBook(): ExperienceBook = if (bookFile.exists()) ExperienceBook.deserialize(bookFile.readText()) else ExperienceBook()
    fun saveBook(b: ExperienceBook) = bookFile.writeText(b.serialize())

    fun loadRating(): PlayerRating {
        val p = ratingFile.takeIf { it.exists() }?.readText()?.split(",") ?: return PlayerRating()
        return PlayerRating(p[0].toDouble(), p[1].toInt())
    }
    fun saveRating(r: PlayerRating) = ratingFile.writeText("${r.rating},${r.games}")
}
