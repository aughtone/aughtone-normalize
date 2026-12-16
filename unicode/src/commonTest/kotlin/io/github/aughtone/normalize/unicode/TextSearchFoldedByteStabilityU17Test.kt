package io.github.aughtone.normalize.unicode

import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * ## If a test here fails, the canonical form changed. That is the bug.
 *
 * `TextPolicy.SearchFoldedU17` and the search rules it combines, frozen against Unicode 17. A caller
 * indexes the key and discards the input, so a byte that moves makes every key already derived from it
 * unmatchable. `SearchFoldingConformanceTest` checks the data behind the rules against the pinned files
 * on the JVM; this pins whole strings on every target.
 *
 * ## Changes that ARE allowed
 *
 * Adding cases. Deleting or editing an existing expectation is not.
 */
class TextSearchFoldedByteStabilityU17Test {

    private fun canonical(value: String, policy: TextPolicy = TextPolicy.SearchFoldedU17): String =
        when (val outcome = normalizeText(value, policy)) {
            is Outcome.Success -> outcome.data.canonical
            is Outcome.Failure -> throw AssertionError(
                "FROZEN CORPUS BROKEN: an input that must normalize now fails with " +
                    "${outcome.exception::class.simpleName}. Do not change the expectation.",
            )
        }

    @Test
    fun theSearchKeyIsFrozen() {
        val corpus = listOf(
            "R\u00C9SUM\u00C9" to "resume", // capitals and accents
            "r\u00E9sum\u00E9" to "resume", // the example everyone reaches for
            "\uFF52\uFF45\uFF53\uFF55\uFF4D\uFF45" to "resume", // fullwidth
            "J\u00F8rn" to "jorn", // o with stroke: a letter with no decomposition, folded by collation
            "\u0141\u00F3d\u017A" to "lodz", // l with stroke, and the accents
            "Stra\u00DFe" to "strasse", // sharp s
            "\u00C6sir" to "aesir", // ae ligature
            "\u0110or\u0111e" to "dorde", // d with stroke
            "Ti\u1EBFng Vi\u1EC7t" to "tieng viet", // stacked Vietnamese diacritics
            "\u1F08\u03B8\u1FC6\u03BD\u03B1\u03B9" to "\u03B1\u03B8\u03B7\u03BD\u03B1\u03B9", // Greek breathing and accents
            "a\u2014b\u2212c\u301Cd" to "a-b-c-d", // em dash, minus sign, wave dash
            "\u0663\u0664 \u0661\u0662" to "34 12", // Arabic-Indic digits
            "\u0939\u093F\u0928\u094D\u0926\u0940" to "\u0939\u093F\u0928\u0926\u0940", // the virama is a diacritic and goes; the vowel signs stay
            "\u304C\u30AC\u3071" to "\u304C\u30AC\u3071", // kana voicing is kept
            "\u00FEorn" to "\u00FEorn", // thorn is a letter in its own right
            "\u05DD" to "\u05DE", // Hebrew final mem folds to mem
            "\u01FF" to "o", // o with stroke and acute: the acute goes, the o with stroke folds
            "co\u00ADop" to "coop", // soft hyphen
            "\u3392" to "mhz", // square MHz
            "" to "", //  
        )
        for ((input, expected) in corpus) {
            assertEquals(expected, canonical(input), "FROZEN: search key of <$input>")
        }
    }

    @Test
    fun kanaVoicingIsRemovedOnlyWhenAsked() {
        val policy = TextPolicy(UnicodeRelease.U17) { unicode { nfkcCasefold(); removeDiacritics(); removeKanaVoicing() } }
        assertEquals("text.u17:nfkc.casefold:diacritic.removed:kana.unvoiced", policy.id)
        assertEquals("\u304B\u30AB\u306F", canonical("\u304C\u30AC\u3071", policy))
    }

    @Test
    fun eachRuleCanBeLeftOut() {
        val noDigits = TextPolicy(UnicodeRelease.U17) { unicode { nfkcCasefold(); removeDiacritics(); foldDashes(); foldLetters() } }
        assertEquals("\u0663\u0664-1", canonical("\u0663\u0664\u20141", noDigits))
        val noLetters = TextPolicy(UnicodeRelease.U17) { unicode { nfkcCasefold(); removeDiacritics(); foldDashes(); foldDigits() } }
        assertEquals("j\u00F8rn", canonical("J\u00F8rn", noLetters))
    }

    @Test
    fun policyIdentitiesAreFrozen() {
        // Stored beside every derived key. Renaming one orphans the data it identifies.
        assertEquals("text.u17:nfkc.casefold:letter.folded:diacritic.removed:dash.folded:digit.folded", TextPolicy.SearchFoldedU17.id)
        assertEquals(1, TextPolicy.SearchFoldedU17.version)
        assertEquals("17.0.0", SearchData.VERSION)
    }
}
