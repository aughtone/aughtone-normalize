package io.github.aughtone.normalize.unicode

/**
 * One text rule, and where it runs.
 *
 * @property rank The rule's group: rules sharing a rank are alternatives, and two of them in one policy
 * contradict. For the rules published up to `0.0.7` it is also their place in the order, times ten.
 * @property order The rule's place in the application order. **Frozen**: two callers enabling the same
 * rules must produce the same bytes whatever order they wrote them in, and a stored id lists its rules in
 * this order. The space and case rules have a second place, which they take in a policy holding a rule
 * that would undo them - see [placeSpaceRulesLate] and [placeCaseLate].
 * @property link The rule's name in a policy id.
 * @property unicodeOnly True for a rule that has no ASCII meaning and needs a Unicode release.
 * @property characterSet True for a rule whose behaviour depends on the character set it runs in;
 * false for one, like `empty.refused`, that means the same thing in either.
 */
internal enum class TextRule(
    val rank: Int,
    val link: String,
    val unicodeOnly: Boolean,
    val characterSet: Boolean,
    val order: Int = rank * 10,
) {
    StripControl(0, "control.removed", unicodeOnly = false, characterSet = true),
    Trim(1, "space.trimmed", unicodeOnly = false, characterSet = true),
    CollapseSpace(2, "space.collapsed", unicodeOnly = false, characterSet = true),
    RemoveSpace(2, "space.removed", unicodeOnly = false, characterSet = true),
    Lowercase(3, "case.lower", unicodeOnly = false, characterSet = true),
    Uppercase(3, "case.upper", unicodeOnly = false, characterSet = true),
    Casefold(3, "case.folded", unicodeOnly = true, characterSet = true),
    Nfc(4, "nfc", unicodeOnly = true, characterSet = true),
    Nfd(4, "nfd", unicodeOnly = true, characterSet = true),
    Nfkc(4, "nfkc", unicodeOnly = true, characterSet = true),
    Nfkd(4, "nfkd", unicodeOnly = true, characterSet = true),
    NfkcCasefold(4, "nfkc.casefold", unicodeOnly = true, characterSet = true),
    RemoveMarks(5, "mark.removed", unicodeOnly = true, characterSet = true),
    RemoveDiacritics(5, "diacritic.removed", unicodeOnly = true, characterSet = true),
    RemoveKanaVoicing(8, "kana.unvoiced", unicodeOnly = true, characterSet = true, order = 51),
    FoldDashes(9, "dash.folded", unicodeOnly = true, characterSet = true, order = 52),
    FoldDigits(10, "digit.folded", unicodeOnly = true, characterSet = true, order = 53),
    FoldLetters(11, "letter.folded", unicodeOnly = true, characterSet = true, order = 44),
    KeepAlnum(6, "alnum.only", unicodeOnly = false, characterSet = true),
    KeepAlnumSpaced(6, "alnum.only.spaced", unicodeOnly = false, characterSet = true),
    NonEmpty(7, "empty.refused", unicodeOnly = false, characterSet = false),
    ;

    /** True for the case rules: lowercase, uppercase and case folding. */
    val isCaseRule: Boolean get() = this == Lowercase || this == Uppercase || this == Casefold

    /**
     * True for the compatibility forms, which can produce characters a case rule would change: `\u3392`
     * SQUARE MHZ becomes `MHz`, so a case rule run before NFKC does not hold for its result.
     */
    val isCompatibilityForm: Boolean get() = this == Nfkc || this == Nfkd

    /** True for the rules that act on whitespace: trimming it, collapsing it and removing it. */
    val isSpaceRule: Boolean get() = this == Trim || this == CollapseSpace || this == RemoveSpace

    /**
     * True for a rule that can create whitespace or bring two runs of it together, so that a space rule
     * which ran before it no longer holds afterwards. Compatibility forms map characters such as U+00A8
     * DIAERESIS to a space and a combining mark, and removing marks or default-ignorables can leave the
     * spaces either side of them adjacent. The canonical forms and the case rules never do either.
     */
    val movesWhitespace: Boolean
        get() = this == Nfkc || this == Nfkd || this == NfkcCasefold || this == RemoveMarks || this == RemoveDiacritics ||
            this == RemoveKanaVoicing

    /**
     * True for a rule published in `0.0.7` or earlier. Only a policy made entirely of these can have a
     * stored id in the order that release used - see `TextPolicy.parse`.
     */
    val existedIn007: Boolean
        get() = this != NfkcCasefold && this != RemoveDiacritics && this != RemoveKanaVoicing && this != FoldDashes &&
            this != FoldDigits && this != FoldLetters

    /**
     * Where this rule runs: its [rank], except that a space rule in a policy where [placeSpaceRulesLate]
     * holds runs at [LATE_SPACE_RANK], after the forms and mark removal and before the keep-set rules.
     * Scaled by ten so the late place fits between two frozen ranks without renumbering either: the space
     * rules land at 55 and 56, after `mark.removed` at 50 and before the keep-set rules at 60, leaving room
     * for later rules that also belong between the two.
     */
    fun position(spacesLate: Boolean, caseLate: Boolean = false): Int = when {
        spacesLate && isSpaceRule -> LATE_SPACE_RANK * 10 + 5 + (rank - Trim.rank)
        caseLate && isCaseRule -> LATE_CASE_POSITION
        else -> order
    }

    companion object {
        /**
         * The rank the space rules take when they run late: just after `mark.removed` (5), before the
         * keep-set rules (6). Trim then collapse-or-remove, as early.
         */
        const val LATE_SPACE_RANK = 5

        /**
         * Where a case rule runs when it runs late: after the form (40) and `letter.folded` (44), before
         * `mark.removed` and `diacritic.removed` (50). See [placeCaseLate].
         */
        const val LATE_CASE_POSITION = 45

        /**
         * Whether a policy holding [rules] runs its case rule after the normalization form: it has a case
         * rule and a compatibility form or `letter.folded`. Run first, the case rule would not hold for the
         * result - NFKC turns `\u3392` into `MHz` after the folding has already happened, and `\u00DF`, which
         * has no simple uppercase, folds to `ss`. The canonical forms never produce a character a case rule
         * would change, so with them the case rule stays first and the id is unchanged.
         *
         * The late case rule runs after `letter.folded` and before `diacritic.removed` and `mark.removed`,
         * because full case folding can itself produce a combining mark: `\u0130` folds to `i` and U+0307.
         */
        fun placeCaseLate(rules: Collection<TextRule>): Boolean =
            rules.any { it.isCaseRule } && (rules.any { it.isCompatibilityForm } || FoldLetters in rules)

        /**
         * True for a rule that, run after the normalization form, can leave text that is no longer in
         * that form, so the form runs again after it: a case rule (folding can produce sequences that
         * compose), `letter.folded` (a letter it replaces can compose with a mark after it), and every rule
         * that deletes characters - `mark.removed`, `diacritic.removed`, `kana.unvoiced`, `space.removed`
         * and the keep-set rules - because what was either side of a deleted character can compose, as Hangul jamo
         * do, or arrive out of canonical order, as two combining marks separated by a soft hyphen do.
         */
        fun disturbsForm(rule: TextRule): Boolean =
            rule.isCaseRule || rule == RemoveMarks || rule == RemoveSpace || rule == KeepAlnum || rule == KeepAlnumSpaced ||
                rule == RemoveDiacritics || rule == RemoveKanaVoicing || rule == FoldLetters

        /** The rule an id link names, ignoring any `.ascii` marker, or `null` if none does. */
        fun ofLink(link: String): TextRule? = entries.firstOrNull { it.link == link }

        /**
         * Whether a policy holding [rules] runs its space rules late: it has a space rule, and a rule that
         * can create or expose whitespace after it. Run early there, a space rule would not hold for the
         * result - `space.trimmed:nfkc` would turn `\u00A8b` into ` \u0308b`, with a leading space - and
         * normalizing the result again would change it. Late, the policy is idempotent. Where no such rule
         * is present the two places produce the same bytes, so the space rules stay early and the id is
         * what it always was.
         */
        fun placeSpaceRulesLate(rules: Collection<TextRule>): Boolean =
            rules.any { it.isSpaceRule } && rules.any { it.movesWhitespace }
    }
}

/**
 * A rule as configured in a policy: the rule, and whether it runs over ASCII only.
 *
 * [ascii] is meaningless for a rule with no character set, and is always false for one.
 */
internal data class ConfiguredRule(val rule: TextRule, val ascii: Boolean) {

    /**
     * Apply this rule to [value]. ASCII rules touch only ASCII code points; Unicode rules read the frozen
     * tables in [TextData].
     */
    fun apply(value: String): String = when (rule) {
        TextRule.StripControl -> filter(value) { !(isControl(it) && !isSpace(it)) }
        TextRule.Trim -> trim(value)
        TextRule.CollapseSpace -> collapse(value)
        TextRule.RemoveSpace -> filter(value) { !isSpace(it) }
        TextRule.Lowercase -> map(value) { if (ascii) asciiLower(it) else TextData.lowercase(it) }
        TextRule.Uppercase -> map(value) { if (ascii) asciiUpper(it) else TextData.uppercase(it) }
        TextRule.Casefold -> map(value) { TextData.caseFold(it) }
        TextRule.Nfc -> Normalization.compose(value, compatibility = false)
        TextRule.Nfd -> Normalization.decompose(value, compatibility = false)
        TextRule.Nfkc -> Normalization.compose(value, compatibility = true)
        TextRule.Nfkd -> Normalization.decompose(value, compatibility = true)
        // UAX #44 defines the string form as each code point's mapping followed by NFC: the per-character
        // mappings are each in NFKC already, but two of them side by side may still compose or reorder.
        TextRule.NfkcCasefold -> Normalization.compose(map(value) { TextData.nfkcCasefold(it) }, compatibility = false)
        TextRule.RemoveMarks -> filter(value) { !TextData.isMark(it) }
        TextRule.KeepAlnum -> keepAlnum(value, spaceTheRest = false)
        TextRule.KeepAlnumSpaced -> keepAlnum(value, spaceTheRest = true)
        TextRule.RemoveDiacritics -> Normalization.compose(
            filter(Normalization.decompose(value, compatibility = false)) { !SearchData.isDiacritic(it) || it in SearchData.KANA_VOICING },
            compatibility = false,
        )
        TextRule.RemoveKanaVoicing -> Normalization.compose(
            filter(Normalization.decompose(value, compatibility = false)) { it !in SearchData.KANA_VOICING },
            compatibility = false,
        )
        TextRule.FoldDashes -> map(value) { if (SearchData.isDash(it)) HYPHEN_MINUS else null }
        TextRule.FoldDigits -> map(value) { codePoint -> SearchData.decimalDigit(codePoint)?.let { intArrayOf(DIGIT_ZERO + it) } }
        // On the canonical decomposition, so a letter inside a precomposed character is folded too:
        // `\u01FF` is `\u00F8` and an acute, and becomes `o` and the acute, which compose to `\u00F3`.
        TextRule.FoldLetters -> Normalization.compose(map(Normalization.decompose(value, compatibility = false)) { SearchData.letterFold(it) }, compatibility = false)
        TextRule.NonEmpty -> value.also { if (it.isEmpty()) throw TextNormalizationError.Empty() }
    }

    /**
     * Keep the letters, decimal digits and combining marks; drop everything else, or stand a single
     * space where a run of it was.
     *
     * The run collapsing is part of this rule rather than left to `space.collapsed`, which has already
     * run by now: substituting per character would turn `Hello, World!!!` into `hello  world   ` with
     * nothing left to tidy it. A leading or trailing run therefore produces nothing at all, which is
     * the same reason - the trim rule is behind us too.
     *
     * Some code points are **deleted even by the spacing variant**, and never stand for a run, because
     * substituting a space for them would invent a word boundary nobody typed. Over Unicode those are
     * the format characters and the unassigned code points: a zero-width joiner sits inside a word by
     * design, and a noncharacter is not a separator, it is nothing. Over ASCII they are every non-ASCII
     * code point, for the same reason one step further out - `ø` in `Jørn` is a letter in the middle of
     * a word, and an ASCII rule that spaced it would break the word in two. An ASCII rule reads no
     * frozen table, so it cannot tell a non-ASCII separator from a non-ASCII letter; deleting is the
     * choice that invents nothing, and a caller who needs `\u00A0` to read as a boundary wants the
     * Unicode variant.
     */
    private fun keepAlnum(value: String, spaceTheRest: Boolean): String {
        val out = ArrayList<Int>(value.length)
        var pendingSpace = false
        for (codePoint in value.toCodePointList()) {
            if (isKept(codePoint)) {
                if (pendingSpace && out.isNotEmpty()) out += SPACE
                pendingSpace = false
                out += codePoint
                continue
            }
            if (!spaceTheRest) continue
            if (if (ascii) codePoint > ASCII_MAX else TextData.isFormatOrUnassigned(codePoint)) continue
            pendingSpace = true
        }
        return out.toStringFromCodePoints()
    }

    /**
     * What the keep-set rules keep: `A`-`Z`, `a`-`z` and `0`-`9`, or General_Category `L*`, `Nd` and `M*`.
     *
     * **The ASCII variant keeps ASCII and drops everything else, including every non-ASCII letter.**
     * `.ascii` means the rule's character set is ASCII, as it does on every other rule - but a rule that
     * *keeps* its set and one that *removes* its set behave very differently when it is narrowed, and
     * this is the one where it matters: `Jørn` becomes `Jrn`, not `Jorn`. `ø` has no canonical
     * decomposition, so there is no base letter to fold it to and nothing for `mark.removed` to strip.
     * Dropping it is what an ASCII keep-set does; mapping it to `o` would be transliteration, which is
     * editorial, language-specific and not something a frozen policy can promise. Keep the Unicode
     * variant unless every caller of the result is genuinely ASCII-only.
     *
     * Case is not this rule's business: `A`-`Z` survives it, and a policy that wants one case enables a
     * case rule, which runs first.
     */
    private fun isKept(codePoint: Int): Boolean =
        if (ascii) {
            codePoint in 'a'.code..'z'.code || codePoint in 'A'.code..'Z'.code || codePoint in '0'.code..'9'.code
        } else {
            TextData.isLetterDigitOrMark(codePoint)
        }

    /** The six ASCII whitespace characters, or the White_Space property. */
    private fun isSpace(codePoint: Int): Boolean =
        if (ascii) codePoint == 0x20 || codePoint in 0x09..0x0D else TextData.isWhiteSpace(codePoint)

    /** C0 controls and DEL, or General_Category Cc. */
    private fun isControl(codePoint: Int): Boolean =
        if (ascii) codePoint < 0x20 || codePoint == 0x7F else TextData.isControl(codePoint)

    private fun trim(value: String): String {
        val codePoints = value.toCodePointList()
        var start = 0
        var end = codePoints.size
        while (start < end && isSpace(codePoints[start])) start++
        while (end > start && isSpace(codePoints[end - 1])) end--
        return codePoints.subList(start, end).toStringFromCodePoints()
    }

    private fun collapse(value: String): String {
        val out = ArrayList<Int>(value.length)
        var inRun = false
        for (codePoint in value.toCodePointList()) {
            if (isSpace(codePoint)) {
                if (!inRun) out += SPACE
                inRun = true
            } else {
                out += codePoint
                inRun = false
            }
        }
        return out.toStringFromCodePoints()
    }

    private inline fun filter(value: String, keep: (Int) -> Boolean): String =
        value.toCodePointList().filter(keep).toStringFromCodePoints()

    private inline fun map(value: String, mapping: (Int) -> IntArray?): String {
        val out = ArrayList<Int>(value.length)
        for (codePoint in value.toCodePointList()) {
            val mapped = mapping(codePoint)
            if (mapped == null) out += codePoint else for (each in mapped) out += each
        }
        return out.toStringFromCodePoints()
    }

    private fun asciiLower(codePoint: Int): IntArray? =
        if (codePoint in 'A'.code..'Z'.code) intArrayOf(codePoint + CASE_OFFSET) else null

    private fun asciiUpper(codePoint: Int): IntArray? =
        if (codePoint in 'a'.code..'z'.code) intArrayOf(codePoint - CASE_OFFSET) else null

    private companion object {
        val HYPHEN_MINUS = intArrayOf(0x2D)
        const val DIGIT_ZERO = 0x30
        const val SPACE = 0x20
        const val CASE_OFFSET = 0x20
        const val ASCII_MAX = 0x7F
    }
}

/** The string's code points, in order. Surrogates are already known to be paired when this runs. */
internal fun String.toCodePointList(): List<Int> {
    val out = ArrayList<Int>(length)
    var index = 0
    while (index < length) {
        val codePoint = codePointAtIndex(index)
        out += codePoint
        index += codePoint.charCount()
    }
    return out
}
