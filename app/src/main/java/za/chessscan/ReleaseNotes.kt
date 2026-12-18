package za.chessscan

data class ReleaseNote(val version: Int, val title: String, val items: List<String>)

/** Newest first. Add an entry here for every release that users should hear about; the version is the Android versionCode. */
object ReleaseNotes {
    val all: List<ReleaseNote> = listOf(
        ReleaseNote(2, "Version 2", listOf(
            "Learn an opening: study a line move by move, practise it from memory with hints, or test yourself with none.",
            "Colour themes: choose light, dark or follow the phone, and a board palette (green, blue, wood, purple, grey) in Settings.",
            "This What's new page appears the first time you open an updated version. Settings has a button to see it again.",
        )),
        ReleaseNote(1, "Version 1", listOf(
            "Photograph a chess board and let the app read the position.",
            "Stockfish suggests the best five moves with an overall score.",
            "Change whose move it is, start a new game, pick a side and an opening, or play against Stockfish.",
        )),
    )

    /** Notes for versions after [seen] up to [current]; a first install ([seen] == 0) only gets the latest. */
    fun since(seen: Int, current: Int): List<ReleaseNote> {
        val upTo = all.filter { it.version <= current }
        return if (seen <= 0) upTo.take(1) else upTo.filter { it.version > seen }
    }
}
