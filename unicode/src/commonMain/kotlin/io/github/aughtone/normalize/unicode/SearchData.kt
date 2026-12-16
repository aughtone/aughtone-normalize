package io.github.aughtone.normalize.unicode

import io.github.aughtone.normalize.common.InternalNormalizeApi
import io.github.aughtone.normalize.unicode.generated.SearchTables

/**
 * The frozen data behind the search-folding rules, decoded lazily from [SearchTables]. Everything in it is
 * derived from pinned Unicode data: the `Diacritic` property, the dashes, the decimal digits, and the
 * letter folds the Default Unicode Collation Element Table implies. See ADR-0006.
 */
@OptIn(InternalNormalizeApi::class)
internal object SearchData {

    /** The Unicode release this data was frozen from. */
    const val VERSION: String = SearchTables.UNICODE_VERSION

    /**
     * The kana voicing marks: the combining dakuten and handakuten, their spacing forms and their halfwidth
     * forms. All of them have the `Diacritic` property. `diacritic.removed` keeps them, because `ga` and
     * `ka` are different words, and `kana.unvoiced` is the rule that removes them.
     */
    val KANA_VOICING: Set<Int> = setOf(0x3099, 0x309A, 0x309B, 0x309C, 0xFF9E, 0xFF9F)

    private val diacritics: RangeTable by lazy(LazyThreadSafetyMode.PUBLICATION) { RangeTable.decode(SearchTables.diacritics) }

    private val dashes: Set<Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        SearchTables.dashes.split(';').filter { it.isNotEmpty() }.mapTo(HashSet()) { it.toInt(16) }
    }

    private val decimalDigits: Map<Int, Int> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        SearchTables.decimalDigits.split(';').filter { it.isNotEmpty() }.associate { entry ->
            val split = entry.indexOf(':')
            entry.substring(0, split).toInt(16) to entry.substring(split + 1).toInt()
        }
    }

    private val letterFolds: Map<Int, IntArray> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        SearchTables.letterFolds.split(';').filter { it.isNotEmpty() }.associate { entry ->
            val split = entry.indexOf('>')
            val mapping = entry.substring(split + 1).split(' ')
            entry.substring(0, split).toInt(16) to IntArray(mapping.size) { mapping[it].toInt(16) }
        }
    }

    /** True if [codePoint] has the `Diacritic` property. */
    fun isDiacritic(codePoint: Int): Boolean = diacritics.valueAt(codePoint) != null

    /** True if [codePoint] is a dash: `Dash` or General_Category `Pd`, other than U+2053 SWUNG DASH. */
    fun isDash(codePoint: Int): Boolean = codePoint in dashes

    /** The value of [codePoint] if it is a decimal digit (Numeric_Type=Decimal), or `null`. */
    fun decimalDigit(codePoint: Int): Int? = decimalDigits[codePoint]

    /** The letters [codePoint] folds to, or `null` if it is not folded. */
    fun letterFold(codePoint: Int): IntArray? = letterFolds[codePoint]
}
