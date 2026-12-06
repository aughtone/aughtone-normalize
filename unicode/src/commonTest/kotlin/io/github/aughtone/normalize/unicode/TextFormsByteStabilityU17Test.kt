package io.github.aughtone.normalize.unicode

import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * ## If a test here fails, the canonical form changed. That is the bug.
 *
 * The conformance suite proves this module agrees with the Unicode standard. This file proves it keeps
 * producing the same bytes as the day it shipped, which is a different promise: a caller hashes the
 * output and discards the input, so a byte that moves makes every token already derived from it
 * unmatchable - silently, with no way to find the affected records afterwards.
 *
 * ## What to do instead, when a form genuinely needs to change
 *
 * Nothing here changes for a new Unicode release. A release mints a NEW policy - `NfcU18` - with its
 * own id and its own corpus alongside this one. `NfcU17` keeps producing exactly what it produces
 * below, for as long as anyone holds a value derived under it.
 *
 * ## Changes that ARE allowed
 *
 * Adding cases. Deleting or editing an existing expectation is not.
 */
class TextFormsByteStabilityU17Test {

    /** The four normalization forms, each frozen against Unicode 17. */
    private val forms = listOf(TextPolicy.NfcU17, TextPolicy.NfdU17, TextPolicy.NfkcU17, TextPolicy.NfkdU17)

    private fun canonical(value: String, policy: TextPolicy): String =
        when (val outcome = normalizeText(value, policy)) {
            is Outcome.Success -> outcome.data.canonical
            is Outcome.Failure -> throw AssertionError(
                "FROZEN CORPUS BROKEN: an input that must normalize now fails with " +
                    "${outcome.exception::class.simpleName}. Do not change the expectation.",
            )
        }

    // Written as escapes rather than literal characters so the expectations survive any editor,
    // and so a reviewer can see exactly which code points are being pinned.
    private val aWithRing = "\u00C5"            // LATIN CAPITAL LETTER A WITH RING ABOVE
    private val aThenRing = "A\u030A"           // A + COMBINING RING ABOVE
    private val angstrom = "\u212B"             // ANGSTROM SIGN, a singleton decomposition
    private val ohmSign = "\u2126"              // OHM SIGN, also a singleton
    private val hangulGa = "\uAC00"             // HANGUL SYLLABLE GA
    private val hangulJamo = "\u1100\u1161"     // its jamo spelling
    private val ligatureFi = "\uFB01"           // LATIN SMALL LIGATURE FI, compatibility only
    private val superscriptTwo = "\u00B2"       // SUPERSCRIPT TWO, compatibility only
    private val fullWidthA = "\uFF21"           // FULLWIDTH LATIN CAPITAL LETTER A
    private val qWithTwoMarks = "q\u0307\u0323" // q + DOT ABOVE (230) + DOT BELOW (220), out of order
    private val qReordered = "q\u0323\u0307"    // the canonical ordering of the same marks
    private val oldItalicA = "\uD800\uDF00"     // U+10300 OLD ITALIC LETTER A, supplementary, unaffected by normalization

    @Test
    fun nfcIsFrozen() {
        val corpus = listOf(
            aThenRing to aWithRing,
            aWithRing to aWithRing,
            angstrom to aWithRing,            // a singleton decomposes and recomposes to the letter
            ohmSign to "\u03A9",              // OHM SIGN becomes GREEK CAPITAL LETTER OMEGA
            hangulJamo to hangulGa,           // jamo compose arithmetically
            hangulGa to hangulGa,
            qWithTwoMarks to qReordered,      // marks are reordered, not recomposed
            ligatureFi to ligatureFi,         // canonical forms never touch a compatibility mapping
            superscriptTwo to superscriptTwo,
            fullWidthA to fullWidthA,
            oldItalicA to oldItalicA,
            "" to "",
            "plain ascii" to "plain ascii",
        )
        for ((input, expected) in corpus) {
            assertEquals(expected, canonical(input, TextPolicy.NfcU17), "FROZEN: NFC of <$input>")
        }
    }

    @Test
    fun nfdIsFrozen() {
        val corpus = listOf(
            aWithRing to aThenRing,
            aThenRing to aThenRing,
            angstrom to aThenRing,
            hangulGa to hangulJamo,
            qWithTwoMarks to qReordered,
            ligatureFi to ligatureFi,
            oldItalicA to oldItalicA,
        )
        for ((input, expected) in corpus) {
            assertEquals(expected, canonical(input, TextPolicy.NfdU17), "FROZEN: NFD of <$input>")
        }
    }

    @Test
    fun compatibilityFormsAreFrozenAndLossy() {
        // The lossiness is the point of these two, and it is why they are not the default: `fi` cannot
        // be turned back into the ligature, and the superscript is gone for good.
        assertEquals("fi", canonical(ligatureFi, TextPolicy.NfkcU17))
        assertEquals("fi", canonical(ligatureFi, TextPolicy.NfkdU17))
        assertEquals("2", canonical(superscriptTwo, TextPolicy.NfkcU17))
        assertEquals("A", canonical(fullWidthA, TextPolicy.NfkcU17))
        assertEquals(aWithRing, canonical(angstrom, TextPolicy.NfkcU17))
        assertEquals(aThenRing, canonical(angstrom, TextPolicy.NfkdU17))
    }

    @Test
    fun everyFormIsIdempotent() {
        val inputs = listOf(aThenRing, angstrom, hangulJamo, qWithTwoMarks, ligatureFi, fullWidthA, oldItalicA)
        for (policy in forms) {
            for (input in inputs) {
                val once = canonical(input, policy)
                assertEquals(once, canonical(once, policy), "FROZEN: ${policy.id} is not idempotent for <$input>")
            }
        }
    }

    @Test
    fun policyIdentitiesAreFrozen() {
        // Renamed in 0.0.4 with the suite-wide id sweep (#29): the identity changed, the bytes did not.
        // Stored beside every derived value. Renaming one orphans the data it identifies.
        //
        // These ids changed once, deliberately, in 0.0.3 while the suite was alpha: 0.0.2 published the
        // four forms as `nfc.u17` and so on, before text policies became configurable. The bytes above did
        // not change. The break is recorded in CHANGELOG.md; nothing else may change these.
        assertEquals("text.u17:nfc", TextPolicy.NfcU17.id)
        assertEquals("text.u17:nfd", TextPolicy.NfdU17.id)
        assertEquals("text.u17:nfkc", TextPolicy.NfkcU17.id)
        assertEquals("text.u17:nfkd", TextPolicy.NfkdU17.id)
        // The convenience presets are pinned beside their own corpora: TextAsciiRulesByteStabilityTest and
        // TextRulesByteStabilityU17Test.
        for (policy in forms) {
            assertEquals(1, policy.version, "FROZEN: ${policy.id} version")
        }
        assertEquals("17.0.0", UnicodeTables.VERSION)
    }

    @Test
    fun unpairedSurrogatesAreRefused() {
        // Built from code units rather than written as literals: a lone surrogate in source does not
        // survive the JS bundler's UTF-8 round trip, so a literal would quietly become U+FFFD and this
        // test would pass by testing nothing.
        val highOnly = Char(0xD800)
        val lowOnly = Char(0xDC00)
        for (policy in forms) {
            for (broken in listOf("a" + highOnly + "b", "a" + lowOnly + "b", highOnly.toString())) {
                val outcome = normalizeText(broken, policy)
                assertTrue(
                    outcome is Outcome.Failure && outcome.exception is TextNormalizationError.UnpairedSurrogate,
                    "FROZEN: a lone surrogate must be refused under ${policy.id}",
                )
            }
        }
    }
}
