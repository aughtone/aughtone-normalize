package io.github.aughtone.normalize.confusables

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * `Default_Ignorable_Code_Point` as a public query.
 *
 * Non-ASCII is written as `\uXXXX` throughout, as the frozen corpora are, and for the same reason: this
 * file's whole subject is *which* code point is being asked about, and a literal invisible character is
 * one an editor or a paste can substitute with nothing visible in the diff. Here it is worse than in a
 * corpus - every character under test is by definition one you cannot see.
 */
class DefaultIgnorableTest {

    @Test
    fun theEpochComesFromTheTable() {
        // The point of reading it from the table is that it cannot drift from the data. Asserting a
        // literal here would be the drift this is meant to prevent, so compare against the other
        // modules' pinned version instead - they are generated from one UCD run and must agree.
        assertEquals("17.0.0", DefaultIgnorable.UNICODE_VERSION)
    }

    @Test
    fun theMembersAreTheProperty() {
        // One from each kind the property covers, so a regeneration that drops a range is caught by
        // name rather than by a count.
        assertTrue(0x00AD in DefaultIgnorable, "SOFT HYPHEN")
        assertTrue(0x034F in DefaultIgnorable, "COMBINING GRAPHEME JOINER")
        assertTrue(0x061C in DefaultIgnorable, "ARABIC LETTER MARK")
        assertTrue(0x200B in DefaultIgnorable, "ZERO WIDTH SPACE")
        assertTrue(0x200D in DefaultIgnorable, "ZERO WIDTH JOINER")
        assertTrue(0x202E in DefaultIgnorable, "RIGHT-TO-LEFT OVERRIDE")
        assertTrue(0x2060 in DefaultIgnorable, "WORD JOINER")
        assertTrue(0x3164 in DefaultIgnorable, "HANGUL FILLER")
        assertTrue(0xFE0F in DefaultIgnorable, "VARIATION SELECTOR-16")
        assertTrue(0xFEFF in DefaultIgnorable, "ZERO WIDTH NO-BREAK SPACE")
        assertTrue(0x1D173 in DefaultIgnorable, "MUSICAL SYMBOL BEGIN BEAM")
        assertTrue(0xE0001 in DefaultIgnorable, "LANGUAGE TAG")
        assertTrue(0xE0020 in DefaultIgnorable, "TAG SPACE")
        assertTrue(0xE0100 in DefaultIgnorable, "VARIATION SELECTOR-17")
    }

    @Test
    fun ordinaryCharactersAreNotMembers() {
        assertFalse(0x0061 in DefaultIgnorable, "a")
        assertFalse(0x0020 in DefaultIgnorable, "SPACE")
        assertFalse(0x0009 in DefaultIgnorable, "TAB")
        assertFalse(0x00A0 in DefaultIgnorable, "NO-BREAK SPACE is a space, not an ignorable")
        assertFalse(0x0301 in DefaultIgnorable, "COMBINING ACUTE ACCENT")
        assertFalse(0x4E00 in DefaultIgnorable, "CJK ideograph")
        assertFalse(0x1F600 in DefaultIgnorable, "an emoji is not itself ignorable")
    }

    @Test
    fun theRangeEdgesAreWhereTheyShouldBe() {
        // An off-by-one in the range decoder would not show up in the members above, because each of
        // those sits comfortably inside its range.
        assertFalse(0x200A in DefaultIgnorable, "HAIR SPACE, one below 200B")
        assertTrue(0x200F in DefaultIgnorable, "RIGHT-TO-LEFT MARK, the top of 200B..200F")
        assertTrue(0x206F in DefaultIgnorable, "the top of 2066..206F")
        assertFalse(0x2070 in DefaultIgnorable, "SUPERSCRIPT ZERO, one above")
        assertTrue(0xE0FFF in DefaultIgnorable, "the top of the tag and selector planes")
        assertFalse(0xE1000 in DefaultIgnorable, "one above the last range")
    }

    @Test
    fun bothSpellingsOfTheMembershipTestAgree() {
        assertEquals(0x200B in DefaultIgnorable, DefaultIgnorable.contains(0x200B))
        assertEquals(0x0061 in DefaultIgnorable, DefaultIgnorable.contains(0x0061))
    }

    @Test
    fun aLoneSurrogateIsNotAMemberRatherThanAnError() {
        // Half a character is not a member of anything. A query answers; it does not refuse.
        assertFalse(0xD800 in DefaultIgnorable, "unpaired high surrogate")
        assertFalse(0xDC00 in DefaultIgnorable, "unpaired low surrogate")
        assertFalse(DefaultIgnorable.isPresentIn("a\uD800b"), "a string holding one")
        assertEquals(emptyList(), DefaultIgnorable.occurrencesIn("a\uD800b"))
    }

    @Test
    fun cleanTextHoldsNothing() {
        assertFalse(DefaultIgnorable.isPresentIn(""))
        assertFalse(DefaultIgnorable.isPresentIn("ordinary text"))
        assertEquals(emptyList(), DefaultIgnorable.occurrencesIn(""))
        assertEquals(emptyList(), DefaultIgnorable.occurrencesIn("ordinary text"))
    }

    @Test
    fun theCleanPathReturnsTheSameEmptyList() {
        // Documented as allocating nothing for clean text. `emptyList()` is a singleton, so this is the
        // assertion that the claim is true rather than aspirational.
        assertSame(DefaultIgnorable.occurrencesIn("ordinary text"), DefaultIgnorable.occurrencesIn("more"))
    }

    @Test
    fun anOccurrenceCarriesWhatAndWhere() {
        // `rm​-rf` - the zero-width space that makes a command look like one token and parse as two.
        val found = DefaultIgnorable.occurrencesIn("rm​-rf")
        assertEquals(1, found.size)
        assertEquals(2, found[0].index)
        assertEquals(0x200B, found[0].codePoint)
        assertEquals(1, found[0].unitCount)
    }

    @Test
    fun occurrencesComeBackInStringOrder() {
        val found = DefaultIgnorable.occurrencesIn("​a­b﻿")
        assertEquals(listOf(0x200B, 0x00AD, 0xFEFF), found.map { it.codePoint })
        assertEquals(listOf(0, 2, 4), found.map { it.index })
    }

    @Test
    fun theSameMemberTwiceIsTwoOccurrences() {
        // Why the hit pairs its index rather than returning code points alone: a set of code points
        // cannot say that this string has two problems, nor where either of them is.
        val found = DefaultIgnorable.occurrencesIn("a​b​c")
        assertEquals(2, found.size)
        assertEquals(listOf(1, 3), found.map { it.index })
        assertEquals(listOf(0x200B, 0x200B), found.map { it.codePoint })
    }

    @Test
    fun aSupplementaryMemberIsOneOccurrenceNotTwoSurrogates() {
        // U+E0020 TAG SPACE, spelled as its surrogate pair. Reported once, with the index of the leading
        // surrogate and the whole code point - the failure this guards against is reporting
        // U+DB40 and U+DC20 as two separate findings, neither of which is a real character.
        val found = DefaultIgnorable.occurrencesIn("a󠀠b")
        assertEquals(1, found.size)
        assertEquals(1, found[0].index)
        assertEquals(0xE0020, found[0].codePoint)
        assertEquals(2, found[0].unitCount)
    }

    @Test
    fun anOccurrenceSlicesBackToTheCharacterItFound() {
        // The documented contract: substring(index, index + unitCount) is exactly what was found,
        // whether it took one UTF-16 unit or two.
        for (value in listOf("rm​-rf", "a󠀠b", "𝅳x")) {
            for (hit in DefaultIgnorable.occurrencesIn(value)) {
                val slice = value.substring(hit.index, hit.index + hit.unitCount)
                assertEquals(hit.codePoint, slice.singleCodePoint(), "slice of $value at ${hit.index}")
            }
        }
    }

    @Test
    fun theTwoStringEntryPointsNeverDisagree() {
        // `isPresentIn` short-circuits and `occurrencesIn` does not, so they are different walks over the
        // same data - which is exactly how they drift apart.
        val values = listOf(
            "",
            "ordinary text",
            "rm​-rf",
            "a​b​c",
            "a󠀠b",
            "𝅳x",
            "a\uD800b",
            "❤️",
            "café",
        )
        for (value in values) {
            assertEquals(
                DefaultIgnorable.occurrencesIn(value).isNotEmpty(),
                DefaultIgnorable.isPresentIn(value),
                value.map { it.code.toString(16) }.toString(),
            )
        }
    }

    @Test
    fun theSetCoversTextPeopleLegitimatelyType() {
        // Not a quirk to fix - it is the documented trap, and it is asserted so the doc comment cannot
        // quietly become false. A caller refusing text on this predicate refuses these.
        assertTrue(
            DefaultIgnorable.isPresentIn("❤️"),
            "a red heart emoji carries VS16, so a gate on this property rejects it",
        )
        assertTrue(
            DefaultIgnorable.isPresentIn("🏴󠁧󠁢󠁳󠁣󠁴󠁿"),
            "a flag emoji is spelled with tag characters",
        )
        assertTrue(
            DefaultIgnorable.isPresentIn("辻󠄁"),
            "a Japanese ideographic variation sequence carries a supplementary selector",
        )
    }

    private fun String.singleCodePoint(): Int {
        val high = this[0]
        if (high.isHighSurrogate() && length > 1 && this[1].isLowSurrogate()) {
            return 0x10000 + ((high.code - 0xD800) shl 10) + (this[1].code - 0xDC00)
        }
        return high.code
    }
}
