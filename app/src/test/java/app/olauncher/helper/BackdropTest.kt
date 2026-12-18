package app.olauncher.helper

import app.olauncher.data.SecretSchedule
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropTest {

    private fun red(c: Int) = (c shr 16) and 255
    private fun green(c: Int) = (c shr 8) and 255
    private fun blue(c: Int) = c and 255

    @Test
    fun `one colour picture fills the gaps with that colour`() {
        val photo = IntArray(30 * 40) { 0xFFCC3322.toInt() }
        val out = Backdrop.compose(photo, 30, 40, 128, 80, SecretSchedule.fitRect(30, 40, 128f, 80f, SecretSchedule.FIT_HEIGHT))
        for (c in out) {
            assertTrue(c ushr 24 == 255)
            assertTrue(kotlin.math.abs(red(c) - 0xCC) <= 2 && kotlin.math.abs(green(c) - 0x33) <= 2 && kotlin.math.abs(blue(c) - 0x22) <= 2)
        }
    }

    @Test
    fun `gaps continue the nearest edge`() {
        // Tall picture, blue left half and yellow right half, fitted by height on a wide screen
        val w = 30
        val h = 40
        val photo = IntArray(w * h) { if (it % w < w / 2) 0xFF1030E0.toInt() else 0xFFF0D020.toInt() }
        val place = SecretSchedule.fitRect(w, h, 128f, 80f, SecretSchedule.FIT_HEIGHT)
        val out = Backdrop.compose(photo, w, h, 128, 80, place)
        val y = 40
        val leftSeam = out[y * 128 + place[0].toInt() - 3]
        val rightSeam = out[y * 128 + place[2].toInt() + 3]
        assertTrue("left gap is blue", blue(leftSeam) > red(leftSeam) + 60)
        assertTrue("right gap is yellow", red(rightSeam) > blue(rightSeam) + 60 && green(rightSeam) > blue(rightSeam) + 60)
    }

    @Test
    fun `shifted picture fills the side it leaves`() {
        // Wide picture filling the screen, red left half and green right half, zoomed out and pushed right
        val w = 40
        val h = 20
        val photo = IntArray(w * h) { if (it % w < w / 2) 0xFFE02010.toInt() else 0xFF10C030.toInt() }
        val place = SecretSchedule.place(w, h, 128f, 64f, SecretSchedule.FIT_FILL, 0.5f, 0.2f, 0f)
        val out = Backdrop.compose(photo, w, h, 128, 64, place)
        val left = out[32 * 128 + place[0].toInt() - 3]
        assertTrue("gap on the left continues the red edge", red(left) > green(left) + 60)
    }

    @Test
    fun `fill leaves no gap to make`() {
        val photo = IntArray(20 * 10) { if (it % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val out = Backdrop.compose(photo, 20, 10, 64, 40, SecretSchedule.fitRect(20, 10, 64f, 40f, SecretSchedule.FIT_FILL))
        assertTrue(out.size == 64 * 40)
    }
}
