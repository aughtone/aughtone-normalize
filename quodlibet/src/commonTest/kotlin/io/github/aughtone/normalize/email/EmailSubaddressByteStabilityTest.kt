package io.github.aughtone.normalize.email

import io.github.aughtone.types.outcome.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * FROZEN CORPUS. DO NOT UPDATE THE EXPECTED VALUES IN THIS FILE.
 *
 * The contract of [EmailSubaddressPolicy.V1]: the subaddress a caller tokenizes, and the proof
 * that the mailbox beside it is the one [normalizeEmail] produces under [EmailPolicy.SubaddressRemoved]. A
 * failure here means the implementation moved - a tag token or a mailbox token derived today would no
 * longer match one derived before - never that the expectations are stale. A rule change is a new policy
 * version, not an edit. See `EmailByteStabilityTest` and DOC-0001.
 *
 * Adding cases is allowed. Editing or deleting an expectation is not.
 *
 * Characters are written as escapes so a reviewer can see exactly which code points are pinned, and so
 * no editor or bundler can quietly substitute one. The substitutions that matter most are invisible:
 * a confusable glyph or a reordered combining mark leaves every assertion here passing while the case
 * it was written to cover is gone. `tools:suite-invariants` enforces this, so a literal non-ASCII
 * character in an expectation fails the build rather than waiting for a reviewer to notice it.
 */
class EmailSubaddressByteStabilityTest {

    private val policy = EmailSubaddressPolicy.V1

    private fun read(value: String): NormalizedEmailWithSubaddress {
        val outcome = normalizeEmailWithSubaddress(value, policy)
        assertTrue(outcome is Outcome.Success, "FROZEN CORPUS BROKEN: <$value> must normalize. Do NOT update this expectation.")
        return outcome.data
    }

    /** Input to the frozen subaddress, `null` where the address has none. */
    private val corpus: List<Pair<String, String?>> = listOf(
        // no plus: no subaddress, not an empty one
        "user@example.com" to null,

        // a plus with nothing after it: the empty subaddress, which is what the address says
        "user+@example.com" to "",

        // an ordinary tag
        "user+tag@example.com" to "tag",

        // everything after the FIRST plus, further pluses included
        "user+a+b@example.com" to "a+b",

        // ASCII-lowercased like the rest of the local part
        "USER+TAG@EXAMPLE.COM" to "tag",

        // ASCII whitespace trimmed from the address, not from inside the tag
        "  user+Tag@example.com\t\r\n" to "tag",

        // a plus in the DOMAIN is not a subaddress
        "user@exa+mple.com" to null,

        // the separator is the LAST @, so the local part, and its tag, may contain one
        "a+b@c@example.com" to "b@c",

        // non-ASCII is preserved and its case is not folded
        "user+\u00C4\u00E9@example.com" to "\u00C4\u00E9",
    )

    @Test
    fun subaddressesAreTheFrozenBytes() {
        for ((input, expected) in corpus) {
            assertEquals(
                expected,
                read(input).subaddress?.canonical,
                "FROZEN CORPUS BROKEN for input <$input>. Do NOT update this expectation.",
            )
        }
    }

    @Test
    fun theMailboxIsExactlyTheByteStableV1Normalization() {
        val inputs = corpus.map { it.first } + listOf(
            "u.s.e.r@gmail.com",
            "user@example.com",
            "\u3000user+x@example.com",
            "user+x@caf\u00E9.fr",
        )
        for (input in inputs) {
            val direct = normalizeEmail(input, EmailPolicy.SubaddressRemoved)
            assertTrue(direct is Outcome.Success, "<$input>")
            assertEquals(direct.data, read(input).mailbox, "mailbox for <$input> differs from normalizeEmail")
        }
    }

    @Test
    fun theSubaddressCarriesTheFrozenIdentity() {
        // Renamed in 0.0.4 with the suite-wide id sweep (#29): the identity changed, the bytes did not.
        assertEquals("email.subaddress", policy.id)
        assertEquals(1, policy.version)
        val tag = read("user+tag@example.com").subaddress
        assertEquals("email.subaddress", tag?.policyId)
        assertEquals(1, tag?.policyVersion)
        assertEquals("email:subaddress.removed", read("user+tag@example.com").mailbox.policyId)
    }

    @Test
    fun refusalsAreThoseOfNormalizeEmail() {
        val refused = listOf(
            "userexample.com" to EmailNormalizationError.MissingAtSign::class,
            "user@" to EmailNormalizationError.EmptyDomain::class,
            "@example.com" to EmailNormalizationError.EmptyLocalPart::class,
            "+tag@example.com" to EmailNormalizationError.EmptyLocalPart::class,
            // The surrogate is constructed rather than written - see [withLoneSurrogate].
            withLoneSurrogate("user", "@example.com") to EmailNormalizationError.UnpairedSurrogate::class,
        )
        for ((input, expected) in refused) {
            val outcome = normalizeEmailWithSubaddress(input, policy)
            assertTrue(outcome is Outcome.Failure, "<$input> must be refused")
            assertEquals(expected, outcome.exception::class, "<$input>")
            val direct = normalizeEmail(input, EmailPolicy.SubaddressRemoved)
            assertTrue(direct is Outcome.Failure)
            assertEquals(direct.exception::class, outcome.exception::class, "<$input> refused differently")
            assertFalse(outcome.exception.message.orEmpty().contains("tag"), "<$input> error carries the input")
        }
    }

    @Test
    fun anAddressWithoutASubaddressHasNone() {
        assertNull(read("user@example.com").subaddress)
        assertIs<NormalizedEmailSubaddress>(read("user+@example.com").subaddress)
    }

/**
 * A string carrying an unpaired high surrogate between [before] and [after], built so that the character
 * never appears in a literal the compiler emits.
 *
 * `"a" + 0xD800.toChar() + "b"` is a **constant expression**: the compiler folds it and writes the
 * surrogate into the generated source. A lone surrogate is not a Unicode scalar value, so it has no UTF-8
 * representation at all - a generator can only carry one by escaping it, and one written raw comes back as
 * a replacement character. The input then silently stops being the one under test, and an assertion loose
 * enough not to notice passes while testing nothing.
 *
 * Routing the code point through a call the compiler cannot evaluate keeps it out of emitted source, and
 * the checks below fail loudly if a build mangles it anyway. **Do not simplify this back into a literal:**
 * the previous fix here was exactly that reasoning, and it put the bug back.
 * See aughtone/aughtone-normalize#34.
 */
private fun withLoneSurrogate(before: String, after: String): String {
    val code = listOf(0xD800).first()
    val built = before + Char(code) + after
    assertEquals(
        before.length + 1 + after.length,
        built.length,
        "this build mangled the lone surrogate - the case below would test the wrong input (see #34)",
    )
    assertEquals(
        code,
        built[before.length].code,
        "this build mangled the lone surrogate - the case below would test the wrong input (see #34)",
    )
    return built
}
}
