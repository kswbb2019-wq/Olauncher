package app.olauncher.data

import kotlin.math.max

/** One picture of the secret page: its file id, how it fits the screen and, optionally, from when it shows. */
data class SecretPicture(val id: String, val fit: Int = SecretSchedule.FIT_FILL, val startMinute: Int? = null)

/**
 * Order, fit and timing of the secret page's pictures. Plain Kotlin so it can be unit tested.
 * The change setting is an index: 0-6 pick an interval from INTERVALS_SEC, BY_TIME follows the clock.
 */
object SecretSchedule {

    const val FIT_FILL = 0 // fill the screen, cutting what sticks out
    const val FIT_HEIGHT = 1 // top and bottom edge of the picture on the screen's
    const val FIT_WIDTH = 2 // left and right edge of the picture on the screen's

    const val TRANSITION_NONE = 0
    const val TRANSITION_FADE = 1
    const val TRANSITION_SLIDE = 2
    const val TRANSITION_ZOOM = 3

    val INTERVALS_SEC = longArrayOf(10, 30, 60, 5 * 60, 15 * 60, 30 * 60, 60 * 60)
    val BY_TIME = INTERVALS_SEC.size
    const val DEFAULT_CHANGE = 2 // every minute

    private const val DAY_MINUTES = 24 * 60

    // Where a pw x ph picture lands on a vw x vh screen: left, top, right, bottom, centred
    fun fitRect(pw: Int, ph: Int, vw: Float, vh: Float, fit: Int): FloatArray {
        val scale = when (fit) {
            FIT_HEIGHT -> vh / ph
            FIT_WIDTH -> vw / pw
            else -> max(vw / pw, vh / ph)
        }
        val w = pw * scale
        val h = ph * scale
        return floatArrayOf((vw - w) / 2, (vh - h) / 2, (vw + w) / 2, (vh + h) / 2)
    }

    // Start of each picture in minutes after midnight: its own, or the day shared out in order
    fun startMinutes(pictures: List<SecretPicture>): IntArray =
        IntArray(pictures.size) { i -> pictures[i].startMinute ?: (i * DAY_MINUTES / pictures.size) }

    // The picture to show now, or -1 when there is none
    fun indexAt(pictures: List<SecretPicture>, change: Int, nowMillis: Long, minuteOfDay: Int): Int {
        if (pictures.isEmpty()) return -1
        if (change == BY_TIME) {
            val starts = startMinutes(pictures)
            var best = -1
            for (i in starts.indices) if (starts[i] <= minuteOfDay && (best < 0 || starts[i] > starts[best])) best = i
            if (best >= 0) return best
            // Before every start: the latest one, still running from yesterday
            for (i in starts.indices) if (best < 0 || starts[i] > starts[best]) best = i
            return best
        }
        val interval = intervalMillis(change)
        return ((nowMillis / interval) % pictures.size).toInt()
    }

    // How long until the picture may change next
    fun delayToNext(change: Int, nowMillis: Long): Long {
        val step = if (change == BY_TIME) 60_000L else intervalMillis(change)
        return step - nowMillis % step
    }

    private fun intervalMillis(change: Int) = INTERVALS_SEC[change.coerceIn(0, INTERVALS_SEC.size - 1)] * 1000

    // Stored as one line per picture: id|fit|start (start empty when automatic)
    fun encode(pictures: List<SecretPicture>): String =
        pictures.joinToString("\n") { "${it.id}|${it.fit}|${it.startMinute ?: ""}" }

    fun decode(text: String?): List<SecretPicture> =
        text.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 3 || parts[0].isBlank()) return@mapNotNull null
            SecretPicture(
                id = parts[0],
                fit = parts[1].toIntOrNull()?.coerceIn(FIT_FILL, FIT_WIDTH) ?: FIT_FILL,
                startMinute = parts[2].toIntOrNull()?.coerceIn(0, DAY_MINUTES - 1),
            )
        }.toList()
}
