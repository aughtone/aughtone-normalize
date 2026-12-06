package io.github.aughtone.normalize.phone

import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * **The spelling of a separator must not change the answer.** Every case here is a number this suite
 * already pins in ASCII, rewritten with the separator someone actually typed - a typographic dash from a
 * word processor, a no-break space from a web page, fullwidth punctuation from a CJK keyboard - and every
 * one must give exactly what its ASCII twin gives, acceptance and refusal alike.
 *
 * This exists because the separator class was once narrower than the digit class. A decimal digit is read
 * from every `Nd` block, so `＋１ ２１２ ５５５ ０１２３` was understood; the separators around it were
 * matched against seven ASCII characters, so `+43 1 58058–0` with an en dash dropped its dash, took the
 * trailing-group guard with it, and returned `+431580580` - the wrong line, and the exact number #30
 * exists to refuse. See aughtone/aughtone-normalize#39.
 *
 * Characters are written as escapes so a reviewer can see exactly which code points are pinned, and so
 * no editor or bundler can quietly substitute one. The substitutions that matter most are invisible:
 * a confusable glyph or a reordered combining mark leaves every assertion here passing while the case
 * it was written to cover is gone. `tools:suite-invariants` enforces this, so a literal non-ASCII
 * character in an expectation fails the build rather than waiting for a reviewer to notice it.
 */
class PhoneSeparatorByteStabilityTest {

    private fun read(value: String, policy: PhonePolicy): Outcome<NormalizedPhone> =
        normalizePhone(value, policy)

    private fun canonical(value: String, policy: PhonePolicy): String {
        val outcome = read(value, policy)
        assertTrue(outcome is Outcome.Success, "FROZEN CORPUS BROKEN: <$value> must normalize, got $outcome")
        return outcome.data.canonical
    }

    /** Every dash that is written where a hyphen is meant. */
    private val dashes = listOf(
        '-' to "hyphen-minus",
        '\u2010' to "hyphen",
        '\u2011' to "non-breaking hyphen",
        '\u2012' to "figure dash",
        '\u2013' to "en dash",
        '\u2014' to "em dash",
        '\u2015' to "horizontal bar",
        '\u2212' to "minus sign",
        '\uFF0D' to "fullwidth hyphen-minus",
        '\u30FC' to "katakana-hiragana prolonged sound mark",
    )

    /** Every space that is written between groups. */
    private val spaces = listOf(
        ' ' to "space",
        '\u00A0' to "no-break space",
        '\u00AD' to "soft hyphen",
        '\u200B' to "zero-width space",
        '\u2060' to "word joiner",
        '\u3000' to "ideographic space",
    )

    @Test
    fun aDurchwahlRefusesWhicheverDashWasTyped() {
        // The bug this file exists for. Autocorrect turns `-` into an en dash on its own, so the
        // non-ASCII spellings are the ordinary ones once text has been through anything that formats it.
        for ((dash, name) in dashes) {
            val input = "+43 1 58058${dash}0"
            for (policy in listOf(PhonePolicy.E164, PhonePolicy.E164Lenient)) {
                val outcome = read(input, policy)
                assertTrue(
                    outcome is Outcome.Failure && outcome.exception is PhoneNormalizationError.AmbiguousTrailingGroup,
                    "FROZEN CORPUS BROKEN: <$input> ($name) under ${policy.id} must refuse as ambiguous, got $outcome",
                )
            }
        }
    }

    @Test
    fun anOrdinaryNumberNormalizesWhicheverSeparatorWasTyped() {
        for ((separator, name) in dashes + spaces) {
            val input = "+1${separator}212${separator}555${separator}0123"
            for (policy in listOf(PhonePolicy.E164, PhonePolicy.E164Lenient)) {
                assertEquals(
                    "+12125550123",
                    canonical(input, policy),
                    "FROZEN CORPUS BROKEN: <$input> ($name) under ${policy.id}",
                )
            }
        }
    }

    @Test
    fun aNumberWrittenWhollyInFullwidthCharactersNormalizes() {
        // Fullwidth digits were always accepted; the fullwidth punctuation beside them was not, which is
        // the mismatch in one line. `＋` was already handled, which is why it was the only one that worked.
        assertEquals("+12125550123", canonical("\uFF0B\uFF11\uFF08\uFF12\uFF11\uFF12\uFF09\uFF15\uFF15\uFF15\uFF0D\uFF10\uFF11\uFF12\uFF13", PhonePolicy.E164))
        assertEquals("+493012345678", canonical("\uFF0B\uFF14\uFF19\u3000\uFF13\uFF10\u3000\uFF11\uFF12\uFF13\uFF14\uFF15\uFF16\uFF17\uFF18", PhonePolicy.E164))
    }

    @Test
    fun aWaitForDialToneIsRefusedLikeEveryOtherMarker() {
        // `~` and its siblings say what follows is not the number. Dropping one and running the digits
        // together folds a wrong number exactly as a comma would, so they refuse under every policy.
        for (marker in listOf('~', '\u2053', '\u223C', '\uFF5E')) {
            val input = "+1 212 555 0123${marker}4"
            for (policy in listOf(PhonePolicy.E164, PhonePolicy.E164Lenient)) {
                val outcome = read(input, policy)
                assertTrue(
                    outcome is Outcome.Failure && outcome.exception is PhoneNormalizationError.PostDialNotSupported,
                    "FROZEN CORPUS BROKEN: <$input> under ${policy.id} must refuse, got $outcome",
                )
            }
        }
    }
}
