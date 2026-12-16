package io.github.aughtone.normalize.unicode

import io.github.aughtone.normalize.common.PolicyIdentityError
import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * ## What this pins
 *
 * In a policy that also holds a rule which creates or exposes whitespace - `nfkc`, `nfkd`, `nfkc.casefold`
 * or `mark.removed` - the space rules run after it, and the id lists them after it. Up to `0.0.7` they ran
 * first, which left some results with a leading space or two adjacent spaces, so that normalizing them
 * again changed the bytes. Both sides are pinned here:
 *
 * The same holds for a case rule with a compatibility form, which can produce capitals (`nfkc:case.folded`),
 * and the normalization form now runs again after any rule that can leave text out of it - a case rule
 * after the form, `mark.removed`, and `space.removed` after the form.
 *
 * - the current ids and the bytes they produce, and
 * - the ids `0.0.7` stored, which must go on resolving to exactly the bytes they were derived under,
 *   because a caller holding one cannot re-derive anything else.
 *
 * ## Changes that ARE allowed
 *
 * Adding cases. Deleting or editing an existing expectation is not.
 */
class TextLateSpaceByteStabilityU17Test {

    private val u17 = UnicodeRelease.U17

    private fun resolved(id: String): TextPolicy =
        when (val outcome = UnicodePolicies.resolve(id, 1)) {
            is Outcome.Success -> outcome.data as TextPolicy
            is Outcome.Failure -> throw AssertionError("FROZEN: <$id> must resolve, got ${outcome.exception}")
        }

    private val diaeresis = "\u00A8"                 // DIAERESIS: NFKC makes it a space and a combining mark

    @Test
    fun spaceRulesRunAfterTheRulesThatMoveWhitespace() {
        val nfkcTrimmed = TextPolicy(u17) { unicode { trim(); collapseSpace(); nfkc() } }
        assertEquals("text.u17:nfkc:space.trimmed:space.collapsed", nfkcTrimmed.id)
        assertEquals("\u0308b", nfkcTrimmed.apply(diaeresis + "b"))

        val folded = TextPolicy(u17) { unicode { trim(); collapseSpace(); nfd(); removeMarks() } }
        assertEquals("text.u17:nfd:mark.removed:space.trimmed:space.collapsed", folded.id)
        assertEquals("a b", folded.apply("a \u0301 b"))

        val removed = TextPolicy(u17) { unicode { removeSpace(); nfkc() } }
        assertEquals("text.u17:nfkc:space.removed", removed.id)
        // Removing the space joins `a` and the combining diaeresis, and the form runs again to compose them.
        assertEquals("\u00E4b", removed.apply("a" + diaeresis + "b"))
    }

    @Test
    fun removingASpaceRenormalizesWhatItJoins() {
        val composed = TextPolicy(u17) { unicode { removeSpace(); nfkc() } }
        assertEquals("\uAC00", composed.apply("\u1100 \u1161"))          // jamo either side of a space compose once it is gone
        val decomposed = TextPolicy(u17) { unicode { removeSpace(); nfkd() } }
        assertEquals("a\u0323\u0301", decomposed.apply("a\u0301 \u0323"))  // and marks either side are put in canonical order
        for (policy in listOf(composed, decomposed)) {
            for (input in listOf("\u1100 \u1161", "a\u0301 \u0323", "a" + diaeresis + "b")) {
                val once = policy.apply(input)
                assertEquals(once, policy.apply(once), "FROZEN: ${policy.id} is not idempotent for <$input>")
            }
        }
    }

    @Test
    fun aCaseRuleRunsAfterACompatibilityForm() {
        // NFKC turns SQUARE MHZ into capitals, so the folding has to come after it.
        val folded = TextPolicy(u17) { unicode { casefold(); nfkc() } }
        assertEquals("text.u17:nfkc:case.folded", folded.id)
        assertEquals("mhz", folded.apply("\u3392"))
        assertEquals("text.u17:case.folded:nfkc", resolved("text.u17:case.folded:nfkc").id)
        assertEquals("MHz", resolved("text.u17:case.folded:nfkc").apply("\u3392"))     // what 0.0.7 stored
        // The canonical forms produce nothing a case rule would change, so those ids keep their order.
        assertEquals("text.u17:case.folded:nfc", TextPolicy(u17) { unicode { casefold(); nfc() } }.id)
    }

    @Test
    fun theFormRunsAgainAfterMarksAreRemoved() {
        // Removing the mark between two jamo lets them compose. The id is unchanged; the bytes for this
        // input changed in 0.0.8, which the changelog records as breaking.
        val policy = TextPolicy(u17) { unicode { nfc(); removeMarks() } }
        assertEquals("text.u17:nfc:mark.removed", policy.id)
        assertEquals("\uAC00", policy.apply("\u1100\u0301\u1161"))
    }

    @Test
    fun idsWithoutSuchARuleAreUnchanged() {
        assertEquals("text.u17:space.trimmed:case.folded:nfc", TextPolicy.CaselessU17.id)
        assertEquals("text:space.trimmed:case.lower", TextPolicy.TrimLowercase.id)
        assertEquals("text.u17:space.trimmed:space.collapsed:nfd", TextPolicy(u17) { unicode { trim(); collapseSpace(); nfd() } }.id)
    }

    @Test
    fun idsStoredBy007KeepTheirBytes() {
        val nfkcTrimmed = resolved("text.u17:space.trimmed:space.collapsed:nfkc")
        assertEquals("text.u17:space.trimmed:space.collapsed:nfkc", nfkcTrimmed.id)
        assertEquals(" \u0308b", nfkcTrimmed.apply(diaeresis + "b"))

        val folded = resolved("text.u17:space.trimmed:space.collapsed:nfd:mark.removed")
        assertEquals("a  b", folded.apply("a \u0301 b"))

        val removed = resolved("text.u17:space.removed:nfkc")
        assertEquals("a \u0308b", removed.apply("a" + diaeresis + "b"))

        // The old and the current policy are different policies, because their bytes differ.
        assertTrue(nfkcTrimmed != TextPolicy(u17) { unicode { trim(); collapseSpace(); nfkc() } })
    }

    @Test
    fun removingSpacesAndSpacingTheKeepSetAreRefusedTogether() {
        val refused = runCatching { TextPolicy(u17) { unicode { removeSpace(); keepAlnumSpaced() } } }.exceptionOrNull()
        assertTrue(refused is TextPolicyError.ContradictoryRules)
        // 0.0.7 built it, so a value stored under it still re-derives: space removed first, then the keep-set.
        val stored = resolved("text.u17:space.removed:alnum.only.spaced")
        assertEquals("a b", stored.apply("a-b"))
        assertEquals("ab", stored.apply("a b"))
    }

    @Test
    fun aRulePublishedLaterHasNoOldOrder() {
        // nfkc.casefold was never published with its space rules first, so that spelling names nothing.
        val outcome = UnicodePolicies.resolve("text.u17:space.trimmed:nfkc.casefold", 1)
        assertTrue(outcome is Outcome.Failure && outcome.exception is PolicyIdentityError.NotCanonical)
        assertTrue(UnicodePolicies.resolve("text.u17:nfkc.casefold:space.trimmed", 1) is Outcome.Success)
    }
}
