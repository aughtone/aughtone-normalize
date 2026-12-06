package io.github.aughtone.normalize.email

import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * ## If a test in this file fails, you have changed the canonical form. That is the bug.
 *
 * The expectations below are not a description of what the code currently does — they are the
 * published contract of [EmailPolicy.SubaddressRemoved], and they are correct by definition. A failure
 * here means the implementation moved away from them, never that the expectations are stale.
 *
 * ## Why you must not "fix" this test
 *
 * Callers hash [NormalizedEmail.canonical] into a token and **discard the original value**. They
 * cannot recompute it. If the canonical bytes change for any input, every token already derived
 * from that input becomes unmatchable — silently, with no error, and with no way to find the
 * affected records afterwards, because the inputs are gone.
 *
 * So the damage is done at the moment the bytes change, not at the moment anyone notices. This
 * test is the only thing standing between a plausible-looking improvement and that outcome.
 *
 * ## What to do instead, when the rule genuinely needs to change
 *
 * Mint a NEW policy: a new named constant with its own `id`, or a bumped `version` on the existing
 * one. Add its expectations here as a new corpus alongside these. [EmailPolicy.SubaddressRemoved] keeps
 * producing exactly what it produces below, forever, for as long as anyone might hold a token
 * derived under it. Two policies coexisting is the supported outcome; one policy quietly changing
 * meaning is not.
 *
 * See `docs/knowledge/specifications/DOC-0001-normalization-suite.md`. Adding NFC, IDNA/`ToASCII`,
 * or any provider-specific rule to this policy is exactly the change this file exists to prevent.
 *
 * ## Changes that ARE allowed here
 *
 * Adding cases. If you find an input class that is not pinned, pin it — this corpus is a floor,
 * not a ceiling. Deleting or editing an existing expectation is not an allowed change.
 *
 * Characters are written as escapes so a reviewer can see exactly which code points are pinned, and so
 * no editor or bundler can quietly substitute one. The substitutions that matter most are invisible:
 * a confusable glyph or a reordered combining mark leaves every assertion here passing while the case
 * it was written to cover is gone. `tools:suite-invariants` enforces this, so a literal non-ASCII
 * character in an expectation fails the build rather than waiting for a reviewer to notice it.
 */
class EmailByteStabilityTest {

    private fun canonical(value: String, policy: EmailPolicy): String =
        when (val o = normalizeEmail(value, policy)) {
            is Outcome.Success -> o.data.canonical
            is Outcome.Failure -> throw AssertionError(
                "FROZEN CORPUS BROKEN: an input that must normalize now fails with " +
                    "${o.exception::class.simpleName}. Do not change the expectation \u2014 the " +
                    "implementation regressed.",
            )
        }

    /**
     * Input to canonical output under [EmailPolicy.SubaddressRemoved]. Every pair is frozen. The comment
     * above each group says which rule it pins, so a later reader can tell what a failure means
     * without reverse-engineering the implementation.
     */
    private val subaddressRemovedCorpus: List<Pair<String, String>> = listOf(
        // already canonical — the identity case
        "user@example.com" to "user@example.com",

        // ASCII case folding, both sides of the separator
        "User@Example.COM" to "user@example.com",
        "USER@EXAMPLE.COM" to "user@example.com",

        // Whitespace trimmed from both ends - the ASCII set, the rest of Unicode's whitespace, and the
        // invisible format characters that arrive by the same accidents. Frozen list, never a property
        // lookup; `TrimableWhitespaceTest` pins the set and the reason.
        "  user@example.com  " to "user@example.com",
        "\tuser@example.com\r\n" to "user@example.com",
        "\u000Buser@example.com\u000C" to "user@example.com",

        // RFC 5233 subaddress stripped, from the FIRST plus in the local part
        "user+tag@example.com" to "user@example.com",
        "user+a+b@example.com" to "user@example.com",
        "USER+TAG@EXAMPLE.COM" to "user@example.com",

        // a plus in the DOMAIN is not a subaddress and is left alone
        "user@exa+mple.com" to "user@exa+mple.com",

        // dots are significant EVERYWHERE, gmail included — there are no provider rules
        "u.s.e.r@gmail.com" to "u.s.e.r@gmail.com",
        "First.Last@Example.com" to "first.last@example.com",
        "U.S.E.R+tag@GoogleMail.com" to "u.s.e.r@googlemail.com",

        // non-ASCII is preserved, and non-ASCII case is NOT folded
        "Jos\u00E9@Example.com" to "jos\u00E9@example.com",
        "\u00C4@example.com" to "\u00C4@example.com",
        "\u00C4\u00D6\u00DC@example.com" to "\u00C4\u00D6\u00DC@example.com",

        // a well-formed supplementary character passes through untouched
        "a\uD83D\uDE00@example.com" to "a\uD83D\uDE00@example.com",

        // the separator is the LAST one, so a local part may legally contain one
        "A@B@C.com" to "a@b@c.com",

        // CHANGED IN 0.0.4 (#40). This used to read "Unicode whitespace is NOT trimmed. The trim is
        // ASCII-only on purpose: Char.isWhitespace() is Unicode-version dependent and would drift between
        // platforms and over time" - and kept both. The concern was right and the conclusion did not
        // follow: it argues against a PROPERTY LOOKUP, not against trimming. A frozen list of code points
        // cannot drift, so the promise survives and the accident does not: an address copied out of a
        // formatted page kept its no-break space, an address read from a file kept its byte-order mark,
        // and the same address pasted two ways gave two tokens with nothing to report it.
        "\u3000user@example.com" to "user@example.com",
        "user@example.com\u00A0" to "user@example.com",

        // no IDNA, no ToASCII, no punycode — the domain is raw bytes, ASCII-lowercased only
        "user@caf\u00E9.fr" to "user@caf\u00E9.fr",
        "User@CAF\u00C9.fr" to "user@caf\u00C9.fr",
    )

    @Test
    fun byteStableV1ProducesTheFrozenCanonicalBytes() {
        for ((input, expected) in subaddressRemovedCorpus) {
            assertEquals(
                expected,
                canonical(input, EmailPolicy.SubaddressRemoved),
                "FROZEN CORPUS BROKEN for input <$input>. The canonical form of SubaddressRemoved has " +
                    "changed. Do NOT update this expectation \u2014 mint a new policy version instead. " +
                    "See the class KDoc.",
            )
        }
    }

    @Test
    fun subaddressRemovedCorpusIsIdempotent() {
        // An already-canonical value must survive a second pass unchanged, or a caller that
        // normalizes twice derives a different token from one that normalizes once.
        for ((_, expected) in subaddressRemovedCorpus) {
            assertEquals(
                expected,
                canonical(expected, EmailPolicy.SubaddressRemoved),
                "FROZEN CORPUS BROKEN: canonical output <$expected> is not stable under a second " +
                    "pass. Do NOT update this expectation.",
            )
        }
    }

    /**
     * Frozen too. The policy identity is stored beside every derived token and is what a caller
     * matches on later, so renaming it orphans stored data exactly as a byte change would.
     */
    @Test
    fun policyIdentityIsFrozen() {
        assertEquals(
            "email:subaddress.removed",
            EmailPolicy.SubaddressRemoved.id,
            "FROZEN: this id is stored beside every derived token. Renaming it orphans them.",
        )
        assertEquals(
            1,
            EmailPolicy.SubaddressRemoved.version,
            "FROZEN: bump this only by minting a NEW policy, never by editing SubaddressRemoved.",
        )
        // Renamed in 0.0.4 with the suite-wide id sweep (#29), and the default flipped: the base now keeps
        // the subaddress and removing it is the option. Both policies' bytes are exactly what they were.
        // This id moved twice while the suite was alpha - `email.lenient` in 0.0.1, `email.byte-stable+lenient`
        // in 0.0.2 - and in 0.0.3 names its rule, because the policy is not lenient. The bytes never moved.
        // The breaks are recorded in CHANGELOG.md; nothing else may change this.
        assertEquals(
            "email",
            EmailPolicy.Address.id,
            "FROZEN: this id is stored beside every derived token. Renaming it orphans them.",
        )
        assertEquals(1, EmailPolicy.Address.version, "FROZEN: published policy version.")
    }

    /**
     * [EmailPolicy.Address] is published too, so its bytes are equally frozen. Tokens derived under it are as permanent as
     * any other policy's, so a change to these bytes orphans them just the same.
     *
     * Its id moved during alpha, before any consumer had derived anything under it: `email.lenient`, then
     * `email.byte-stable+lenient`, then `email.byte-stable+subaddressed`. Those were deliberate alpha breaks,
     * taken before adoption rather than after, and they are not a precedent: the canonical bytes below never
     * changed, and neither an id nor a byte moves once anyone holds a token.
     */
    @Test
    fun subaddressedProducesTheFrozenCanonicalBytes() {
        val corpus = listOf(
            // trim + ASCII-lowercase ONLY — the subaddress is deliberately kept
            "  User+Tag@Gmail.com  " to "user+tag@gmail.com",
            "U.S.E.R@gmail.com" to "u.s.e.r@gmail.com",
            "Jos\u00E9+x@Example.com" to "jos\u00E9+x@example.com",
        )
        for ((input, expected) in corpus) {
            assertEquals(
                expected,
                canonical(input, EmailPolicy.Address),
                "FROZEN CORPUS BROKEN for Address, input <$input>. Do NOT update this expectation.",
            )
        }
    }

    /**
     * These inputs are refused today. A refusal quietly becoming an acceptance is a lesser problem
     * than a byte change — nothing already stored moves — but it is still a contract change, and
     * the typed reason is part of the published API.
     */
    @Test
    fun refusalsAreFrozen() {
        val refusals = listOf<Pair<String, (Throwable) -> Boolean>>(
            "not-an-email" to { it is EmailNormalizationError.MissingAtSign },
            "@example.com" to { it is EmailNormalizationError.EmptyLocalPart },
            "user@" to { it is EmailNormalizationError.EmptyDomain },
            "+tag@example.com" to { it is EmailNormalizationError.EmptyLocalPart },
            // Built from code units, not written as literals: a lone surrogate in source is corrupted
            // to U+FFFD by the JS bundler, which would leave this expectation passing while testing
            // nothing on that target. The expectation itself is unchanged - these inputs are refused.
            ("user" + Char(0xD83D) + "@example.com") to { it is EmailNormalizationError.UnpairedSurrogate },
            ("user" + Char(0xDE00) + "@example.com") to { it is EmailNormalizationError.UnpairedSurrogate },
        )
        for ((input, isExpected) in refusals) {
            when (val o = normalizeEmail(input, EmailPolicy.SubaddressRemoved)) {
                is Outcome.Success -> throw AssertionError(
                    "FROZEN: input <$input> must be refused, but normalized to <${o.data.canonical}>.",
                )
                is Outcome.Failure -> assertTrue(
                    isExpected(o.exception),
                    "FROZEN: input <$input> is refused with the wrong typed reason " +
                        "(${o.exception::class.simpleName}). The reason is part of the API.",
                )
            }
        }
    }
}
