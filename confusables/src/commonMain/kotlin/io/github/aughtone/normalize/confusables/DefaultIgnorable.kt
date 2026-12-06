package io.github.aughtone.normalize.confusables

import io.github.aughtone.normalize.common.InternalNormalizeApi
import io.github.aughtone.normalize.confusables.generated.ConfusableTables
import io.github.aughtone.normalize.unicode.RangeTable

/**
 * The Unicode `Default_Ignorable_Code_Point` property, from the release this library pinned.
 *
 * This is a **query, not a rule**. Nothing here normalizes, strips or refuses, and nothing here mints a
 * policy id - it answers a question about text and leaves the judgement to you. The suite's normalizers
 * all produce frozen bytes under an identity; this does not, which is why it has no [ConfusablePolicy]
 * and nothing to resolve.
 *
 * ## This set is wider than "invisible characters"
 *
 * **Read this before refusing text on it.** The property is 27 ranges, and three of them carry text that
 * people legitimately type:
 *
 * - `FE00..FE0F` - variation selectors, `U+FE0F` VS16 among them, which appears in most emoji
 *   presentation sequences, so `U+2764 U+FE0F` (a red heart) holds a member.
 * - `E0020..E007F` - tag characters, which are how emoji flag sequences are spelled.
 * - `E0100..E01EF` - variation selectors supplement, which Japanese ideographic variation sequences use.
 *
 * It also covers the Mongolian free variation selectors (`180B..180F`), the Hangul fillers, and the
 * musical format controls. `U+200D` ZERO WIDTH JOINER is a member too, and it is what holds a
 * multi-person emoji together.
 *
 * So a gate that refuses any text containing a member **rejects ordinary emoji and some ordinary
 * Japanese**. If what you mean is "no zero-width spaces and no bidi controls", that is a narrower set
 * than this one, and composing it is your business - this reports what Unicode says, accurately, and
 * tells you what that actually covers.
 *
 * ## The answer moves with the library
 *
 * [UNICODE_VERSION] is the release these answers come from, read from the table itself rather than
 * restated here. **It is not frozen across releases.** A later version of this library carries a later
 * Unicode release, the property gains code points, and the same call starts answering `true` for one it
 * used to answer `false` for. That is deliberate: a caller upgrading the library wants the current
 * answer without editing call sites.
 *
 * This is the opposite of how the normalization policies work, and the difference matters. A policy like
 * `skeleton.u17` names its release so its bytes never move; a query is expected to track the data. If you
 * need an answer that is stable across library upgrades, record [UNICODE_VERSION] beside whatever you
 * derived, and compare it - do not assume this call is a constant.
 */
@OptIn(InternalNormalizeApi::class)
object DefaultIgnorable {

    /**
     * The Unicode release these answers come from, taken from the pinned table.
     *
     * Record it beside anything you store, because the answers track this value rather than staying
     * fixed - see the note on the class.
     */
    const val UNICODE_VERSION: String = ConfusableTables.UNICODE_VERSION

    private val table: RangeTable by lazy(LazyThreadSafetyMode.PUBLICATION) {
        RangeTable.decode(ConfusableTables.defaultIgnorable)
    }

    /**
     * Whether [codePoint] has `Default_Ignorable_Code_Point`.
     *
     * Takes a code point, not a `Char`, so a supplementary character is one argument rather than a
     * surrogate pair the caller has to assemble - the tag characters at `E0020..E007F` are all
     * supplementary, and half of one is not a member of anything.
     *
     * Declared as an operator, so both spellings work and mean the same thing:
     *
     * ```
     * if (codePoint in DefaultIgnorable) { ... }
     * if (DefaultIgnorable.contains(codePoint)) { ... }
     * ```
     *
     * A lone surrogate, or any value that is not a code point, is simply not a member; this answers
     * `false` rather than refusing.
     */
    operator fun contains(codePoint: Int): Boolean = table.valueAt(codePoint) != null

    /**
     * Whether [value] holds any member, stopping at the first one.
     *
     * Use this on the hot path. It allocates nothing and returns as soon as it finds a member, so clean
     * text - which is almost all text - costs one pass and no garbage. Reach for [occurrencesIn] only
     * when the answer is `true` and you need to say what and where.
     *
     * ```
     * if (DefaultIgnorable.isPresentIn(input)) refuse(DefaultIgnorable.occurrencesIn(input))
     * ```
     *
     * An empty string holds nothing, so this is `false`.
     */
    fun isPresentIn(value: String): Boolean {
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            if (codePoint in this) return true
            index += codePoint.unitCount()
        }
        return false
    }

    /**
     * Every member in [value], in the order they appear, each paired with where it sits.
     *
     * Each hit is one [DefaultIgnorableOccurrence] carrying both the code point and its UTF-16 index,
     * because reporting a fault needs both and deriving either from the other is work the caller should
     * not repeat: the code point alone cannot say where - the same one often occurs twice - and the index
     * alone makes every caller decode the surrogate pair again. Pairing them in one value also removes
     * the chance of two parallel lists drifting out of step at exactly the moment something is being
     * refused.
     *
     * A supplementary member is reported **once**, with the index of its leading surrogate and its full
     * code point - never twice, and never as two surrogate halves. So `value.substring(index, index +
     * occurrence.unitCount)` is exactly the character found.
     *
     * ```
     * for (hit in DefaultIgnorable.occurrencesIn(input)) {
     *     val name = "U+" + hit.codePoint.toString(16).uppercase().padStart(4, '0')
     *     report("$name at index ${hit.index}")
     * }
     * ```
     *
     * Returns an empty list for clean text, allocated once. If all you need is whether the text is clean,
     * [isPresentIn] answers that without allocating at all.
     *
     * **An occurrence localises content.** The index says where in the input something sits, so logging
     * one next to a value that is sensitive narrows that value for whoever reads the log. If your path is
     * deliberately value-blind, use [isPresentIn] or [contains] and do not carry the index outward.
     */
    fun occurrencesIn(value: String): List<DefaultIgnorableOccurrence> {
        var found: MutableList<DefaultIgnorableOccurrence>? = null
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            if (codePoint in this) {
                val list = found ?: ArrayList<DefaultIgnorableOccurrence>(4).also { found = it }
                list += DefaultIgnorableOccurrence(index = index, codePoint = codePoint)
            }
            index += codePoint.unitCount()
        }
        return found ?: emptyList()
    }

    /** The code point at [index], reading a surrogate pair as one character. */
    private fun String.codePointAt(index: Int): Int {
        val high = this[index]
        if (high.isHighSurrogate() && index + 1 < length) {
            val low = this[index + 1]
            if (low.isLowSurrogate()) return 0x10000 + ((high.code - 0xD800) shl 10) + (low.code - 0xDC00)
        }
        return high.code
    }

    private fun Int.unitCount(): Int = if (this >= 0x10000) 2 else 1
}

/**
 * One `Default_Ignorable_Code_Point` found in a string: what it was, and where.
 *
 * @property index the UTF-16 index where the character starts. For a supplementary character this is the
 *   index of its leading surrogate, so `value.substring(index, index + unitCount)` is the character.
 * @property codePoint the full code point, never half a surrogate pair. Unicode names it as `U+` followed by
 *   at least four uppercase hex digits - `U+200B`, `U+E0020`.
 */
data class DefaultIgnorableOccurrence(val index: Int, val codePoint: Int) {

    /** How many UTF-16 units the character occupies: 2 for a supplementary character, otherwise 1. */
    val unitCount: Int get() = if (codePoint >= 0x10000) 2 else 1
}
