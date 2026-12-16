package io.github.aughtone.normalize.unicode

import io.github.aughtone.normalize.common.InternalNormalizeApi
import io.github.aughtone.normalize.unicode.generated.ScriptTables

/**
 * The Unicode `Script` and `Script_Extensions` properties (UAX #24), from the release this library pinned.
 *
 * This is a **query, not a rule**. Nothing here normalizes or refuses, and nothing mints a policy id: it
 * answers which writing system a character belongs to and leaves the judgement to you. The usual caller
 * is a tokenizer splitting text into runs of one script before it breaks words, as Lucene's
 * `ICUTokenizer` does.
 *
 * ## Answers are the UCD's own spelling
 *
 * Scripts are named by their long property-value names, exactly as `Scripts.txt` and
 * `PropertyValueAliases.txt` spell them: `Latin`, `Greek`, `Han`, `Old_Italic`. They are strings, not an
 * enum, because Unicode adds scripts in most releases, and a new enum constant would break every
 * exhaustive `when` a caller wrote - see ADR-0004. [shortNameOf] gives the four-letter ISO 15924 alias,
 * `Latn` or `Hani`, which ICU's `UScript` also uses.
 *
 * Three values are not writing systems, and a script-run splitter has to treat them specially:
 *
 * - `Common` - characters used by many scripts, such as digits, most punctuation and spaces.
 * - `Inherited` - combining marks that take the script of the character they attach to.
 * - `Unknown` - code points Unicode has not assigned, which is this query's answer for them.
 *
 * ## Script_Extensions is the property to split on
 *
 * [of] gives one script per code point, so it calls the Arabic comma `Common` and the Devanagari danda
 * `Common`. [extensionsOf] lists the scripts a character is actually used with - the danda with
 * Devanagari, Bengali and more than a dozen others - so a run of Devanagari followed by a danda stays one
 * run. It is a set, and for a character Unicode gives no explicit extensions it is the set holding only
 * [of]'s answer.
 *
 * ## The answer moves with the library
 *
 * [UNICODE_VERSION] is the release these answers come from, read from the table itself. **It is not
 * frozen across releases.** A later version of this library carries a later Unicode release, which can
 * assign new characters to scripts and change a character's extensions. That is deliberate: a caller
 * upgrading the library wants the current answer. This is the opposite of a normalization policy, which
 * names its release so its bytes never move. If you need an answer that is stable across upgrades,
 * record [UNICODE_VERSION] beside whatever you derived.
 */
@OptIn(InternalNormalizeApi::class)
object UnicodeScript {

    /**
     * The Unicode release these answers come from, taken from the pinned table.
     *
     * Record it beside anything you store, because the answers track this value rather than staying
     * fixed - see the note on the object.
     */
    const val UNICODE_VERSION: String = ScriptTables.UNICODE_VERSION

    private val scripts: RangeTable by lazy(LazyThreadSafetyMode.PUBLICATION) {
        RangeTable.decode(ScriptTables.scripts)
    }

    private val extensions: RangeTable by lazy(LazyThreadSafetyMode.PUBLICATION) {
        RangeTable.decode(ScriptTables.scriptExtensions)
    }

    private val shortNames: Map<String, String> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ScriptTables.scriptAliases.split(';').filter { it.isNotEmpty() }.associate { entry ->
            val split = entry.indexOf(':')
            entry.substring(split + 1) to entry.substring(0, split)
        }
    }

    /**
     * The `Script` of [codePoint], by its long name: `Latin`, `Cyrillic`, `Han`.
     *
     * `Common` and `Inherited` are values like any other - see the note on the object. A code point
     * Unicode has not assigned answers `Unknown`, and so does anything that is not a code point at all,
     * such as a lone surrogate or a negative number: this answers rather than refusing.
     *
     * Takes a code point, not a `Char`, so a supplementary character such as U+10300 OLD ITALIC LETTER A
     * is one argument rather than a surrogate pair the caller has to assemble.
     */
    fun of(codePoint: Int): String = scripts.valueAt(codePoint) ?: UNKNOWN

    /**
     * The `Script_Extensions` of [codePoint]: every script it is used with, by long name.
     *
     * For most characters this is the set holding only [of]'s answer. It is larger for characters shared
     * between scripts: U+30FC KATAKANA-HIRAGANA PROLONGED SOUND MARK answers `Hiragana` and `Katakana`,
     * where [of] answers `Common`. A code point Unicode has not assigned answers `Unknown` alone.
     *
     * The set is in no meaningful order; compare it as a set.
     */
    fun extensionsOf(codePoint: Int): Set<String> {
        val listed = extensions.valueAt(codePoint) ?: return setOf(of(codePoint))
        return listed.split(' ').toSet()
    }

    /**
     * The four-letter ISO 15924 short name of [script], given its long name - `Latn` for `Latin`, `Zyyy`
     * for `Common`, `Zzzz` for `Unknown` - as `PropertyValueAliases.txt` spells it, or `null` if [script]
     * is not a long name this release knows.
     *
     * Only a long name is accepted: this converts what [of] and [extensionsOf] return, and is not a
     * general alias resolver.
     */
    fun shortNameOf(script: String): String? = shortNames[script]

    private const val UNKNOWN = "Unknown"
}
