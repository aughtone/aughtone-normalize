package io.github.aughtone.normalize.unicode

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every text policy that combines a space rule with a rule that moves whitespace is idempotent, for every
 * code point: normalizing a normalized value returns it unchanged, which is what `normalizeText` promises.
 *
 * A policy with more than one rule also applies them again until the text stops changing, which settles
 * the cycles no order can: full case folding putting back a mark a removal rule took away, and removing a
 * mark exposing a letter the case rule would have changed.
 *
 * Up to `0.0.7` it was not. The space rules ran first, so `space.trimmed:space.collapsed:nfkc` turned
 * `\u00A8b` into a value with a leading space and `nfd:mark.removed` left two spaces where a mark had
 * stood, and running either again changed the bytes - 50 and 2,543 code points respectively. The space
 * rules now run after those rules; this is the check that they do enough.
 *
 * Each code point is tried alone, between letters, and between spaces, which is where a removed or
 * created character can leave whitespace that a space rule has to deal with. A case rule with a
 * compatibility form is checked the same way, and every buildable combination of the Unicode rules is
 * then tried on random strings drawn from the characters that interact: spaces, spacing accents,
 * combining marks, jamo, ignorables. JVM only, for the time it takes; the frozen corpus pins examples on
 * every target.
 */
class TextIdempotenceTest {

    private val u17 = UnicodeRelease.U17

    private val spaceRules: List<Pair<String, UnicodeRules.() -> Unit>> = listOf(
        "trim" to { trim() },
        "collapse" to { collapseSpace() },
        "remove" to { removeSpace() },
        "trim+collapse" to { trim(); collapseSpace() },
        "trim+remove" to { trim(); removeSpace() },
    )

    private val movers: List<Pair<String, UnicodeRules.() -> Unit>> = listOf(
        "nfkc" to { nfkc() },
        "nfkd" to { nfkd() },
        "nfkcCasefold" to { nfkcCasefold() },
        "nfd+marks" to { nfd(); removeMarks() },
        "nfkd+marks" to { nfkd(); removeMarks() },
        "nfkcCasefold+marks" to { nfkcCasefold(); removeMarks() },
    )

    @Test
    fun everyPolicyThatMovesWhitespaceIsIdempotent() {
        val failures = mutableListOf<String>()
        for ((spaceName, spaces) in spaceRules) {
            for ((moverName, mover) in movers) {
                val policy = TextPolicy(u17) {
                    unicode {
                        mover()
                        spaces()
                    }
                }
                var broken = 0
                for (codePoint in 0..0x10FFFF) {
                    if (codePoint in 0xD800..0xDFFF) continue
                    val character = StringBuilder().appendCodePoint(codePoint).toString()
                    for (input in listOf(character, "a" + character + "b", "a " + character + " b", " " + character)) {
                        val once = policy.apply(input)
                        if (policy.apply(once) != once) {
                            if (broken++ < 3) failures += "${policy.id} ($spaceName, $moverName): U+%04X in <%s>".format(codePoint, input)
                            break
                        }
                    }
                }
                if (broken > 3) failures += "${policy.id}: ... ${broken - 3} more"
            }
        }
        assertTrue(failures.isEmpty(), "not idempotent:\n" + failures.joinToString("\n"))
    }

    @Test
    fun aCaseRuleWithACompatibilityFormIsIdempotent() {
        val failures = mutableListOf<String>()
        val cases: List<UnicodeRules.() -> Unit> = listOf({ lowercase() }, { uppercase() }, { casefold() })
        val forms: List<UnicodeRules.() -> Unit> = listOf({ nfkc() }, { nfkd() })
        for (case in cases) for (form in forms) {
            val policy = TextPolicy(u17) { unicode { form(); case() } }
            for (codePoint in 0..0x10FFFF) {
                if (codePoint in 0xD800..0xDFFF) continue
                val input = StringBuilder().appendCodePoint(codePoint).toString()
                val once = policy.apply(input)
                if (policy.apply(once) != once && failures.size < 20) failures += "${policy.id}: U+%04X".format(codePoint)
            }
        }
        assertTrue(failures.isEmpty(), "not idempotent:\n" + failures.joinToString("\n"))
    }

    @Test
    fun everyCombinationIsIdempotentOnTextThatInteracts() {
        val random = Random(60)
        val pool = listOf(0x20, 0x20, 0x20, 0xA0, 0x3000, 0x2003, 0xAD, 0x200D, 0xFE0F, 0xA8, 0xAF, 0xB4, 0x2DA, 0x384,
            0x1FBD, 0x1100, 0x1161, 0x11A8, 0xAC00, 0xFB01, 0x3392, 0x41, 0x61, 0x65, 0x69, 0x131, 0x130, 0x1D2C, 0x3D2,
            0xB47, 0xB3E, 0xDD9, 0xDCF, 0xF8, 0xD8, 0xE6, 0x142, 0x111, 0xDF, 0x1E9E, 0x2014, 0x2212, 0x301C, 0x663, 0x967,
            0x304C, 0x30D1, 0x3099, 0x309B, 0xFF9E, 0x5DA, 0x3C2, 0x1FF, 0x1E9B, 0x1F0, 0x390, 0x3B0, 0x1E96, 0x149) + (0x300..0x36F) + (0x591..0x5C7) + (0x900..0x97F) + (0x1DC0..0x1DFF) + (0x3099..0x309C)
        val forms: List<UnicodeRules.() -> Unit> = listOf({ nfc() }, { nfd() }, { nfkc() }, { nfkd() }, { nfkcCasefold() }, {})
        val spaces: List<UnicodeRules.() -> Unit> = listOf({ trim() }, { collapseSpace() }, { removeSpace() }, { trim(); collapseSpace() }, { trim(); removeSpace() }, {})
        val cases: List<UnicodeRules.() -> Unit> = listOf({}, { lowercase() }, { uppercase() }, { casefold() })
        val extras: List<UnicodeRules.() -> Unit> = listOf(
            {}, { removeMarks() }, { stripControl() }, { keepAlnumSpaced() }, { removeDiacritics() },
            { removeDiacritics(); removeKanaVoicing() }, { foldDashes(); foldDigits() }, { foldLetters() },
            { removeDiacritics(); foldDashes(); foldDigits(); foldLetters() }, { removeMarks(); foldLetters(); keepAlnum() },
        )
        val failures = mutableListOf<String>()
        var built = 0
        for (form in forms) for (space in spaces) for (case in cases) for (extra in extras) {
            val policy = try {
                TextPolicy(u17) { unicode { form(); case(); extra(); space() } }
            } catch (unusable: IllegalArgumentException) {
                continue
            }
            built++
            repeat(3_000) {
                val input = buildString { repeat(random.nextInt(1, 8)) { appendCodePoint(pool[random.nextInt(pool.size)]) } }
                val once = policy.apply(input)
                if (policy.apply(once) != once && failures.size < 20) {
                    failures += "${policy.id}: <" + input.codePoints().toArray().joinToString(" ") { "%04X".format(it) } + ">"
                }
            }
        }
        assertTrue(built > 1_000, "built only $built policies: the combinations were not enumerated")
        assertTrue(failures.isEmpty(), "not idempotent:\n" + failures.joinToString("\n"))
    }
}
