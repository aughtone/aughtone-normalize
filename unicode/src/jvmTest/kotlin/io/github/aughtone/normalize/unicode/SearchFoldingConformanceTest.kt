package io.github.aughtone.normalize.unicode

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The data behind the search rules against the pinned Unicode files, for every code point: `Diacritic`
 * from `PropList.txt`, the dashes from `PropList.txt` and `UnicodeData.txt`, the decimal digits from
 * `UnicodeData.txt`, and the letter folds re-derived here from `allkeys.txt` and `Scripts.txt`.
 *
 * Read from the files rather than from the generated tables, so a mistake in the generator cannot agree
 * with itself. JVM only, because only the JVM test can read the pinned files.
 */
class SearchFoldingConformanceTest {

    private val ucd = File("../ucd/17.0.0")

    private fun range(field: String): IntRange {
        val parts = field.trim().split("..")
        return parts[0].toInt(16)..parts.last().toInt(16)
    }

    private fun listed(name: String): Set<Int> = File(ucd, "PropList.txt").readLines().flatMap { raw ->
        val fields = raw.substringBefore('#').split(';').map { it.trim() }
        if (fields.size == 2 && fields[1] == name) range(fields[0]).toList() else emptyList()
    }.toSet()

    private val unicodeData: Map<Int, List<String>> by lazy {
        File(ucd, "UnicodeData.txt").readLines().associate { line -> line.split(';').let { it[0].toInt(16) to it } }
    }

    private fun everyCodePoint(): Sequence<Int> = (0..0x10FFFF).asSequence()

    @Test
    fun diacriticsDashesAndDigitsAreThePublishedProperties() {
        val diacritics = listed("Diacritic")
        val dashes = (listed("Dash") + unicodeData.filterValues { it[2] == "Pd" }.keys) - 0x2053
        val digits = unicodeData.filterValues { it[6].isNotEmpty() }.mapValues { it.value[6].toInt() }
        assertTrue(diacritics.size > 1_000 && dashes.size > 25 && digits.size > 700, "the property files were not read")
        val failures = everyCodePoint().mapNotNull { codePoint ->
            when {
                SearchData.isDiacritic(codePoint) != (codePoint in diacritics) -> "U+%04X Diacritic".format(codePoint)
                SearchData.isDash(codePoint) != (codePoint in dashes) -> "U+%04X dash".format(codePoint)
                SearchData.decimalDigit(codePoint) != digits[codePoint] -> "U+%04X digit".format(codePoint)
                else -> null
            }
        }.toList()
        assertTrue(failures.isEmpty(), "${failures.size} code points differ: ${failures.take(30)}")
    }

    @Test
    fun letterFoldsAreWhatTheCollationTableImplies() {
        val element = Regex("""\[([.*])([0-9A-F]+)\.([0-9A-F]+)\.([0-9A-F]+)]""")
        class Weight(val variable: Boolean, val primary: Int, val secondary: Int, val tertiary: Int)
        val table = HashMap<Int, List<Weight>>()
        File(ucd, "allkeys.txt").forEachLine { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("@")) return@forEachLine
            val key = line.substringBefore(';').trim().split(' ')
            if (key.size != 1) return@forEachLine
            table[key[0].toInt(16)] = element.findAll(line).map {
                Weight(it.groupValues[1] == "*", it.groupValues[2].toInt(16), it.groupValues[3].toInt(16), it.groupValues[4].toInt(16))
            }.toList()
        }
        val script = HashMap<Int, String>()
        File(ucd, "Scripts.txt").forEachLine { raw ->
            val fields = raw.substringBefore('#').split(';').map { it.trim() }
            if (fields.size == 2) for (codePoint in range(fields[0])) script[codePoint] = fields[1]
        }
        // The letter a primary weight stands for: the lowest code point whose only element is that weight.
        val letterFor = HashMap<Pair<Int, Int>, Int>()
        for (codePoint in table.keys.sorted()) {
            val only = table.getValue(codePoint).singleOrNull() ?: continue
            if (!only.variable && only.primary != 0 && only.secondary == 0x20) letterFor.putIfAbsent(only.primary to only.tertiary, codePoint)
        }
        val expected = HashMap<Int, List<Int>>()
        for ((codePoint, weights) in table) {
            val fields = unicodeData[codePoint] ?: continue
            if (!fields[2].startsWith("L") || fields[5].isNotEmpty()) continue
            val weighted = weights.filter { it.primary != 0 }
            if (weighted.isEmpty() || weighted.any { it.variable }) continue
            val case = if (fields[2] == "Lu") 0x08 else 0x02
            val letters = weighted.mapNotNull { letterFor[it.primary to case] ?: letterFor[it.primary to it.tertiary] }
            if (letters.size != weighted.size || letters == listOf(codePoint)) continue
            if (letters.any { script[it] != script[codePoint] }) continue
            expected[codePoint] = letters
        }
        assertTrue(expected.size > 300, "only ${expected.size} letter folds derived: the collation table was not read")
        val failures = everyCodePoint().mapNotNull { codePoint ->
            val got = SearchData.letterFold(codePoint)?.toList()
            if (got == expected[codePoint]) null else "U+%04X: expected %s, got %s".format(codePoint, expected[codePoint], got)
        }.toList()
        assertTrue(failures.isEmpty(), "${failures.size} letter folds differ: ${failures.take(30)}")
        // The ones the rule exists for, by name.
        assertEquals(listOf('o'.code), expected[0xF8])
        assertEquals(listOf('a'.code, 'e'.code), expected[0xE6])
        assertEquals(null, expected[0xFE])
        assertEquals(null, expected[0x30AB])
    }
}
