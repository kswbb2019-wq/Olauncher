package app.olauncher.data

import app.olauncher.data.SecretSchedule.BY_TIME
import app.olauncher.data.SecretSchedule.FIT_FILL
import app.olauncher.data.SecretSchedule.FIT_HEIGHT
import app.olauncher.data.SecretSchedule.FIT_WIDTH
import app.olauncher.data.SecretSchedule.HOLD_CHANGE
import app.olauncher.data.SecretSchedule.HOLD_LENGTH
import app.olauncher.data.SecretSchedule.KIND_ANIMATED
import app.olauncher.data.SecretSchedule.KIND_VIDEO
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SecretScheduleTest {

    private fun pictures(n: Int, starts: List<Int?> = List(n) { null }) =
        List(n) { SecretPicture("p$it", startMinute = starts[it]) }

    @Test
    fun `fit height puts top and bottom on the screen edges`() {
        val r = SecretSchedule.fitRect(300, 400, 160f, 100f, FIT_HEIGHT)
        assertArrayEquals(floatArrayOf(42.5f, 0f, 117.5f, 100f), r, 0.001f)
    }

    @Test
    fun `fit width puts left and right on the screen edges`() {
        val r = SecretSchedule.fitRect(400, 200, 160f, 100f, FIT_WIDTH)
        assertArrayEquals(floatArrayOf(0f, 10f, 160f, 90f), r, 0.001f)
    }

    @Test
    fun `fill covers the screen`() {
        val r = SecretSchedule.fitRect(400, 200, 160f, 100f, FIT_FILL)
        assertArrayEquals(floatArrayOf(-20f, 0f, 180f, 100f), r, 0.001f)
    }

    @Test
    fun `interval goes through the pictures in order`() {
        val p = pictures(3)
        val change = 2 // every minute
        assertEquals(0, SecretSchedule.indexAt(p, change, 0, 0))
        assertEquals(0, SecretSchedule.indexAt(p, change, 59_999, 0))
        assertEquals(1, SecretSchedule.indexAt(p, change, 60_000, 0))
        assertEquals(2, SecretSchedule.indexAt(p, change, 150_000, 0))
        assertEquals(0, SecretSchedule.indexAt(p, change, 180_000, 0))
        assertEquals(59_000, SecretSchedule.slotAt(p, change, 61_000, 0)!!.remainingMs)
        assertEquals(-1, SecretSchedule.indexAt(emptyList(), change, 0, 0))
    }

    @Test
    fun `by time shares the day out when no times are set`() {
        assertArrayEquals(intArrayOf(0, 360, 720, 1080), SecretSchedule.startMinutes(pictures(4)))
        assertEquals(1, SecretSchedule.indexAt(pictures(4), BY_TIME, 0, 7 * 60))
        assertEquals(3, SecretSchedule.indexAt(pictures(4), BY_TIME, 0, 23 * 60 + 59))
    }

    @Test
    fun `by time follows set times and wraps past midnight`() {
        val p = pictures(3, listOf(6 * 60, 12 * 60, 18 * 60))
        assertEquals(0, SecretSchedule.indexAt(p, BY_TIME, 0, 6 * 60 + 40))
        assertEquals(1, SecretSchedule.indexAt(p, BY_TIME, 0, 12 * 60))
        assertEquals(2, SecretSchedule.indexAt(p, BY_TIME, 0, 23 * 60))
        assertEquals(2, SecretSchedule.indexAt(p, BY_TIME, 0, 2 * 60)) // still yesterday evening's
        assertEquals(60_000L - 5_000, SecretSchedule.slotAt(p, BY_TIME, 125_000, 0)!!.remainingMs)
    }

    @Test
    fun `encode and decode keep order, fit and times`() {
        val p = listOf(SecretPicture("a", FIT_HEIGHT, 360), SecretPicture("b"), SecretPicture("c", FIT_WIDTH, null))
        assertEquals(p, SecretSchedule.decode(SecretSchedule.encode(p)))
        assertEquals(emptyList<SecretPicture>(), SecretSchedule.decode(""))
        assertEquals(emptyList<SecretPicture>(), SecretSchedule.decode(null))
        // Out of range values are clamped, broken lines skipped
        assertEquals(listOf(SecretPicture("x", FIT_WIDTH, 24 * 60 - 1)), SecretSchedule.decode("x|9|9999\nbroken"))
    }

    @Test
    fun `place without own zoom or shift is the fit`() {
        val fit = SecretSchedule.fitRect(300, 400, 160f, 100f, FIT_HEIGHT)
        assertArrayEquals(fit, SecretSchedule.place(300, 400, 160f, 100f, FIT_HEIGHT, 1f, 0f, 0f), 0.001f)
    }

    @Test
    fun `place zooms about the centre and shifts by screen sizes`() {
        // 75 x 100 by height, zoomed twice: 150 x 200 around the centre, then a quarter screen right
        val r = SecretSchedule.place(300, 400, 160f, 100f, FIT_HEIGHT, 2f, 0.25f, 0f)
        assertArrayEquals(floatArrayOf(45f, -50f, 195f, 150f), r, 0.001f)
    }

    @Test
    fun `place keeps the screen centre covered`() {
        // 75 wide: the middle may move at most 37.5 from the screen's middle
        val r = SecretSchedule.place(300, 400, 160f, 100f, FIT_HEIGHT, 1f, 5f, -5f)
        assertArrayEquals(floatArrayOf(80f, -50f, 155f, 50f), r, 0.001f)
        // Zoom is held within its range
        val small = SecretSchedule.place(300, 400, 160f, 100f, FIT_HEIGHT, 0.01f, 0f, 0f)
        assertEquals(100f * SecretSchedule.ZOOM_MIN, small[3] - small[1], 0.001f)
    }

    @Test
    fun `zoom and shift are kept, and older lines still read`() {
        val p = listOf(SecretPicture("a", FIT_FILL, null, 1.75f, -0.125f, 0.3f), SecretPicture("b", FIT_WIDTH, 60))
        assertEquals(p, SecretSchedule.decode(SecretSchedule.encode(p)))
        assertEquals(listOf(SecretPicture("old", FIT_HEIGHT, 30)), SecretSchedule.decode("old|1|30"))
        assertEquals(
            listOf(SecretPicture("x", FIT_FILL, null, SecretSchedule.ZOOM_MAX, 0f, 0f)),
            SecretSchedule.decode("x|0||99|NaN|abc"),
        )
    }

    @Test
    fun `a GIF or video stays for its length, or its own time`() {
        val p = listOf(
            SecretPicture("still"),
            SecretPicture("video", kind = KIND_VIDEO, hold = HOLD_LENGTH, lengthMs = 12_500),
            SecretPicture("gif", kind = KIND_ANIMATED, hold = 0, lengthMs = 2_000), // 10 seconds
        )
        val change = 2 // every minute: turns of 60 s, 12.5 s and 10 s, 82.5 s in all
        assertEquals(0, SecretSchedule.indexAt(p, change, 59_999, 0))
        val video = SecretSchedule.slotAt(p, change, 65_000, 0)!!
        assertEquals(1, video.index)
        assertEquals(5_000, video.offsetMs)
        assertEquals(7_500, video.remainingMs)
        assertEquals(2, SecretSchedule.indexAt(p, change, 72_500, 0))
        assertEquals(0, SecretSchedule.indexAt(p, change, 82_500, 0))
        // Very short ones stay at least a second; unknown length follows the change setting
        assertEquals(1_000, SecretSchedule.holdMillis(SecretPicture("x", hold = HOLD_LENGTH, lengthMs = 80), change))
        assertEquals(60_000, SecretSchedule.holdMillis(SecretPicture("x", hold = HOLD_LENGTH), change))
    }

    @Test
    fun `kind, hold and length are kept`() {
        val p = listOf(
            SecretPicture("v", FIT_FILL, null, 1.2f, 0f, 0f, KIND_VIDEO, HOLD_LENGTH, 61_234),
            SecretPicture("g", FIT_HEIGHT, 90, 1f, 0f, 0f, KIND_ANIMATED, 3, 1_500),
            SecretPicture("s", kind = SecretSchedule.KIND_STILL, hold = HOLD_CHANGE),
        )
        assertEquals(p, SecretSchedule.decode(SecretSchedule.encode(p)))
        assertEquals(listOf(SecretPicture("x", FIT_FILL, null, 1f, 0f, 0f)), SecretSchedule.decode("x|0||1.0|0.0|0.0"))
        assertEquals(listOf(SecretPicture("x")), SecretSchedule.decode("x|0||1|0|0|7|99|-5"))
    }
}
