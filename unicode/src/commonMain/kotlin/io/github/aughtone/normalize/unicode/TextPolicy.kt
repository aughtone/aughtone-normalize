package io.github.aughtone.normalize.unicode

import io.github.aughtone.normalize.common.LinkKind
import io.github.aughtone.normalize.common.NormalizationStep
import io.github.aughtone.normalize.common.Policy
import io.github.aughtone.normalize.common.PolicyId
import io.github.aughtone.normalize.common.PolicyIdentityError
import io.github.aughtone.normalize.common.PolicyLink
import io.github.aughtone.normalize.common.StepPhase
import io.github.aughtone.types.outcome.Outcome
import io.github.aughtone.types.outcome.runOutcome

/**
 * A text normalization policy, configured by the caller and frozen by its identity.
 *
 * Build one by naming the rules you want and the character set each runs over:
 *
 * ```
 * TextPolicy { ascii { trim(); lowercase() } }                               // text:space.trimmed:case.lower
 *
 * TextPolicy(UnicodeRelease.U17) { unicode { trim(); casefold(); nfc() } }  // text.u17:space.trimmed:case.folded:nfc
 *
 * TextPolicy(UnicodeRelease.U17) {                                           // text.u17:space.trimmed:case.lower.ascii:empty.refused
 *     unicode { trim() }
 *     ascii { lowercase() }
 *     nonEmpty()
 * }
 * ```
 *
 * ## Blocks choose the character set, never the order
 *
 * Rules always run in one fixed order - strip control characters, trim, collapse or remove spaces, case,
 * normalization form, remove combining marks, keep only letters and digits, then the non-empty check -
 * however they were written. Two callers enabling the same rules therefore always produce the same bytes.
 * The last two are placed where they are so the three together actually fold: decompose, then drop the
 * marks the decomposition exposed, then filter what is left. Writing them in a different order is allowed, and it
 * is reported through [warnings] because code that reads as one order and runs as another is confusing.
 * [id] always lists the rules in the order they actually run.
 *
 * ## Rules move, and the form runs again, when something after them would undo them
 *
 * In a policy that also holds `nfkc`, `nfkd`, `nfkcCasefold` or `removeMarks`, the space rules run after
 * those, just before the keep-set rules: `text.u17:nfkc:space.trimmed:space.collapsed`. Those rules can
 * create whitespace - NFKC turns U+00A8 DIAERESIS into a space and a combining mark - or leave two spaces
 * adjacent by removing what stood between them, so a space rule run first would not hold for the result,
 * and normalizing the result again would change it. Run after them, every policy is idempotent. Anywhere
 * else the two places give the same bytes, so the space rules stay first and the id is unchanged.
 *
 * In the same way a case rule runs after `nfkc` or `nfkd`, which can produce capitals - SQUARE MHZ
 * becomes `MHz` - giving `text.u17:nfkc:case.folded`. And the normalization form runs once more after any
 * rule that follows it and can leave text out of it: a case rule, and every rule that deletes characters
 * (`mark.removed`, `space.removed`, the keep-set rules), since what was either side of a deleted character
 * can compose or arrive out of canonical order. `removeSpace` with `keepAlnumSpaced` is refused: one
 * removes the spaces the other stands in for punctuation. See ADR-0005.
 *
 * Up to `0.0.7` the space and case rules always ran first and the form ran once. An id stored then whose
 * order has changed, such as `text.u17:space.trimmed:nfkc`, still resolves and still produces the bytes it
 * was derived under, but nothing builds one any more: the same rules now give a different id, because
 * they give different bytes. A policy whose id did not change, such as `text.u17:nfc:mark.removed`, now
 * runs the form again, which changes its bytes only for input that was not idempotent before.
 *
 * ## The id states the Unicode release once, and only when it is used
 *
 * A policy whose rules are all ASCII has the base `text` and names no release, so a new Unicode release
 * never gives it a second id for the same bytes. A policy with any Unicode rule has the base `text.u17`,
 * every Unicode rule in it runs against that release's frozen tables, and a rule running over ASCII
 * inside it is marked `.ascii`. Nothing reads the platform's Unicode data.
 *
 * ## Canonical and compatibility forms are not interchangeable
 *
 * `nfc` and `nfd` are lossless. `nfkc` and `nfkd` fold ligatures, superscripts and full-width characters
 * into plain ones: right for search and loose matching, wrong for a token you expect to round-trip.
 * `nfkc.casefold` goes further in the same direction, folding case and deleting default-ignorable
 * characters as well. The search rules - `diacritic.removed`, `kana.unvoiced`, `dash.folded`,
 * `digit.folded`, `letter.folded` - run after the form and are lossy by design; `SearchFoldedU17` is the
 * preset that combines them.
 *
 * ## Not an identifier normalizer
 *
 * This is for general text fields. An email address, a domain, a phone number or a handle has its own
 * rules and its own normalizer - `normalizeEmail`, `normalizeDomain`, `normalizePhone`,
 * `normalizeUsername` - and running one through generic text rules loses the structure those rules
 * exist to respect.
 *
 * ## Also a step
 *
 * A text policy is a [NormalizationStep], so a module that carries no Unicode data can accept one and
 * compose it whole: `username.basic:text.u17:nfc`.
 */
class TextPolicy internal constructor(
    /** The Unicode release this policy's Unicode rules run against, or `null` when every rule is ASCII. */
    val release: UnicodeRelease?,
    internal val rules: List<ConfiguredRule>,
    /** Anything about how this policy was written that is worth knowing, such as rules out of order. */
    val warnings: List<TextPolicyWarning>,
    /**
     * True for a policy rebuilt from an id stored by `0.0.7` or earlier, which runs exactly as that release
     * did: space and case rules first, and the form never run a second time. Only resolution makes one.
     */
    internal val legacyOrder: Boolean = false,
) : Policy, NormalizationStep {

    override val links: List<PolicyLink> = buildList {
        add(PolicyLink(if (release == null) BASE else "$BASE.${release.segment}", LinkKind.Base, StepPhase.Map))
        for (configured in rules) add(PolicyLink(linkName(configured), LinkKind.Parameter))
    }

    override val id: String = PolicyId.of(links).getOrThrow().rendered

    override val version: Int = 1

    /**
     * Apply every rule in order. Used when this policy is composed into another module's chain; a
     * direct caller goes through `normalizeText`, which also checks the input and reports the identity
     * to store beside the result.
     */
    override fun apply(value: String): String {
        var result = applyOnce(value)
        if (!repeatsUntilStable) return result
        repeat(MAX_PASSES - 1) {
            val again = applyOnce(result)
            if (again == result) return result
            result = again
        }
        return result
    }

    /** One pass of every rule in order, running the form again after any rule that disturbs it. */
    private fun applyOnce(value: String): String = rules.fold(value) { text, configured ->
        val applied = configured.apply(text)
        if (configured in renormalizeAfter) form!!.apply(applied) else applied
    }

    /**
     * True for a policy that applies its rules again until the text stops changing: any policy with more
     * than one rule, except one rebuilt from a `0.0.7` id, which ran once.
     *
     * The order and the second run of the form make one pass enough nearly always, and then the second
     * pass only confirms it. What they cannot settle is a cycle: full case folding can put back a mark a
     * removal rule took away (`\u0130` folds to `i` and U+0307), and removing a mark can expose a letter
     * the case rule would have changed (`\u0390` has no simple uppercase, the `\u03B9` inside it does).
     * Running to a fixed point settles those, so every policy is idempotent by construction rather than by
     * argument - the same way Unicode defines NFKC_Casefold, repeated until stable.
     */
    private val repeatsUntilStable: Boolean = !legacyOrder && rules.size > 1

    /** This policy's normalization form, if it has one. */
    private val form: ConfiguredRule? = rules.firstOrNull { it.rule.rank == TextRule.Nfc.rank }

    /**
     * The rules after which the normalization form runs again: every rule that follows the form and can
     * leave text out of it - see [TextRule.disturbsForm]. NFKC turns `a\u00A8b` into `a \u0308b`, and
     * removing the space leaves `a\u0308b`, which composes to `\u00E4b`; without the second pass the
     * result would not be in the form the policy names, and normalizing it again would change it. A
     * policy rebuilt from a `0.0.7` id never runs the form twice, because that release did not.
     */
    private val renormalizeAfter: Set<ConfiguredRule> = run {
        val formAt = rules.indexOfFirst { it.rule.rank == TextRule.Nfc.rank }
        if (formAt < 0 || legacyOrder) emptySet() else rules.drop(formAt + 1).filter { TextRule.disturbsForm(it.rule) }.toSet()
    }

    /** `.ascii` marks a rule running over ASCII only inside a policy that names a Unicode release. */
    private fun linkName(configured: ConfiguredRule): String =
        if (release != null && configured.ascii && configured.rule.characterSet) {
            "${configured.rule.link}$ASCII_MARKER"
        } else {
            configured.rule.link
        }

    override fun equals(other: Any?): Boolean =
        this === other || (other is TextPolicy && other.id == id && other.version == version)

    override fun hashCode(): Int = 31 * id.hashCode() + version

    override fun toString(): String = id

    companion object {
        internal const val BASE = "text"

        /**
         * The most passes a policy makes before it stops. Every combination the test suite tries settles
         * in at most two; the bound only guarantees the loop ends.
         */
        private const val MAX_PASSES = 8
        internal const val ASCII_MARKER = ".ascii"

        /**
         * Receives every warning a newly built policy carries. Prints by default, so a mistake is visible
         * without any setup; replace it to route warnings to your own logging, or set it to `{}` to
         * silence them. A warning never changes a policy's id or its output.
         */
        var warningHandler: (TextPolicy, TextPolicyWarning) -> Unit = { policy, warning ->
            println("aughtone-normalize: $policy: $warning")
        }

        /** Build a policy whose rules are all ASCII. It names no Unicode release and never goes stale. */
        operator fun invoke(configure: AsciiTextPolicyBuilder.() -> Unit): TextPolicy =
            AsciiTextPolicyBuilder().apply(configure).build(release = null)

        /** Build a policy whose Unicode rules run against [release]'s frozen data. */
        operator fun invoke(release: UnicodeRelease, configure: UnicodeTextPolicyBuilder.() -> Unit): TextPolicy =
            UnicodeTextPolicyBuilder().apply(configure).build(release)

        /** Canonical composition, frozen against Unicode 17. The form to reach for by default. */
        val NfcU17: TextPolicy = TextPolicy(UnicodeRelease.U17) { unicode { nfc() } }

        /** Canonical decomposition, frozen against Unicode 17. */
        val NfdU17: TextPolicy = TextPolicy(UnicodeRelease.U17) { unicode { nfd() } }

        /** Compatibility composition, frozen against Unicode 17. **Lossy** - see the class docs. */
        val NfkcU17: TextPolicy = TextPolicy(UnicodeRelease.U17) { unicode { nfkc() } }

        /** Compatibility decomposition, frozen against Unicode 17. **Lossy** - see the class docs. */
        val NfkdU17: TextPolicy = TextPolicy(UnicodeRelease.U17) { unicode { nfkd() } }

        /**
         * NFKC_Casefold, frozen against Unicode 17: compatibility composition, full case folding and
         * removal of default-ignorables, as the UCD derives it. **Lossy** - the normalization for a
         * search key, not for a value you expect to round-trip. Its id is `text.u17:nfkc.casefold`.
         */
        val NfkcCasefoldU17: TextPolicy = TextPolicy(UnicodeRelease.U17) { unicode { nfkcCasefold() } }


        /**
         * A convenience configuration: ASCII trim and ASCII lowercase, the byte-stable replacement for a
         * platform `trim().lowercase()`. Exactly `TextPolicy { ascii { trim(); lowercase() } }`.
         */
        val TrimLowercase: TextPolicy = TextPolicy { ascii { trim(); lowercase() } }

        /**
         * A convenience configuration for caseless matching of general text: Unicode trim, full case
         * folding, then NFC. Exactly `TextPolicy(U17) { unicode { trim(); casefold(); nfc() } }`.
         */
        val CaselessU17: TextPolicy = TextPolicy(UnicodeRelease.U17) { unicode { trim(); casefold(); nfc() } }

        /**
         * A search key, frozen against Unicode 17: NFKC_Casefold, then letters with no decomposition folded
         * to the letters collation treats them as, diacritics removed, dashes folded to `-`, and other
         * scripts' digits folded to `0`-`9`. `R\u00E9SUM\u00C9`, `r\u00E9sum\u00E9` and fullwidth `resume`
         * are one key, and so are `J\u00F8rn` and `Jorn`. Its id is
         * `text.u17:nfkc.casefold:letter.folded:diacritic.removed:dash.folded:digit.folded`.
         *
         * **Lossy and editorial** - an index key, never a stored value. Every part is derived from
         * Unicode-published data and nothing is hand-written, and no standard defines a search fold, so this
         * is the suite's own definition, recorded in ADR-0006. The kana voicing marks are kept: add
         * `removeKanaVoicing()` in a policy of your own to remove them. Any of these rules can be left out
         * the same way.
         */
        val SearchFoldedU17: TextPolicy = TextPolicy(UnicodeRelease.U17) {
            unicode { nfkcCasefold(); removeDiacritics(); foldDashes(); foldDigits(); foldLetters() }
        }

        /** Every named configuration, in the order they are documented. */
        internal val all: List<TextPolicy> = listOf(NfcU17, NfdU17, NfkcU17, NfkdU17, TrimLowercase, CaselessU17, NfkcCasefoldU17, SearchFoldedU17)

        /** Every base and rule link a text policy can contain, for parsing a chain that includes one. */
        internal val publishedLinks: List<PolicyLink> = buildList {
            add(PolicyLink(BASE, LinkKind.Base, StepPhase.Map))
            for (release in UnicodeRelease.entries) add(PolicyLink("$BASE.${release.segment}", LinkKind.Base, StepPhase.Map))
            for (rule in TextRule.entries) {
                add(PolicyLink(rule.link, LinkKind.Parameter))
                if (rule.characterSet && !rule.unicodeOnly) add(PolicyLink("${rule.link}$ASCII_MARKER", LinkKind.Parameter))
            }
        }

        /**
         * Rebuild the policy a stored text id names, or fail. The id must be exactly what building that
         * configuration renders: rules in application order, a release only when a rule uses it, and
         * `.ascii` only where it means something. Any other spelling is refused rather than accepted as
         * equivalent, because a policy with two ids has values that never match each other.
         *
         * One exception, and it is not a second spelling: an id stored by `0.0.7` or earlier that lists its
         * space rules before a rule that moves whitespace, such as `text.u17:space.trimmed:nfkc`, is
         * rebuilt in that order, because that is the order its bytes were derived in. It names a
         * different policy from the current `text.u17:nfkc:space.trimmed`, which produces different bytes
         * for some inputs. See the class documentation.
         */
        internal fun parse(id: String): Outcome<TextPolicy> = runOutcome {
            val names = PolicyId.split(id).getOrThrow()
            val base = names.first()
            val release = when {
                base == BASE -> null
                base.startsWith("$BASE.") ->
                    UnicodeRelease.ofSegment(base.removePrefix("$BASE.")) ?: throw PolicyIdentityError.UnknownLink(id, base)
                else -> throw PolicyIdentityError.UnknownLink(id, base)
            }
            val rules = names.drop(1).map { name ->
                val marked = name.endsWith(ASCII_MARKER)
                val rule = TextRule.ofLink(name.removeSuffix(ASCII_MARKER)) ?: throw PolicyIdentityError.UnknownLink(id, name)
                if (marked && (release == null || !rule.characterSet || rule.unicodeOnly)) {
                    throw PolicyIdentityError.NotCanonical(id)
                }
                // A Unicode-only rule needs data, and an id without a release names none to use.
                if (rule.unicodeOnly && release == null) throw PolicyIdentityError.NotCanonical(id)
                ConfiguredRule(rule, ascii = if (rule.characterSet) release == null || marked else false)
            }
            val policy = try {
                TextPolicyBuilder.build(release, rules, report = false)
            } catch (error: TextPolicyError) {
                null
            }
            if (policy != null && policy.id == id) return@runOutcome policy

            // An id stored by 0.0.7 that nothing builds any more - its space or case rules listed before the
            // rule that disturbs them, or `space.removed` with `alnum.only.spaced` - still names the bytes it
            // was derived under: rebuild exactly that order, and that behaviour. Only for rules that existed
            // then; a rule published later never had such an id.
            if (rules.all { it.rule.existedIn007 }) {
                val legacy = try {
                    TextPolicyBuilder.build(release, rules, report = false, legacyOrder = true)
                } catch (error: TextPolicyError) {
                    null
                }
                if (legacy != null && legacy.id == id && (policy == null || policy.id != legacy.id)) return@runOutcome legacy
            }
            throw PolicyIdentityError.NotCanonical(id)
        }
    }
}

/** Why a text policy could not be built. Thrown when the policy is created, never while normalizing. */
sealed class TextPolicyError(message: String) : IllegalArgumentException(message) {

    /** The same rule appears twice, in one block or across both. A rule runs once, over one character set. */
    class RepeatedRule(val rule: String) : TextPolicyError("text policy: '$rule' is configured more than once")

    /**
     * Two rules that are alternatives to each other - `lowercase` with `casefold`, or two normalization
     * forms - or that ask for opposite things: `removeSpace` with `keepAlnumSpaced`, refused since `0.0.8`.
     */
    class ContradictoryRules(val first: String, val second: String) :
        TextPolicyError("text policy: '$first' and '$second' cannot both apply")

    /**
     * A step composed after this policy was frozen against a different Unicode release. One chain runs
     * against one release's data, so `text.u17:…:skeleton.u18` is refused rather than mixed.
     */
    class MismatchedRelease(val policyRelease: String, val stepRelease: String) :
        TextPolicyError("text policy: a $stepRelease step cannot follow a $policyRelease policy")

    /** A Unicode release was given but every rule runs over ASCII, so the id would name data nothing uses. */
    class UnusedRelease(val release: String) :
        TextPolicyError("text policy: $release is named but no rule uses Unicode data; build it without a release")
}

/** Something about how a text policy was written that deserves attention. Never affects its output. */
sealed class TextPolicyWarning {

    /**
     * The rules were written in a different order from the one they run in. Nothing is wrong with the
     * output - rules always run in [applied] order - but the code reads as if they ran in [written] order.
     */
    data class OrderDiffersFromApplication(val written: List<String>, val applied: List<String>) : TextPolicyWarning() {
        override fun toString(): String =
            "rules written as [${written.joinToString()}] run as [${applied.joinToString()}]"
    }
}

@DslMarker
internal annotation class TextPolicyDsl

/** The rules a character-set block offers. */
@TextPolicyDsl
sealed class TextRules(private val ascii: Boolean, private val sink: MutableList<ConfiguredRule>) {

    internal fun add(rule: TextRule) {
        sink += ConfiguredRule(rule, ascii)
    }

    /** Remove control characters, keeping the whitespace ones for the space rules to handle. */
    fun stripControl() = add(TextRule.StripControl)

    /** Remove leading and trailing whitespace. */
    fun trim() = add(TextRule.Trim)

    /** Replace each run of whitespace with a single U+0020 SPACE. */
    fun collapseSpace() = add(TextRule.CollapseSpace)

    /**
     * Remove whitespace everywhere. Cannot be combined with [keepAlnumSpaced], which stands a space in for
     * each run of punctuation: the two ask for opposite things, and together they changed their own output
     * when run again.
     */
    fun removeSpace() = add(TextRule.RemoveSpace)

    /** Map to lowercase: `A`-`Z` only over ASCII, simple case mappings over Unicode. */
    fun lowercase() = add(TextRule.Lowercase)

    /** Map to uppercase: `a`-`z` only over ASCII, simple case mappings over Unicode. */
    fun uppercase() = add(TextRule.Uppercase)

    /**
     * Keep only letters, decimal digits and combining marks, and delete everything else.
     *
     * Over Unicode that is General_Category `L*`, `Nd` and `M*`, the supplementary planes included.
     * Over ASCII it is `A`-`Z`, `a`-`z` and `0`-`9` and **nothing else, every non-ASCII letter
     * included**: `Jørn` becomes `Jrn`. See [keepAlnumSpaced] for the variant that leaves a word
     * boundary behind, and the rule's own documentation for why `ø` is not folded to `o`.
     */
    fun keepAlnum() = add(TextRule.KeepAlnum)

    /**
     * Keep only letters, decimal digits and combining marks, and stand a single space where a run of
     * anything else was.
     *
     * The alternative to [keepAlnum] at the same point in the order, so a policy chooses one. Deleting
     * welds words together - `Hello, World` becomes `HelloWorld`, because the boundary was in the
     * punctuation - and this is the choice that keeps it. A leading or trailing run leaves no space.
     *
     * Not everything dropped becomes a boundary: a format character or an unassigned code point is
     * deleted, and over ASCII so is every non-ASCII code point, because neither is something a word
     * can be said to end at. `J\u00F8rn` becomes `Jrn` under an ASCII keep-set, not `J rn`.
     */
    fun keepAlnumSpaced() = add(TextRule.KeepAlnumSpaced)
}

/** Rules that run over ASCII only: the six ASCII whitespace characters, C0 controls and DEL, and `A`-`Z`. */
class AsciiRules internal constructor(sink: MutableList<ConfiguredRule>) : TextRules(ascii = true, sink)

/** Rules that run over Unicode, against the policy's frozen release. */
class UnicodeRules internal constructor(sink: MutableList<ConfiguredRule>) : TextRules(ascii = false, sink) {

    /** Full case folding (statuses C and F), the folding Unicode defines for caseless matching. */
    fun casefold() = add(TextRule.Casefold)

    /** Canonical composition. */
    fun nfc() = add(TextRule.Nfc)

    /** Canonical decomposition. */
    fun nfd() = add(TextRule.Nfd)

    /** Compatibility composition. **Lossy.** */
    fun nfkc() = add(TextRule.Nfkc)

    /** Compatibility decomposition. **Lossy.** */
    fun nfkd() = add(TextRule.Nfkd)

    /**
     * NFKC_Casefold (NFKC_CF): compatibility composition, full case folding and removal of every
     * Default_Ignorable_Code_Point, in one step and exactly as the Unicode Character Database derives it.
     * **Lossy.** The normalization for a search key or a loose-matching identifier, and the default of
     * ICU's `nfkc_cf` normalizer.
     *
     * It takes the normalization form's place in the order, so it is an alternative to `nfc()`,
     * `nfd()`, `nfkc()` and `nfkd()` rather than something added to one. Adding `casefold()` beside it
     * changes nothing: NFKC_Casefold already folds case.
     *
     * **Not the same as `casefold()` followed by `nfkc()`,** which differs on 4,838 code points at
     * Unicode 17. The property is defined as those transformations plus the removal of default-ignorables,
     * repeated until the result stops changing, so it also deletes a soft hyphen, a zero-width joiner or a
     * variation selector, and it folds a capital that only appears after compatibility folding:
     * `\u1D2C` (MODIFIER LETTER CAPITAL A) becomes `a`, where the two rules leave `A`. Each code point
     * is mapped through the published property and the result is put into NFC, which is how UAX #44
     * defines applying it to a string.
     */
    fun nfkcCasefold() = add(TextRule.NfkcCasefold)


    /**
     * Remove every combining mark: General_Category `Mn`, `Mc` and `Me`.
     *
     * After `nfd()` or `nfkd()` this **folds a diacritic to its base letter** - `é` to `e`, `ǎ` to `a`,
     * `ṣ̄` to `s` - because a decomposition puts the base letter and the mark in sequence and this drops
     * the mark. Without a decomposition form in the policy it removes only marks that were written
     * separately, and leaves every precomposed character alone, which is almost certainly not what you
     * meant.
     *
     * **This is folding, not transliteration.** It cannot touch a letter that has no canonical
     * decomposition: `ø`, `đ`, `ł`, `æ` and `þ` are single letters with no mark to remove, so they
     * survive under a Unicode keep-set and are dropped under an ASCII one. Mapping them to `o`, `d`,
     * `l`, `ae` and `th` is a language-specific editorial choice, which a frozen policy has no standing
     * to make.
     */
    fun removeMarks() = add(TextRule.RemoveMarks)

    /**
     * Remove diacritics for a search key: every character with the Unicode `Diacritic` property, after
     * canonical decomposition, so `r\u00E9sum\u00E9` becomes `resume` and `Tie\u0302\u0301ng Vie\u0323\u0302t`
     * becomes `Tieng Viet`. The result is recomposed. Lossy - a search key, not a stored value.
     *
     * The alternative to [removeMarks] at the same point in the order, and narrower than it on purpose.
     * `Diacritic` is the curated set of marks that modify a letter, while removing every combining mark
     * would also delete the vowel signs of Devanagari and the other Indic scripts, which are part of the
     * word. It does remove the virama, which `Diacritic` includes.
     *
     * The kana voicing marks are diacritics too, but they are kept, because `\u304C` and `\u304B` are
     * different words. [removeKanaVoicing] removes them.
     */
    fun removeDiacritics() = add(TextRule.RemoveDiacritics)

    /**
     * Remove the kana voicing marks, so `\u304C` becomes `\u304B` and `\u30D1` becomes `\u30CF`. This covers
     * the combining dakuten and handakuten, their spacing forms and their halfwidth forms. It conflates
     * words a Japanese reader tells apart, which is why [removeDiacritics] leaves them and the search preset
     * does not include this rule. Lucene's `ICUFoldingFilter` does remove them.
     */
    fun removeKanaVoicing() = add(TextRule.RemoveKanaVoicing)

    /**
     * Fold every dash to U+002D HYPHEN-MINUS: the Unicode `Dash` property and General_Category `Pd`, so en
     * and em dashes, the minus sign and the Japanese wave dash all become `-`. U+2053 SWUNG DASH is left
     * alone, because it is a tilde-like mark rather than a hyphen.
     */
    fun foldDashes() = add(TextRule.FoldDashes)

    /**
     * Fold the decimal digits of every script to `0`-`9`: every Numeric_Type=Decimal character, so
     * `\u0663\u0664` (Arabic-Indic) and `\u0967\u0968` (Devanagari) become `34` and `12`. Superscript and
     * circled digits are not decimal digits; [nfkc] and [nfkcCasefold] fold those.
     */
    fun foldDigits() = add(TextRule.FoldDigits)

    /**
     * Fold a letter that has no decomposition to the letters the Unicode Collation Algorithm treats it as
     * at primary strength, so `\u00F8` becomes `o`, `\u0111` becomes `d`, `\u0142` becomes `l`, `\u00E6`
     * becomes `ae` and `\u00DF` becomes `ss`.
     *
     * The data is the Default Unicode Collation Element Table (UTS #10), as pinned with the rest of the
     * Unicode data. It is not a transliteration table:
     * - A letter the collation table treats as a letter in its own right stays as it is: `\u00FE`,
     *   `\u0131` and `\u014B` are not folded.
     * - A fold never changes case.
     * - A fold never crosses scripts: the collation table equates katakana with hiragana, and that is left
     *   alone.
     * - Positional forms are folded to their base letter, such as Hebrew final letters.
     */
    fun foldLetters() = add(TextRule.FoldLetters)
}

/** Configures a policy whose rules are all ASCII. */
@TextPolicyDsl
open class AsciiTextPolicyBuilder internal constructor() {

    internal val written = mutableListOf<ConfiguredRule>()

    /** Rules that run over ASCII only. */
    fun ascii(configure: AsciiRules.() -> Unit) {
        AsciiRules(written).configure()
    }

    /** Refuse a value that is empty once every other rule has run. */
    fun nonEmpty() {
        written += ConfiguredRule(TextRule.NonEmpty, ascii = false)
    }

    internal fun build(release: UnicodeRelease?): TextPolicy = TextPolicyBuilder.build(release, written, report = true)
}

/** Configures a policy that may use Unicode rules as well as ASCII ones. */
@TextPolicyDsl
class UnicodeTextPolicyBuilder internal constructor() : AsciiTextPolicyBuilder() {

    /** Rules that run over Unicode, against the policy's release. */
    fun unicode(configure: UnicodeRules.() -> Unit) {
        UnicodeRules(written).configure()
    }
}

internal object TextPolicyBuilder {

    /**
     * Validate [written], sort it into application order, and build the policy.
     *
     * [legacyOrder] keeps the space and case rules at their early place even where
     * [TextRule.placeSpaceRulesLate] or [TextRule.placeCaseLate] says they belong late, and never runs the
     * form a second time: the behaviour of every release up to `0.0.7`. Only resolution asks for it, to
     * rebuild a policy from an id stored then; a caller building a policy never can.
     */
    fun build(release: UnicodeRelease?, written: List<ConfiguredRule>, report: Boolean, legacyOrder: Boolean = false): TextPolicy {
        // The builders make these unreachable; they guard every other path to a policy, such as parsing.
        for (configured in written) {
            require(!configured.rule.unicodeOnly || (release != null && !configured.ascii)) {
                "text policy: '${configured.rule.link}' needs Unicode data and a release"
            }
        }
        val seen = HashSet<TextRule>()
        val byRank = HashMap<Int, TextRule>()
        for (configured in written) {
            if (!seen.add(configured.rule)) throw TextPolicyError.RepeatedRule(configured.rule.link)
            val existing = byRank.put(configured.rule.rank, configured.rule)
            if (existing != null) throw TextPolicyError.ContradictoryRules(existing.link, configured.rule.link)
        }
        // Removing every space and then standing one in for each run of punctuation ask for opposite
        // things, and a policy holding both changes its own output when run again. Refused from 0.0.8;
        // an id 0.0.7 stored with both still resolves, under legacyOrder, to the bytes it was derived under.
        if (!legacyOrder && TextRule.RemoveSpace in seen && TextRule.KeepAlnumSpaced in seen) {
            throw TextPolicyError.ContradictoryRules(TextRule.RemoveSpace.link, TextRule.KeepAlnumSpaced.link)
        }
        if (release != null && written.none { it.rule.characterSet && !it.ascii }) {
            throw TextPolicyError.UnusedRelease(release.segment)
        }

        val ruleSet = written.map { it.rule }
        val spacesLate = !legacyOrder && TextRule.placeSpaceRulesLate(ruleSet)
        val caseLate = !legacyOrder && TextRule.placeCaseLate(ruleSet)
        val applied = written.sortedBy { it.rule.position(spacesLate, caseLate) }
        val warnings = if (applied != written) {
            listOf(TextPolicyWarning.OrderDiffersFromApplication(written.map { it.rule.link }, applied.map { it.rule.link }))
        } else {
            emptyList()
        }

        val policy = TextPolicy(release, applied, warnings, legacyOrder)
        if (report) for (warning in warnings) TextPolicy.warningHandler(policy, warning)
        return policy
    }
}
