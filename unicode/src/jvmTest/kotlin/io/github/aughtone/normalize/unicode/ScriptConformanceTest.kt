package io.github.aughtone.normalize.unicode

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [UnicodeScript] against the pinned `Scripts.txt`, `ScriptExtensions.txt` and `PropertyValueAliases.txt`,
 * for every code point.
 *
 * Read from the files rather than from the generated tables, so a mistake in the generator's reading,
 * alias conversion or encoding cannot agree with itself. JVM only, because only the JVM test can read the
 * pinned files; `UnicodeScriptTest` pins a handful of answers on every target.
 */
class ScriptConformanceTest {

    private val ucd = File("../ucd/17.0.0")

    private fun ranges(fileName: String): List<Pair<IntRange, String>> {
        val file = File(ucd, fileName)
        assertTrue(file.isFile, "missing ${file.path}: the pinned data must be checked in")
        return file.readLines().mapNotNull { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@mapNotNull null
            val fields = line.split(';').map { it.trim() }
            val bounds = fields[0].split("..")
            bounds[0].toInt(16)..bounds.last().toInt(16) to fields[1]
        }
    }

    private val aliases: Map<String, String> by lazy {
        File(ucd, "PropertyValueAliases.txt").readLines().mapNotNull { raw ->
            val fields = raw.substringBefore('#').split(';').map { it.trim() }
            if (fields.size >= 3 && fields[0] == "sc") fields[1] to fields[2] else null
        }.toMap()
    }

    private fun everyCodePoint(): IntRange = 0..0x10FFFF

    @Test
    fun everyCodePointHasTheScriptTheUcdGivesIt() {
        val expected = HashMap<Int, String>()
        for ((range, script) in ranges("Scripts.txt")) for (codePoint in range) expected[codePoint] = script
        assertTrue(expected.size > 150_000, "found only ${expected.size} code points in Scripts.txt: wrong file?")
        val failures = everyCodePoint().mapNotNull { codePoint ->
            val want = expected[codePoint] ?: "Unknown"
            val got = UnicodeScript.of(codePoint)
            if (got == want) null else "U+%04X: expected %s, got %s".format(codePoint, want, got)
        }
        assertTrue(failures.isEmpty(), "${failures.size} code points differ:\n" + failures.take(40).joinToString("\n"))
    }

    @Test
    fun everyCodePointHasTheExtensionsTheUcdGivesIt() {
        val expected = HashMap<Int, Set<String>>()
        for ((range, shortNames) in ranges("ScriptExtensions.txt")) {
            val names = shortNames.split(' ').filter { it.isNotEmpty() }.map { aliases.getValue(it) }.toSet()
            for (codePoint in range) expected[codePoint] = names
        }
        assertTrue(expected.size > 500, "found only ${expected.size} code points in ScriptExtensions.txt: wrong file?")
        val failures = everyCodePoint().mapNotNull { codePoint ->
            // ScriptExtensions.txt: `@missing: 0000..10FFFF; <script>` - an unlisted code point extends to its own Script.
            val want = expected[codePoint] ?: setOf(UnicodeScript.of(codePoint))
            val got = UnicodeScript.extensionsOf(codePoint)
            if (got == want) null else "U+%04X: expected %s, got %s".format(codePoint, want, got)
        }
        assertTrue(failures.isEmpty(), "${failures.size} code points differ:\n" + failures.take(40).joinToString("\n"))
    }

    @Test
    fun everyScriptHasItsShortName() {
        assertTrue(aliases.size > 150, "found only ${aliases.size} Script aliases: wrong file?")
        for ((short, long) in aliases) assertEquals(short, UnicodeScript.shortNameOf(long), "short name of $long")
    }
}
