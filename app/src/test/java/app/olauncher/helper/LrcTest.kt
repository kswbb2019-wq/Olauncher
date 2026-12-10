package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcTest {

    @Test
    fun `reads minutes seconds and hundredths`() {
        val lines = Lrc.parse("[00:12.34] Hello\n[01:02.5]World\n[02:03]Again\n[00:01.007]Early")
        assertEquals(
            listOf(
                Lrc.Line(1_007, "Early"),
                Lrc.Line(12_340, "Hello"),
                Lrc.Line(62_500, "World"),
                Lrc.Line(123_000, "Again"),
            ),
            lines,
        )
    }

    @Test
    fun `skips metadata and untimed lines, keeps empty timed lines`() {
        val lines = Lrc.parse("[ar:Someone]\n[ti:Song]\nno time here\n[00:05.00]\n[00:06.00]Sung")
        assertEquals(listOf(Lrc.Line(5_000, ""), Lrc.Line(6_000, "Sung")), lines)
    }

    @Test
    fun `line with several times appears at each`() {
        val lines = Lrc.parse("[00:10.00][00:40.00]Chorus\n[00:20.00]Verse")
        assertEquals(listOf("Chorus", "Verse", "Chorus"), lines.map { it.text })
        assertEquals(listOf(10_000L, 20_000L, 40_000L), lines.map { it.timeMs })
    }

    @Test
    fun `drops word timings`() {
        assertEquals("Hello world", Lrc.parse("[00:01.00]<00:01.00>Hello <00:01.50>world")[0].text)
    }

    @Test
    fun `index follows position`() {
        val lines = Lrc.parse("[00:10.00]a\n[00:20.00]b\n[00:30.00]c")
        assertEquals(-1, Lrc.indexAt(lines, 9_999))
        assertEquals(0, Lrc.indexAt(lines, 10_000))
        assertEquals(1, Lrc.indexAt(lines, 29_999))
        assertEquals(2, Lrc.indexAt(lines, 99_000))
        assertEquals(-1, Lrc.indexAt(emptyList(), 5_000))
    }

    @Test
    fun `empty text gives no lines`() {
        assertEquals(emptyList<Lrc.Line>(), Lrc.parse(""))
    }
}
