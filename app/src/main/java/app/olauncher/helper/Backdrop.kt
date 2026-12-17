package app.olauncher.helper

import app.olauncher.data.SecretSchedule
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Fills the parts of the screen a fitted picture leaves empty. Each empty spot continues the colour
 * of the picture's nearest edge and fades into a blurred, enlarged copy of the whole picture, so the
 * picture seems to run on softly. Works on small ARGB pixel arrays; plain Kotlin so it can be tested.
 */
object Backdrop {

    // ow x oh pixels for the whole screen (at a small size) around the pw x ph picture placed by fit
    fun compose(photo: IntArray, pw: Int, ph: Int, ow: Int, oh: Int, fit: Int): IntArray {
        val place = SecretSchedule.fitRect(pw, ph, ow.toFloat(), oh.toFloat(), fit)
        val soft = photo.copyOf()
        boxBlur(soft, pw, ph, max(1, max(pw, ph) / 12), 2)

        // The whole picture enlarged to cover the screen, very blurred
        val coverPlace = SecretSchedule.fitRect(pw, ph, ow.toFloat(), oh.toFloat(), SecretSchedule.FIT_FILL)
        val cover = IntArray(ow * oh) { i ->
            sample(soft, pw, ph, toPicture(i % ow, coverPlace[0], coverPlace[2], pw), toPicture(i / ow, coverPlace[1], coverPlace[3], ph))
        }
        boxBlur(cover, ow, oh, max(2, ow / 12), 3)

        val gapLeft = max(place[0], 1f)
        val gapTop = max(place[1], 1f)
        val gapRight = max(ow - place[2], 1f)
        val gapBottom = max(oh - place[3], 1f)
        val out = IntArray(ow * oh)
        for (y in 0 until oh) for (x in 0 until ow) {
            val cx = x + 0.5f
            val cy = y + 0.5f
            val u = toPicture(x, place[0], place[2], pw)
            val v = toPicture(y, place[1], place[3], ph)
            val i = y * ow + x
            val outX = when {
                cx < place[0] -> (place[0] - cx) / gapLeft
                cx > place[2] -> (cx - place[2]) / gapRight
                else -> 0f
            }
            val outY = when {
                cy < place[1] -> (place[1] - cy) / gapTop
                cy > place[3] -> (cy - place[3]) / gapBottom
                else -> 0f
            }
            if (outX == 0f && outY == 0f) {
                out[i] = sample(photo, pw, ph, u, v)
                continue
            }
            val edge = sample(soft, pw, ph, u.coerceIn(0f, pw - 0.001f), v.coerceIn(0f, ph - 0.001f))
            val t = min(1f, max(outX, outY))
            out[i] = mix(edge, cover[i], t * t * (3 - 2 * t))
        }
        boxBlur(out, ow, oh, max(1, ow / 48), 2)
        return out
    }

    // Screen pixel x (in a picture placed from start to end) to the picture's own coordinate
    private fun toPicture(x: Int, start: Float, end: Float, size: Int) = (x + 0.5f - start) / (end - start) * size

    // Bilinear sample at (u, v) in picture coordinates, clamped to the picture
    private fun sample(px: IntArray, w: Int, h: Int, u: Float, v: Float): Int {
        val fx = (u - 0.5f).coerceIn(0f, (w - 1).toFloat())
        val fy = (v - 0.5f).coerceIn(0f, (h - 1).toFloat())
        val x0 = floor(fx).toInt()
        val y0 = floor(fy).toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = fx - x0
        val ty = fy - y0
        val top = mix(px[y0 * w + x0], px[y0 * w + x1], tx)
        val bottom = mix(px[y1 * w + x0], px[y1 * w + x1], tx)
        return mix(top, bottom, ty)
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun channel(shift: Int): Int {
            val ca = (a shr shift) and 255
            val cb = (b shr shift) and 255
            return (ca + (cb - ca) * t + 0.5f).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    // Box blur in place, each pass horizontal then vertical
    fun boxBlur(px: IntArray, w: Int, h: Int, radius: Int, passes: Int) {
        val tmp = IntArray(px.size)
        repeat(passes) {
            blurPass(px, tmp, w, h, radius, horizontal = true)
            blurPass(tmp, px, w, h, radius, horizontal = false)
        }
    }

    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val length = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * radius + 1
        for (line in 0 until lines) {
            val base = if (horizontal) line * w else line
            val step = if (horizontal) 1 else w
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            for (i in -radius..radius) {
                val c = src[base + i.coerceIn(0, length - 1) * step]
                a += c ushr 24; r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255
            }
            for (i in 0 until length) {
                dst[base + i * step] = ((a / div) shl 24) or ((r / div) shl 16) or ((g / div) shl 8) or (b / div)
                val add = src[base + (i + radius + 1).coerceAtMost(length - 1) * step]
                val remove = src[base + (i - radius).coerceAtLeast(0) * step]
                a += (add ushr 24) - (remove ushr 24)
                r += ((add shr 16) and 255) - ((remove shr 16) and 255)
                g += ((add shr 8) and 255) - ((remove shr 8) and 255)
                b += (add and 255) - (remove and 255)
            }
        }
    }
}
