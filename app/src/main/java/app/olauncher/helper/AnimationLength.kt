package app.olauncher.helper

import java.io.InputStream

/**
 * Frame count and total length of a GIF or animated WebP, read from the frame delays without decoding
 * any pixels. Plain Kotlin so it can be unit tested.
 */
object AnimationLength {

    class Result(val frames: Int, val lengthMs: Long) {
        val animated get() = frames > 1
    }

    // Null when the data is neither GIF nor WebP. Delays of 10 ms or less play as 100 ms, as decoders do
    fun read(input: InputStream): Result? {
        val head = ByteArray(12)
        if (!input.readFully(head, 6)) return null
        val tag = String(head, 0, 6, Charsets.ISO_8859_1)
        if (tag == "GIF87a" || tag == "GIF89a") return gif(input)
        if (tag.startsWith("RIFF") && input.readFully(head, 6, 6) &&
            String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP"
        ) return webp(input)
        return null
    }

    private fun gif(input: InputStream): Result? {
        val screen = ByteArray(7)
        if (!input.readFully(screen, 0, 7)) return null
        if (screen[4].toInt() and 0x80 != 0) input.skipFully(colourTable(screen[4]))
        var frames = 0
        var length = 0L
        var delay = 0
        while (true) {
            when (input.read()) {
                0x21 -> { // extension
                    val label = input.read()
                    if (label < 0) break
                    if (label == 0xF9) { // graphic control: flags, delay in 1/100 s (2), transparent index
                        val size = input.read()
                        if (size < 0) break
                        val block = ByteArray(size)
                        if (!input.readFully(block, 0, size)) break
                        if (size >= 3) delay = (block[1].toInt() and 0xFF) or ((block[2].toInt() and 0xFF) shl 8)
                    }
                    if (!skipBlocks(input)) break
                }

                0x2C -> { // image
                    val image = ByteArray(9)
                    if (!input.readFully(image, 0, 9)) break
                    if (image[8].toInt() and 0x80 != 0) input.skipFully(colourTable(image[8]))
                    if (input.read() < 0 || !skipBlocks(input)) break
                    frames++
                    length += frameMs(delay * 10)
                    delay = 0
                }

                else -> break // 0x3B trailer, end of data or something broken
            }
        }
        return Result(frames, length)
    }

    private fun webp(input: InputStream): Result {
        var frames = 0
        var length = 0L
        val header = ByteArray(8)
        while (input.readFully(header, 0, 8)) {
            val type = String(header, 0, 4, Charsets.ISO_8859_1)
            val size = littleEndian(header, 4, 4)
            var rest = size + (size and 1) // chunks are padded to an even size
            if (type == "ANMF") {
                val frame = ByteArray(16)
                if (!input.readFully(frame, 0, 16)) break
                frames++
                length += frameMs(littleEndian(frame, 12, 3).toInt())
                rest -= 16
            }
            if (rest > 0 && !input.skipFully(rest)) break
        }
        return Result(if (frames == 0) 1 else frames, length)
    }

    private fun frameMs(ms: Int): Long = if (ms <= 10) 100L else ms.toLong()

    private fun colourTable(flags: Byte) = 3L shl ((flags.toInt() and 7) + 1)

    // Data sub-blocks up to the empty one
    private fun skipBlocks(input: InputStream): Boolean {
        while (true) {
            val size = input.read()
            if (size < 0) return false
            if (size == 0) return true
            if (!input.skipFully(size.toLong())) return false
        }
    }

    private fun littleEndian(bytes: ByteArray, at: Int, count: Int): Long {
        var value = 0L
        for (i in count - 1 downTo 0) value = (value shl 8) or (bytes[at + i].toLong() and 0xFF)
        return value
    }

    private fun InputStream.readFully(into: ByteArray, count: Int) = readFully(into, 0, count)

    private fun InputStream.readFully(into: ByteArray, at: Int, count: Int): Boolean {
        var done = 0
        while (done < count) {
            val n = read(into, at + done, count - done)
            if (n < 0) return false
            done += n
        }
        return true
    }

    private fun InputStream.skipFully(count: Long): Boolean {
        var left = count
        while (left > 0) {
            val n = skip(left)
            if (n > 0) {
                left -= n
                continue
            }
            if (read() < 0) return false
            left--
        }
        return true
    }
}
