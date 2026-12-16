package io.github.aughtone.normalize.unicode

import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * ## If a test here fails, the canonical form changed. That is the bug.
 *
 * `NfkcCasefoldConformanceTest` proves `nfkc.casefold` agrees with the NFKC_CF property for every code
 * point, on the JVM. This file proves the rule keeps producing the same bytes on every target, for whole
 * strings, where characters interact: a removed default-ignorable can let the characters either side of
 * it compose, and two marks can arrive out of canonical order. A caller hashes the output and discards
 * the input, so a byte that moves makes every token already derived from it unmatchable.
 *
 * Every expectation here was checked against ICU4J 78.3, which implements Unicode 17.0.0, through its
 * `nfkc_cf` normalizer, when the rule was added.
 *
 * ## What to do instead, when the mapping genuinely needs to change
 *
 * A new Unicode release mints a NEW policy - `text.u18:nfkc.casefold` - with its own corpus beside this
 * one. NFKC_CF is not covered by the Unicode stability policy and does change between releases, which is
 * exactly why the release is part of the id.
 *
 * ## Changes that ARE allowed
 *
 * Adding cases. Deleting or editing an existing expectation is not.
 */
class TextNfkcCasefoldByteStabilityU17Test {

    private fun canonical(value: String): String =
        when (val outcome = normalizeText(value, TextPolicy.NfkcCasefoldU17)) {
            is Outcome.Success -> outcome.data.canonical
            is Outcome.Failure -> throw AssertionError(
                "FROZEN CORPUS BROKEN: an input that must normalize now fails with " +
                    "${outcome.exception::class.simpleName}. Do not change the expectation.",
            )
        }

    @Test
    fun caseAndCompatibilityAreFolded() {
        val corpus = listOf(
            "\u00C5STR\u00D6M" to "\u00E5str\u00F6m",   // composed capitals fold and stay composed
            "Hello World" to "hello world",
            "\uFB01" to "fi",                           // LATIN SMALL LIGATURE FI
            "\u00DF" to "ss",                           // SHARP S folds to two letters
            "\u1E9E" to "ss",                           // CAPITAL SHARP S
            "\u212A" to "k",                            // KELVIN SIGN
            "\u2126" to "\u03C9",                       // OHM SIGN to small omega
            "\u212B" to "\u00E5",                       // ANGSTROM SIGN to small a with ring
            "\u216B" to "xii",                          // ROMAN NUMERAL TWELVE
            "\uFF21\uFF22\uFF23" to "abc",              // fullwidth capitals
            "\u0130" to "i\u0307",                      // CAPITAL I WITH DOT ABOVE keeps its dot as a mark
            "\u03C2" to "\u03C3",                       // final sigma folds to sigma
            "\u01C5" to "d\u017E",                      // titlecase DZ WITH CARON
            "\u338F" to "kg",                           // SQUARE KG
            "\u1E9B\u0323" to "\u1E69",                 // long s with dot above, then dot below
            "\uD801\uDC00" to "\uD801\uDC28",           // U+10400 DESERET CAPITAL LONG I, supplementary
            "" to "",
        )
        for ((input, expected) in corpus) {
            assertEquals(expected, canonical(input), "FROZEN: nfkc.casefold of <$input>")
        }
    }

    @Test
    fun defaultIgnorablesAreRemoved() {
        val corpus = listOf(
            "co\u00ADop" to "coop",                     // SOFT HYPHEN
            "a\u200Db" to "ab",                         // ZERO WIDTH JOINER
            "\u2764\uFE0F" to "\u2764",                 // emoji presentation selector
        )
        for ((input, expected) in corpus) {
            assertEquals(expected, canonical(input), "FROZEN: nfkc.casefold of <$input>")
        }
    }

    @Test
    fun theResultIsComposedAcrossCharacters() {
        val corpus = listOf(
            "e\u0301" to "\u00E9",                      // a base letter and its mark compose
            "e\u00AD\u0301" to "\u00E9",                // and still compose once the soft hyphen between them is gone
            "\u1100\u1161" to "\uAC00",                 // jamo compose
            "q\u0307\u0323" to "q\u0323\u0307",         // marks are put in canonical order
        )
        for ((input, expected) in corpus) {
            assertEquals(expected, canonical(input), "FROZEN: nfkc.casefold of <$input>")
        }
    }

    @Test
    fun policyIdentityIsFrozen() {
        // Stored beside every derived value. Renaming it orphans the data it identifies.
        assertEquals("text.u17:nfkc.casefold", TextPolicy.NfkcCasefoldU17.id)
        assertEquals(1, TextPolicy.NfkcCasefoldU17.version)
        assertEquals("17.0.0", TextData.VERSION)
    }
}
