package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AnimationLengthTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun gif(delays: List<Int>): ByteArray = ByteArrayOutputStream().apply {
        write("GIF89a".toByteArray())
        write(bytes(2, 0, 2, 0, 0x80, 0, 0)) // 2 x 2, global table of 2 colours
        write(bytes(0, 0, 0, 255, 255, 255))
        // Loop extension, skipped as any other
        write(bytes(0x21, 0xFF, 11)); write("NETSCAPE2.0".toByteArray()); write(bytes(3, 1, 0, 0, 0))
        for (delay in delays) {
            write(bytes(0x21, 0xF9, 4, 0, delay and 0xFF, delay shr 8, 0, 0))
            write(bytes(0x2C, 0, 0, 0, 0, 2, 0, 2, 0, 0x80)) // with a local table
            write(bytes(0, 0, 0, 9, 9, 9))
            write(bytes(2, 3, 0x44, 0x01, 0x05, 0)) // LZW code size, one block, end
        }
        write(0x3B)
    }.toByteArray()

    private fun chunk(type: String, payload: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(type.toByteArray())
        val n = payload.size
        write(bytes(n and 0xFF, (n shr 8) and 0xFF, (n shr 16) and 0xFF, n shr 24))
        write(payload)
        if (n % 2 == 1) write(0)
    }.toByteArray()

    private fun webp(durations: List<Int>): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write("WEBP".toByteArray())
            write(chunk("VP8X", ByteArray(10)))
            write(chunk("ANIM", ByteArray(6)))
            for (d in durations) {
                val frame = ByteArray(17) // 16 header bytes and an odd byte of data, so it gets padded
                frame[12] = (d and 0xFF).toByte(); frame[13] = ((d shr 8) and 0xFF).toByte(); frame[14] = (d shr 16).toByte()
                write(chunk("ANMF", frame))
            }
        }.toByteArray()
        val n = body.size
        return "RIFF".toByteArray() + bytes(n and 0xFF, (n shr 8) and 0xFF, (n shr 16) and 0xFF, n shr 24) + body
    }

    @Test
    fun `gif adds up its frame delays`() {
        val r = AnimationLength.read(gif(listOf(5, 0, 120)).inputStream())!!
        assertEquals(3, r.frames)
        assertEquals(50L + 100 + 1200, r.lengthMs) // no delay plays as 100 ms
        assertTrue(r.animated)
    }

    @Test
    fun `single frame gif is not animated`() {
        val r = AnimationLength.read(gif(listOf(0)).inputStream())!!
        assertEquals(1, r.frames)
        assertFalse(r.animated)
    }

    @Test
    fun `webp adds up its frames`() {
        val r = AnimationLength.read(webp(listOf(40, 8, 70_000)).inputStream())!!
        assertEquals(3, r.frames)
        assertEquals(40L + 100 + 70_000, r.lengthMs)
    }

    @Test
    fun `cut off or other data does not break`() {
        val cut = gif(listOf(10, 10))
        val r = AnimationLength.read(cut.copyOf(cut.size - 12).inputStream())!!
        assertEquals(1, r.frames)
        assertNull(AnimationLength.read("\u0000\u0000\u0000\u0018ftypmp42".toByteArray().inputStream()))
        assertNull(AnimationLength.read(ByteArray(3).inputStream()))
        assertFalse(AnimationLength.read(webp(emptyList()).inputStream())!!.animated)
    }
}
