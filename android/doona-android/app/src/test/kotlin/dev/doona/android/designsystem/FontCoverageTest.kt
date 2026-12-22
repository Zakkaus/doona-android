package dev.doona.android.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/**
 * The bundled Chinese subsets hold every Chinese character of their language's strings: one they lack draws in a
 * fallback face, thinner and lower inside the same word. `tools/fonts.py` rebuilds them.
 */
class FontCoverageTest {
    @Test
    fun `each Chinese subset holds the characters of its strings`() {
        val fonts = File("src/main/res/font")
        for ((family, values) in listOf("tc" to "values-zh-rTW", "sc" to "values-zh-rCN")) {
            val pattern = Regex("noto_sans_${family}_w\\d+\\.ttf")
            val weights = fonts.listFiles { file -> pattern.matches(file.name) }.orEmpty()
            assertTrue("no noto_sans_$family weight file in ${fonts.path}", weights.isNotEmpty())
            val strings = checkNotNull(File("src/main/res/$values").listFiles { file -> file.name.startsWith("strings") })
            val used = strings.flatMap { COMMENT.replace(it.readText(), "").filter { char -> char >= FIRST_CHINESE }.toList() }.toSet()
            for (weight in weights) {
                assertEquals("${weight.name} lacks", "", (used - characters(weight)).sorted().joinToString(""))
            }
        }
    }

    /** The characters of a TrueType file whose `cmap` has one table, of format 4 (OpenType spec). */
    private fun characters(file: File): Set<Char> {
        val bytes = ByteBuffer.wrap(file.readBytes())
        fun ushort(at: Int) = bytes.getShort(at).toInt() and 0xFFFF
        val record = (0 until ushort(4)).map { 12 + 16 * it }.first { bytes.getInt(it) == CMAP }
        val cmap = bytes.getInt(record + 8)
        val table = cmap + bytes.getInt(cmap + 8)
        assertEquals(1, ushort(cmap + 2))
        assertEquals(4, ushort(table))
        val size = ushort(table + 6)
        return (0 until size step 2).flatMap { at ->
            val start = ushort(table + 16 + size + at)
            val delta = ushort(table + 16 + size * 2 + at)
            val rangeAt = table + 16 + size * 3 + at
            val range = ushort(rangeAt)
            (start..ushort(table + 14 + at)).filter { code ->
                if (range == 0) (code + delta) and 0xFFFF != 0 else ushort(rangeAt + range + 2 * (code - start)) != 0
            }.filter { it != 0xFFFF }.map(Int::toChar)
        }.toSet()
    }

    private companion object {
        const val CMAP = 0x636D6170
        const val FIRST_CHINESE = '⺀'
        val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    }
}
