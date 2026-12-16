package io.github.aughtone.normalize.unicode

import io.github.aughtone.normalize.common.InternalNormalizeApi
import io.github.aughtone.normalize.unicode.generated.NormalizationConformanceData
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [UnicodeProperties.composeWith], the opt-in entry point a library building its own fold uses.
 *
 * Its documentation promises that NFD mappings with nothing vetoed give NFC. That is checked against the
 * whole of `NormalizationTest.txt`, which is the strongest statement available that the decomposition,
 * ordering and composition it runs are this library's NFC and not a second copy of them.
 */
@OptIn(InternalNormalizeApi::class)
class ComposeWithTest {

    private fun nfdOf(codePoint: Int): IntArray? {
        val single = listOf(codePoint).toStringFromCodePoints()
        val decomposed = TextPolicy.NfdU17.apply(single)
        return if (decomposed == single) null else decomposed.toCodePointList().toIntArray()
    }

    @Test
    fun nfdMappingsWithNothingVetoedAreNfc() {
        val cases = NormalizationConformanceData.cases.split(';')
        for ((index, record) in cases.withIndex()) {
            val columns = record.split('|').map { column -> column.split(' ').map { it.toInt(16) }.toStringFromCodePoints() }
            assertEquals(columns[1], UnicodeProperties.composeWith(columns[0], ::nfdOf) { true }, "case $index")
        }
    }

    @Test
    fun aVetoedCompositeStaysDecomposed() {
        val eAcute = 0xE9
        assertEquals("e\u0301", UnicodeProperties.composeWith("\u00E9", ::nfdOf) { it != eAcute })
        assertEquals("\u00E9", UnicodeProperties.composeWith("e\u0301", ::nfdOf) { true })
    }

    @Test
    fun suppliedMappingsReplaceAndRemove() {
        // A caller's own data: fold the acute away and map a fullwidth A to a. Every mapping has to be the
        // full decomposition under that data, so the precomposed e-acute maps straight to e: composeWith
        // does not decompose an answer again, which is what lets it run with one lookup per code point.
        val mappings = mapOf(0x301 to IntArray(0), 0xE9 to intArrayOf(0x65), 0xFF21 to intArrayOf(0x61))
        fun decomposition(codePoint: Int): IntArray? = mappings[codePoint] ?: nfdOf(codePoint)
        assertEquals("ae", UnicodeProperties.composeWith("\uFF21\u00E9", ::decomposition) { it != 0xE9 })
    }

    @Test
    fun hangulIsArithmeticAndNeverVetoed() {
        assertEquals("\uAC00", UnicodeProperties.composeWith("\u1100\u1161", { null }) { false })
    }
}
