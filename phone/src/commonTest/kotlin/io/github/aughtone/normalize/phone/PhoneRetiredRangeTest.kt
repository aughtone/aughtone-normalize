package io.github.aughtone.normalize.phone

import io.github.aughtone.phonenumber.PhoneNumberUtil
import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FROZEN CORPUS for what a metadata refresh can move WITHOUT moving a canonical byte.
 *
 * ## Why this file exists beside the byte-stability corpus
 *
 * `:phone` asks libphonenumber about validity twice, and neither question is about the bytes it writes.
 * A strict policy refuses a number the metadata calls invalid, and the ambiguous-trailing-group guard
 * decides whether a trailing group is an extension by asking whether the number is already complete
 * without it. So a refresh that retires a range can change what this suite accepts while every byte in
 * [PhoneByteStabilityTest] stays put - and the most dangerous change, a refusal becoming an acceptance,
 * cannot show up in a corpus of accepted bytes at all. This file pins inputs that sit on exactly those
 * two questions, so a refresh that moves them fails here instead of shipping unnoticed.
 *
 * ## Why these numbers are not from a documentation range
 *
 * Every number in the byte-stability corpus comes from a range reserved for examples. These cannot, by
 * construction: the case needs a number whose validity CHANGED between metadata releases, and a reserved
 * documentation range is reserved precisely so that it never does. So this file uses the example the
 * dependency's own release notes give for the change - Zimbabwe's legacy seven-digit Harare fixed-line
 * form, `1312345` - which the numbering plan has retired. Under the metadata this file is recorded
 * against, libphonenumber declares that form invalid, which was measured rather than assumed. It is kept
 * to this one region on purpose: one retired form is enough to hold both paths, and every additional real
 * range is another number in a public repository.
 *
 * ## Re-recording
 *
 * Unlike the byte-stability corpus, these expectations are EXPECTED to move eventually - the next refresh
 * that touches Zimbabwe may change them. That is the point: a failure here means a refresh changed what
 * this suite accepts. Re-derive every case against the new metadata, record the new expectations, and say
 * in the changelog which ones moved and in which direction. Never re-record to make the file green
 * without knowing what moved.
 */
class PhoneRetiredRangeTest {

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
    fun theseWereRecordedAgainstThisMetadata() {
        // If this fails, the metadata moved. Every expectation below depends on it, so re-derive each one
        // against the new release before touching this line - see the class comment.
        assertEquals("9.0.45", PhoneNumberUtil.metadataVersion)
    }

    @Test
    fun aRetiredNumberIsRefusedByAStrictPolicy() {
        // Accepted as +2631312345 under metadata 9.0.39. The bytes it would produce did not change; what
        // changed is that a strict policy no longer accepts it at all.
        assertRefused<PhoneNormalizationError.NotValidForRegion>("+263 1312345", PhonePolicy.E164)
        assertRefused<PhoneNormalizationError.NotValidForRegion>("+2631312345", PhonePolicy.E164)
    }

    @Test
    fun aRetiredNumberIsStillAcceptedLeniently() {
        // A lenient policy asks nothing about validity, so retiring the range does not reach it. Pinned so
        // that stays true: the two policies are supposed to differ here, and only here.
        assertEquals("+2631312345", canonical("+263 1312345", PhonePolicy.E164Lenient), "FROZEN")
        assertEquals("+2631312345", canonical("+2631312345", PhonePolicy.E164Lenient), "FROZEN")
    }

    @Test
    fun aTrailingGroupAfterARetiredNumberIsNoLongerAmbiguous() {
        // THE case this file exists for. Under metadata 9.0.39 the leading `+263 1312345` was a complete
        // number, so the guard refused both inputs as AmbiguousTrailingGroup: the input could be a number
        // plus extension 6, or a longer number, and nothing in the characters says which.
        //
        // Under 9.0.45 that leading part is no longer a valid number, so by the guard's own rule the group
        // is not ambiguous - it is taken as part of the number. A lenient policy then ACCEPTS the folded
        // number, which is invalid in both releases. An input someone wrote as "number, extension 6" now
        // produces a different number, and nothing reports it.
        //
        // The guard is behaving as designed: it is the metadata underneath it that moved. Whether the
        // guard should stop depending on validity is a separate decision; what this pins is that the
        // movement is visible.
        assertEquals("+26313123456", canonical("+263 1312345-6", PhonePolicy.E164Lenient), "FROZEN")
        assertEquals("+26313123456", canonical("+263 1312345 6", PhonePolicy.E164Lenient), "FROZEN")

        // A strict policy still refuses, because the folded number is invalid - but for a different reason
        // than it used to, which a test asserting only "refused" would not have noticed.
        assertRefused<PhoneNormalizationError.NotValidForRegion>("+263 1312345-6", PhonePolicy.E164)
        assertRefused<PhoneNormalizationError.NotValidForRegion>("+263 1312345 6", PhonePolicy.E164)
    }
}
