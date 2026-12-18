package app.olauncher.data

import kotlin.math.max

/**
 * One picture of the secret page: its file id, how it fits the screen, optionally from when it shows,
 * and your own zoom (times the fit) and shift (in screen widths and heights) on top of the fit.
 * GIFs and videos also keep their kind, their length and how long they stay (hold).
 */
data class SecretPicture(
    val id: String,
    val fit: Int = SecretSchedule.FIT_FILL,
    val startMinute: Int? = null,
    val zoom: Float = 1f,
    val x: Float = 0f,
    val y: Float = 0f,
    val kind: Int = SecretSchedule.KIND_STILL,
    val hold: Int = SecretSchedule.HOLD_CHANGE,
    val lengthMs: Long = 0,
)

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

    const val KIND_STILL = 0
    const val KIND_ANIMATED = 1 // GIF or animated WebP
    const val KIND_VIDEO = 2

    // How long a picture stays when the change setting is an interval: 0-6 its own interval
    // from INTERVALS_SEC, or one of these
    const val HOLD_CHANGE = -1 // as the change setting
    const val HOLD_LENGTH = -2 // its own length, for GIFs and videos

    const val ZOOM_MIN = 0.3f
    const val ZOOM_MAX = 5f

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

    // fitRect zoomed about the screen's centre and shifted by (x, y) screen sizes. The shift is
    // held so the picture always covers the screen's centre
    fun place(pw: Int, ph: Int, vw: Float, vh: Float, fit: Int, zoom: Float, x: Float, y: Float): FloatArray {
        val base = fitRect(pw, ph, vw, vh, fit)
        val z = zoom.coerceIn(ZOOM_MIN, ZOOM_MAX)
        val w = (base[2] - base[0]) * z
        val h = (base[3] - base[1]) * z
        val cx = vw / 2 + (x * vw).coerceIn(-w / 2, w / 2)
        val cy = vh / 2 + (y * vh).coerceIn(-h / 2, h / 2)
        return floatArrayOf(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
    }

    // Start of each picture in minutes after midnight: its own, or the day shared out in order
    fun startMinutes(pictures: List<SecretPicture>): IntArray =
        IntArray(pictures.size) { i -> pictures[i].startMinute ?: (i * DAY_MINUTES / pictures.size) }

    /** The picture due: [offsetMs] into its turn, [remainingMs] left of it. */
    class Slot(val index: Int, val offsetMs: Long, val remainingMs: Long)

    // How long a picture stays on an interval setting
    fun holdMillis(picture: SecretPicture, change: Int): Long = when {
        picture.hold == HOLD_LENGTH && picture.lengthMs > 0 -> max(picture.lengthMs, 1000L)
        picture.hold in INTERVALS_SEC.indices -> INTERVALS_SEC[picture.hold] * 1000
        else -> intervalMillis(change)
    }

    // The picture to show now, or null when there is none. Turns follow each other from 1970 on, so the
    // same moment always gives the same picture. By time, the next look is at the next minute
    fun slotAt(pictures: List<SecretPicture>, change: Int, nowMillis: Long, minuteOfDay: Int): Slot? {
        if (pictures.isEmpty()) return null
        if (change == BY_TIME) {
            val starts = startMinutes(pictures)
            var best = -1
            for (i in starts.indices) if (starts[i] <= minuteOfDay && (best < 0 || starts[i] > starts[best])) best = i
            // Before every start: the latest one, still running from yesterday
            if (best < 0) for (i in starts.indices) if (best < 0 || starts[i] > starts[best]) best = i
            return Slot(best, 0, 60_000L - nowMillis % 60_000L)
        }
        val holds = LongArray(pictures.size) { holdMillis(pictures[it], change) }
        var t = nowMillis.coerceAtLeast(0) % holds.sum()
        for (i in holds.indices) {
            if (t < holds[i]) return Slot(i, t, holds[i] - t)
            t -= holds[i]
        }
        return Slot(0, 0, holds[0])
    }

    fun indexAt(pictures: List<SecretPicture>, change: Int, nowMillis: Long, minuteOfDay: Int): Int =
        slotAt(pictures, change, nowMillis, minuteOfDay)?.index ?: -1

    private fun intervalMillis(change: Int) = INTERVALS_SEC[change.coerceIn(0, INTERVALS_SEC.size - 1)] * 1000

    // Stored as one line per picture: id|fit|start|zoom|x|y|kind|hold|length (start empty when
    // automatic; older lines end after start or y)
    fun encode(pictures: List<SecretPicture>): String = pictures.joinToString("\n") {
        "${it.id}|${it.fit}|${it.startMinute ?: ""}|${it.zoom}|${it.x}|${it.y}|${it.kind}|${it.hold}|${it.lengthMs}"
    }

    fun decode(text: String?): List<SecretPicture> =
        text.orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 3 || parts[0].isBlank()) return@mapNotNull null
            SecretPicture(
                id = parts[0],
                fit = parts[1].toIntOrNull()?.coerceIn(FIT_FILL, FIT_WIDTH) ?: FIT_FILL,
                startMinute = parts[2].toIntOrNull()?.coerceIn(0, DAY_MINUTES - 1),
                zoom = parts.number(3)?.coerceIn(ZOOM_MIN, ZOOM_MAX) ?: 1f,
                x = parts.number(4)?.coerceIn(-ZOOM_MAX, ZOOM_MAX) ?: 0f,
                y = parts.number(5)?.coerceIn(-ZOOM_MAX, ZOOM_MAX) ?: 0f,
                kind = parts.getOrNull(6)?.toIntOrNull()?.takeIf { it in KIND_STILL..KIND_VIDEO } ?: KIND_STILL,
                hold = parts.getOrNull(7)?.toIntOrNull()?.takeIf { it in HOLD_LENGTH until INTERVALS_SEC.size } ?: HOLD_CHANGE,
                lengthMs = parts.getOrNull(8)?.toLongOrNull()?.coerceAtLeast(0) ?: 0,
            )
        }.toList()

    private fun List<String>.number(i: Int) = getOrNull(i)?.toFloatOrNull()?.takeIf { it.isFinite() }
}
