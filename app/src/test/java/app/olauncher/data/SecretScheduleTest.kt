package app.olauncher.data

import app.olauncher.data.SecretSchedule.BY_TIME
import app.olauncher.data.SecretSchedule.FIT_FILL
import app.olauncher.data.SecretSchedule.FIT_HEIGHT
import app.olauncher.data.SecretSchedule.FIT_WIDTH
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
        assertEquals(59_000, SecretSchedule.delayToNext(change, 61_000))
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
        assertEquals(60_000 - 5_000, SecretSchedule.delayToNext(BY_TIME, 125_000))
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
}
