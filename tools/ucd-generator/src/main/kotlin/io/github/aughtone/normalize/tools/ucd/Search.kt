package io.github.aughtone.normalize.tools.ucd

/**
 * The data behind the search-folding text rules - see ADR-0006 and RAD-0002. Every table here is derived
 * from Unicode-published data the repository already pins, and nothing is hand-written:
 *
 * - `diacritics`: the `Diacritic` property, from `PropList.txt`.
 * - `dashes`: `Dash` from `PropList.txt` and General_Category `Pd`, less U+2053 SWUNG DASH, which is a
 *   tilde-like mark rather than a hyphen.
 * - `decimal-digits`: every Numeric_Type=Decimal character and its value, from `UnicodeData.txt`.
 * - `letter-folds`: each letter with no decomposition that the Default Unicode Collation Element Table
 *   treats as a sequence of other letters at primary strength - `ø` as `o`, `æ` as `a e` - mapped to them,
 *   provided every one is in the same script as the letter.
 */
class Search(private val ucd: UcdSource, private val data: UnicodeData) {

    fun diacritics(): List<RangeEntry> = ucd.readListedProperty("Diacritic")

    fun dashes(): Set<Int> {
        val dash = ucd.readListedProperty("Dash").flatMap { it.first..it.last }
        val pd = data.categories.filter { it.value == "Pd" }.flatMap { it.first..it.last }
        return (dash + pd).toSortedSet() - SWUNG_DASH
    }

    fun decimalDigits(): Map<Int, Int> = data.decimalDigits

    /**
     * Each letter's fold under the DUCET at primary strength.
     *
     * - **Which letters:** General_Category `L*` with no decomposition at all. Anything with a decomposition
     *   is already handled by normalization and `diacritic.removed`, and a letter whose only collation
     *   element is its own is a letter in its own right - `þ`, `ı`, `ŋ` - and is left alone.
     * - **What it maps to:** for each non-ignorable collation element, the letter that is that primary weight
     *   alone, with the plain lowercase tertiary weight, or the uppercase one for an uppercase letter, so a
     *   fold never changes case: `Ø` becomes `O`, `ø` becomes `o`. The lowest code point wins a tie. A
     *   variable element marks punctuation, which is never a letter's fold.
     * - **Same script only:** the DUCET gives katakana the primary weights of hiragana, and folding one
     *   script into another is far beyond what a search key should do silently. A fold whose letters are not
     *   all in the source letter's script is dropped.
     */
    fun letterFolds(scripts: List<RangeEntry>): Map<Int, List<Int>> {
        val elements = ucd.readCollationElements()
        val scriptOf = HashMap<Int, String>()
        for (entry in scripts) for (codePoint in entry.first..entry.last) scriptOf[codePoint] = entry.value
        val categoryOf = HashMap<Int, String>()
        for (entry in data.categories) for (codePoint in entry.first..entry.last) categoryOf[codePoint] = entry.value
        val decomposed = data.canonicalDecompositions.keys + data.compatibilityDecompositions.keys

        val representative = HashMap<Pair<Int, Int>, Int>()
        for ((codePoint, sequence) in elements.toSortedMap()) {
            val only = sequence.singleOrNull() ?: continue
            if (only.variable || only.primary == 0 || only.secondary != PLAIN_SECONDARY) continue
            representative.putIfAbsent(only.primary to only.tertiary, codePoint)
        }

        val folds = java.util.TreeMap<Int, List<Int>>()
        for ((codePoint, sequence) in elements) {
            val category = categoryOf[codePoint] ?: continue
            if (!category.startsWith("L") || codePoint in decomposed) continue
            val weighted = sequence.filter { it.primary != 0 }
            if (weighted.isEmpty() || weighted.any { it.variable }) continue
            val tertiary = if (category == "Lu") UPPER_TERTIARY else LOWER_TERTIARY
            val target = weighted.mapNotNull { element ->
                representative[element.primary to tertiary] ?: representative[element.primary to element.tertiary]
            }
            if (target.size != weighted.size || target == listOf(codePoint)) continue
            if (target.any { scriptOf[it] != scriptOf[codePoint] }) continue
            folds[codePoint] = target
        }
        require(folds.isNotEmpty()) { "no letter folds derived: wrong collation table?" }
        return folds
    }

    private companion object {
        const val SWUNG_DASH = 0x2053
        const val PLAIN_SECONDARY = 0x20
        const val LOWER_TERTIARY = 0x02
        const val UPPER_TERTIARY = 0x08
    }
}
