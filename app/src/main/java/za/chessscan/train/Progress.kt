package za.chessscan.train

/** Spaced-repetition state of one opening line (one side): [box] 0..5 and when it is due again. */
data class OpeningCard(val box: Int, val dueMs: Long)

data class TrainProgress(
    val puzzles: Set<String> = emptySet(),
    val drills: Set<String> = emptySet(),
    /** Key is "<opening name>|W" or "|B" for the side being learned. */
    val cards: Map<String, OpeningCard> = emptyMap(),
    val lessons: Set<String> = emptySet(),
) {
    fun encode(): String = buildString {
        for (id in puzzles.sorted()) append("p\t").append(id).append('\n')
        for (id in drills.sorted()) append("d\t").append(id).append('\n')
        for (id in lessons.sorted()) append("l\t").append(id).append('\n')
        for ((k, c) in cards.toSortedMap()) append("o\t").append(k).append('\t').append(c.box).append('\t').append(c.dueMs).append('\n')
    }

    companion object {
        fun decode(text: String?): TrainProgress {
            var p = TrainProgress()
            for (line in text.orEmpty().lineSequence()) {
                val f = line.split('\t')
                when {
                    f.size >= 2 && f[0] == "p" -> p = p.copy(puzzles = p.puzzles + f[1])
                    f.size >= 2 && f[0] == "d" -> p = p.copy(drills = p.drills + f[1])
                    f.size >= 2 && f[0] == "l" -> p = p.copy(lessons = p.lessons + f[1])
                    f.size >= 4 && f[0] == "o" -> {
                        val box = f[2].toIntOrNull(); val due = f[3].toLongOrNull()
                        if (box != null && due != null) p = p.copy(cards = p.cards + (f[1] to OpeningCard(box.coerceIn(0, Spaced.MAX_BOX), due)))
                    }
                }
            }
            return p
        }

        fun cardKey(openingName: String, userWhite: Boolean) = "$openingName|${if (userWhite) "W" else "B"}"
    }
}

interface ProgressStore {
    fun load(): TrainProgress
    fun save(p: TrainProgress)
}

class MemoryProgress(private var p: TrainProgress = TrainProgress()) : ProgressStore {
    override fun load() = p
    override fun save(p: TrainProgress) { this.p = p }
}

/** Leitner-style schedule: a perfect run moves the line up a box (longer wait), a shaky one drops it back. */
object Spaced {
    const val MAX_BOX = 5
    private val DAYS = longArrayOf(1, 3, 7, 14, 30, 60)
    const val DAY_MS = 24 * 3600_000L

    /** [old] is null for a line that was never practised. */
    fun after(old: OpeningCard?, mistakes: Int, hints: Int, now: Long): OpeningCard {
        val box = old?.box ?: 0
        val next = when {
            mistakes == 0 && hints == 0 -> (box + 1).coerceAtMost(MAX_BOX)
            mistakes >= 4 -> 0
            else -> (box - 1).coerceAtLeast(0)
        }
        return OpeningCard(next, now + DAYS[next] * DAY_MS)
    }

    /** A line that was only studied (no recall yet) is due immediately for a first practice. */
    fun studied(old: OpeningCard?, now: Long): OpeningCard = old ?: OpeningCard(0, now)
}
