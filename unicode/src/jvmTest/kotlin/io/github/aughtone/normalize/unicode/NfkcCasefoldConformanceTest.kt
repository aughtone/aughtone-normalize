package io.github.aughtone.normalize.unicode

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `nfkc.casefold` against the NFKC_CF property in the pinned `DerivedNormalizationProps.txt`, for every
 * code point.
 *
 * Read from the file rather than from the generated table, so a mistake in the generator's reading or
 * encoding cannot agree with itself: the rule runs over the shipped table, and this compares it with
 * what the UCD publishes. JVM only, because only the JVM test can read the pinned file; the frozen
 * corpus in `TextNfkcCasefoldByteStabilityU17Test` is what runs on every target.
 */
class NfkcCasefoldConformanceTest {

    private val properties = File("../ucd/17.0.0/DerivedNormalizationProps.txt")

    private val policy = TextPolicy.NfkcCasefoldU17

    /** The NFKC_CF mapping of every code point the file lists, as a string. Unlisted ones map to themselves. */
    private val published: Map<Int, String> by lazy {
        assertTrue(properties.isFile, "missing ${properties.path}: the pinned data must be checked in")
        val result = HashMap<Int, String>()
        properties.forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("@")) return@forEachLine
            val fields = line.split(';').map { it.trim() }
            if (fields.size < 2 || fields[1] != "NFKC_CF") return@forEachLine
            val mapping = buildString {
                for (part in fields.getOrElse(2) { "" }.split(' ')) if (part.isNotEmpty()) appendCodePoint(part.toInt(16))
            }
            val range = fields[0].split("..")
            for (codePoint in range[0].toInt(16)..range.last().toInt(16)) result[codePoint] = mapping
        }
        result
    }

    private fun everyScalarValue(): Sequence<Int> =
        (0..0x10FFFF).asSequence().filter { it !in 0xD800..0xDFFF }

    private fun text(codePoint: Int): String = StringBuilder().appendCodePoint(codePoint).toString()

    private fun hex(value: String): String = value.codePoints().toArray().joinToString(" ") { "%04X".format(it) }

    @Test
    fun everyCodePointMapsAsTheUcdPublishes() {
        assertTrue(published.size > 5_000, "found only ${published.size} NFKC_CF entries: wrong file?")
        val failures = mutableListOf<String>()
        var checked = 0
        for (codePoint in everyScalarValue()) {
            val input = text(codePoint)
            val expected = published[codePoint] ?: input
            val actual = policy.apply(input)
            if (actual != expected) failures += "U+%04X: expected <%s>, got <%s>".format(codePoint, hex(expected), hex(actual))
            checked++
        }
        assertEquals(0x110000 - 0x800, checked)
        assertTrue(failures.isEmpty(), "${failures.size} code points differ from NFKC_CF:\n" + failures.take(40).joinToString("\n"))
    }

    @Test
    fun theRuleIsIdempotentOnEveryCodePoint() {
        val failures = everyScalarValue().mapNotNull { codePoint ->
            val once = policy.apply(text(codePoint))
            if (policy.apply(once) == once) null else "U+%04X".format(codePoint)
        }.toList()
        assertTrue(failures.isEmpty(), "not idempotent for ${failures.take(40)}")
    }

    /** The builder's documentation says `casefold()` beside `nfkcCasefold()` changes nothing. This is that claim. */
    @Test
    fun casefoldingFirstChangesNothing() {
        val withCasefold = TextPolicy(UnicodeRelease.U17) { unicode { casefold(); nfkcCasefold() } }
        val failures = everyScalarValue().mapNotNull { codePoint ->
            val input = text(codePoint)
            if (withCasefold.apply(input) == policy.apply(input)) null else "U+%04X".format(codePoint)
        }.toList()
        assertTrue(failures.isEmpty(), "casefold() first changes the result for ${failures.take(40)}")
    }
}
