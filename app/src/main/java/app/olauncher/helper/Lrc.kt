package app.olauncher.helper

/** Time-synced lyrics in LRC form: "[mm:ss.xx] line". Plain Kotlin so it can be unit tested. */
object Lrc {

    data class Line(val timeMs: Long, val text: String)

    private val TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val WORD_TIME = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    // Lines in time order. Metadata tags ([ar:...]) and lines without a time are left out;
    // a line with several times appears once for each
    fun parse(text: String): List<Line> {
        val lines = mutableListOf<Line>()
        for (raw in text.lineSequence()) {
            var rest = raw.trim()
            val times = mutableListOf<Long>()
            while (true) {
                val match = TIME.find(rest)?.takeIf { it.range.first == 0 } ?: break
                val (min, sec, frac) = match.destructured
                times += min.toLong() * 60_000 + sec.toLong() * 1000 +
                    (if (frac.isEmpty()) 0 else frac.padEnd(3, '0').toLong())
                rest = rest.substring(match.range.last + 1).trimStart()
            }
            val words = rest.replace(WORD_TIME, "").trim()
            times.forEach { lines += Line(it, words) }
        }
        return lines.sortedBy { it.timeMs }
    }

    // Index of the line sung at positionMs, or -1 before the first line
    fun indexAt(lines: List<Line>, positionMs: Long): Int {
        var low = 0
        var high = lines.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                found = mid
                low = mid + 1
            } else high = mid - 1
        }
        return found
    }
}
