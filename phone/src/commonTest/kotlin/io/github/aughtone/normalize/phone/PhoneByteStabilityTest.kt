package io.github.aughtone.normalize.phone

import io.github.aughtone.phonenumber.PhoneNumberUtil
import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * Every number here is from a documentation range reserved for examples - the `555-01xx` block in North
 America, and the ranges regulators set aside elsewhere - so nothing in this repository can ring a real
 * telephone.
 *
 * If an expectation changes, the canonical form changed, and every token already derived under that
 * policy is unmatchable. That includes changes caused by moving to a newer phonenumber release: the
 * corpus is what tells you a dependency bump was not invisible.
 *
 * Characters are written as escapes so a reviewer can see exactly which code points are pinned, and so
 * no editor or bundler can quietly substitute one. The substitutions that matter most are invisible:
 * a confusable glyph or a reordered combining mark leaves every assertion here passing while the case
 * it was written to cover is gone. `tools:suite-invariants` enforces this, so a literal non-ASCII
 * character in an expectation fails the build rather than waiting for a reviewer to notice it.
 */
class PhoneByteStabilityTest {

    private fun canonical(value: String, policy: PhonePolicy): String =
        when (val outcome = normalizePhone(value, policy)) {
            is Outcome.Success -> outcome.data.canonical
            is Outcome.Failure -> throw AssertionError(
                "FROZEN: <$value> must normalize, failed with ${outcome.exception::class.simpleName}",
            )
        }

    private inline fun <reified E : PhoneNormalizationError> assertRefused(value: String, policy: PhonePolicy) {
        when (val outcome = normalizePhone(value, policy)) {
            is Outcome.Success -> throw AssertionError("FROZEN: <$value> must be refused, produced <${outcome.data.canonical}>")
            is Outcome.Failure -> assertTrue(
                outcome.exception is E,
                "FROZEN: <$value> refused for the wrong reason (${outcome.exception::class.simpleName})",
            )
        }
    }

    @Test
    fun internationalInputIsFrozen() {
        val corpus = listOf(
            "+12125550123" to "+12125550123",
            "+1 212 555 0123" to "+12125550123",
            "+1 (212) 555-0123" to "+12125550123",
            "+1.212.555.0123" to "+12125550123",
            "+1-212-555-0123" to "+12125550123",
            "  +1 212 555 0123  " to "+12125550123",
            "+442071230000" to "+442071230000",
        )
        for ((input, expected) in corpus) {
            assertEquals(expected, canonical(input, PhonePolicy.E164), "FROZEN: <$input>")
        }
    }

    @Test
    fun digitsFromAnyScriptAreConverted() {
        // The library publishes a frozen digit table covering every Unicode decimal digit, so a number
        // typed on a Thai or Arabic keyboard normalizes to the same bytes as one typed on a Latin one.
        // This module ships no digit table of its own, which is why `:phone` needs that dependency.
        val arabicIndic = "+\u0661\u0662\u0661\u0662\u0665\u0665\u0665\u0660\u0661\u0662\u0663"
        val thai = "+\u0E51\u0E52\u0E51\u0E52\u0E55\u0E55\u0E55\u0E50\u0E51\u0E52\u0E53"
        val fullwidth = "\uFF0B\uFF11\uFF12\uFF11\uFF12\uFF15\uFF15\uFF15\uFF10\uFF11\uFF12\uFF13"
        for (input in listOf(arabicIndic, thai, fullwidth)) {
            assertEquals("+12125550123", canonical(input, PhonePolicy.E164), "FROZEN: <$input>")
        }
    }

    @Test
    fun nationalInputNeedsARegionAndIsFrozen() {
        val us = PhonePolicy.e164ForRegion("us")
        assertEquals("+12125550123", canonical("(212) 555-0123", us))
        assertEquals("+12125550123", canonical("212-555-0123", us))
        // An international number still normalizes the same way under a region policy.
        assertEquals("+442071230000", canonical("+44 20 7123 0000", us))

        val uk = PhonePolicy.e164ForRegion("gb")
        assertEquals("+442071230000", canonical("020 7123 0000", uk))
    }

    @Test
    fun refusalsAreFrozen() {
        // No country code and no region: the code would have to be guessed, and a guess produces a
        // valid-looking token for a different number.
        assertRefused<PhoneNormalizationError.MissingCountryCode>("212-555-0123", PhonePolicy.E164)
        // An international dialling prefix is a national way of writing "international".
        assertRefused<PhoneNormalizationError.MissingCountryCode>("011 44 20 7123 0000", PhonePolicy.E164)
        assertRefused<PhoneNormalizationError.LetterNotSupported>("+1-800-FLOWERS", PhonePolicy.E164)
        assertRefused<PhoneNormalizationError.MisplacedPlus>("+1 212+555 0123", PhonePolicy.E164)
        assertRefused<PhoneNormalizationError.NoDigits>("+", PhonePolicy.E164)
        assertRefused<PhoneNormalizationError.UnpairedSurrogate>("+1212555012" + Char(0xD800), PhonePolicy.E164)
        // CHANGED IN 0.0.4 (#39), and the only expectation in this file that has ever changed.
        // It used to read: "a non-breaking space is not ASCII formatting; the strict policy will not
        // guess at it" - and refused. There is no guess. A no-break space is a space, and this module
        // already reads a decimal digit from every Nd block, so it accepted a fullwidth digit while
        // refusing the fullwidth space beside it. Worse, the same narrowness made the trailing-group
        // guard blind: an en dash slipped past it and returned a folded, wrong number under leniency.
        // The separator class is now as wide as the digit class, and this input normalizes.
        assertEquals("+12125550123", canonical("+1\u00A0212\u00A05550123", PhonePolicy.E164))
    }

    @Test
    fun leniencyDropsCruftAndAcceptsImplausibleNumbers() {
        // The lenient policies relax two things and nothing else: unsupported characters are dropped
        // rather than refused, and a number the metadata calls invalid is normalized anyway.
        assertEquals("+12125550123", canonical("+1\u00A0212\u00A05550123", PhonePolicy.E164Lenient))
        // Too short to be a real US number: the strict policy refuses it, the lenient one takes it.
        assertRefused<PhoneNormalizationError.NotValidForRegion>("+1 212 555", PhonePolicy.E164)
        assertEquals("+1212555", canonical("+1 212 555", PhonePolicy.E164Lenient))
        // What leniency does NOT relax: an unassigned country code has no E.164 form at all, so there
        // is nothing to be lenient about. Accepting it would mean inventing the one thing E.164 needs.
        assertRefused<PhoneNormalizationError.UnknownCountryCode>("+999 1234", PhonePolicy.E164Lenient)
        // Letters are still refused under leniency: they are not cruft, they are a number this
        // normalizer cannot read.
        assertRefused<PhoneNormalizationError.LetterNotSupported>("+1-800-FLOWERS", PhonePolicy.E164Lenient)
    }

    @Test
    fun outputDoesNotDependOnTheRegionUsedToParse() {
        // The E.164-only policies pass a fixed region to the parser because one is required, and this
        // pins that it cannot influence the result - "it does not matter" being exactly the sort of
        // claim that quietly stops being true.
        val international = "+12125550123"
        val viaNoRegion = canonical(international, PhonePolicy.E164)
        for (region in listOf("us", "ca", "gb", "de", "jp")) {
            assertEquals(viaNoRegion, canonical(international, PhonePolicy.e164ForRegion(region)), region)
        }
    }

    @Test
    fun policyIdentitiesAreFrozen() {
        // Renamed in 0.0.4 with the suite-wide id sweep (#29): the identity changed, the bytes did not.
        assertEquals("phone.e164", PhonePolicy.E164.id)
        assertEquals("phone.e164:lenient", PhonePolicy.E164Lenient.id)
        assertEquals("phone.e164:region.ca", PhonePolicy.e164ForRegion("ca").id)
        assertEquals("phone.e164:region.ca:lenient", PhonePolicy.e164ForRegionLenient("ca").id)
        // The region is normalized into the identity, so two spellings of one region are one policy.
        assertEquals(PhonePolicy.e164ForRegion("ca").id, PhonePolicy.e164ForRegion("CA").id)
    }

    @Test
    fun anUnusableRegionFailsWhenThePolicyIsCreated() {
        // Not when a number is normalized under it, and certainly not by falling back to somewhere else.
        assertFailsWith<IllegalArgumentException> { PhonePolicy.e164ForRegion("zz") }
        assertFailsWith<IllegalArgumentException> { PhonePolicy.e164ForRegion("001") }
        assertFailsWith<IllegalArgumentException> { PhonePolicy.e164ForRegion("u") }
        assertFailsWith<IllegalArgumentException> { PhonePolicy.e164ForRegion("") }
    }

    @Test
    fun theFrozenVersionsAreRecorded() {
        // The metadata and digit tables these corpora were recorded against. A change here means the
        // canonical form may have moved, which is what the corpus above is for - and that what the
        // policies accept may have moved, which is what PhoneRetiredRangeTest is for. Neither is a policy
        // version bump by itself; see PhonePolicy for when one is.
        //
        // Moved 9.0.39 -> 9.0.45 with aughtone-phonenumber 0.0.5, and the corpus above passed unchanged
        // on every target, so no canonical byte moved with it. What the metadata CAN move is a refusal,
        // because validity is asked twice here and neither question is about the bytes: a strict policy
        // refuses an invalid number, and the ambiguous-trailing-group guard asks whether the number is
        // already complete without its last group. A region retiring a range therefore refuses a number
        // this suite used to accept, and - the direction worth watching - can also stop the guard firing,
        // so an input that was ambiguous is folded and accepted instead. Both directions are pinned, with a
        // real retired range, in PhoneRetiredRangeTest - this corpus cannot see either, since neither moves
        // a byte. Re-record this only with both corpora green, never to make them green.
        assertEquals("9.0.45", PhoneNumberUtil.metadataVersion)
        assertEquals("17.0.0", PhoneNumberUtil.digitUnicodeVersion)
    }
}
