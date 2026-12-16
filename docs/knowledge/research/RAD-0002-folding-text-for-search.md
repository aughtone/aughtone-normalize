# Folding text for search

RAD-0002 · 2026-12-16
Keywords: search key, accent insensitive search, resume matches résumé, remove accents, diacritic folding, ignore case and accents, Jørn matches Jorn, ø to o, native digits to ASCII, fullwidth search, search.folded, UTR #30, ICUFoldingFilter, Lucene folding, ASCIIFoldingFilter, unaccent, collation primary strength, DUCET, Latin-ASCII transliteration, kana voicing marks
Measured against: Unicode 17.0.0 UCD as pinned in `ucd/17.0.0`, Apache Lucene `lucene/analysis/icu/src/data/utr30/` at commit `387b66358a981c17133247553c576b7f29c597ed` (its last on ICU 78), ICU4J 78.3 loading that commit's `utr30.nrm`, 2026-12-16. Every comparison is over all 1,112,064 scalar values, one code point at a time.

## Question

What should a general-purpose search fold in `:unicode` do, so that text a person would call the same word produces the same key - `résumé`, `RESUME` and `ｒｅｓｕｍｅ`, and ideally `Jørn` and `Jorn`? It has to be a frozen policy like every other here, so its definition has to be durable as well as correct: reproducible from a source that will still exist and still mean the same thing when Unicode moves on.

It came up from [#58](https://github.com/aughtone/aughtone-normalize/issues/58), which asked for an exact copy of Lucene's `ICUFoldingFilter`. That fold was built and verified here, and then moved to the Lucene port that needed it, because its exact bytes are one search-engine family's editorial choice rather than a standard. That leaves the general need without an answer, and it is tracked in [#60](https://github.com/aughtone/aughtone-normalize/issues/60).

## Trail

### There is no standard search fold

Unicode tried to define one. UTR #30, *Character Foldings*, was withdrawn before it became a standard, and its data survives only in Lucene, which reworked it. What Unicode does standardise near this problem:

- **NFKC_Casefold**, which UAX #44 describes as intended for loose matching. It folds compatibility forms, folds case and removes default-ignorables. It does not remove accents. The suite already has it as `nfkc.casefold` ([#57](https://github.com/aughtone/aughtone-normalize/issues/57)).
- **Collation at primary strength** (UTS #10, the Unicode Collation Algorithm). This is the standard's own definition of comparing while ignoring accents and case, and ICU's string search uses it. It produces sort keys, though, not a string, and real use applies a locale tailoring on top of the default table.
- **CLDR transforms** (UTS #35), notably `Latin-ASCII`. This is the Unicode Consortium's own data for mapping letters such as `ø` to `o`. It is transliteration, defined for Latin only, and maintained as CLDR data rather than as UCD properties.

Other systems each ship a fold of their own, so a user's expectation is shaped by whichever one they met first. From general knowledge, not checked here: Lucene's `ASCIIFoldingFilter`, PostgreSQL's `unaccent`, SQLite FTS5's diacritic removal, and accent-insensitive database collations. They agree on case, accents and width. They disagree on everything else.

### What Lucene's fold is made of, measured

The `ICUFoldingFilter` work established the structure exactly. The fold is NFKC_Casefold, then the UTR #30 foldings, merged as ICU's `gennorm2` merges files, where the later mapping wins. The foldings come in two kinds:

- **Four sets defined by Unicode properties.** `Diacritic` characters are removed. `Dash` and `Pd` characters become `-`. `Zs` characters that NFKC_Casefold leaves alone become a space. Decimal and digit characters from other scripts become `0`-`9`. These were recomputed from the pinned UCD and match Lucene's expansions exactly, code point for code point.
- **Hand-written data** with no property behind it, 692 code points:
  - 469 letters with no decomposition mapped to a base letter: `ø`→`o`, `đ`→`d`, `ħ`→`h`, `æ`→`ae`, `þ`→`th`;
  - 114 CJK supplement radicals mapped to ideographs;
  - 69 dingbat and negative circled digits;
  - and 40 width, underline, superscript and Suzhou-numeral mappings.

### Variants measured against Lucene's fold

Each variant is built from the pinned UCD alone, with no third-party data, and compared with `ICUFoldingFilter` at Unicode 17:

| Variant | Code points it folds | Differs from Lucene |
| :--- | ---: | ---: |
| NFKC_Casefold alone (`nfkc.casefold`) | 10,583 | 3,900 |
| + `Diacritic` removed | 12,033 | 1,861 |
| + `Dash`/`Pd` to `-`, `Zs` to space | 12,055 | 1,833 |
| + digits of other scripts to `0`-`9` | 12,804 | 1,084 |
| Lucene's complete fold | 13,449 | 0 |

The last 1,084 are almost entirely the hand-written data. **The largest group is the one users notice most: `ø`, `đ`, `ł`, `æ`, `þ`.** A property-only fold matches `résumé` with `resume` but not `Jørn` with `Jorn`, because `ø` has no decomposition and no Unicode property says it is an `o`.

### Options for each part

- **Removing accents: `Diacritic` property, or General_Category `M`.** Removing every combining mark is the obvious rule, and it is wrong outside Latin, Greek and Cyrillic: it deletes the vowel signs of Devanagari and the other Indic scripts, which are part of the word. `Diacritic` is the narrower, curated property, and it is what Lucene removes. It still removes the Devanagari virama and the Japanese voicing marks, so `が` becomes `か`.
- **Letters without a decomposition** (`ø`→`o`). Four sources were considered:
  - leave them alone, which is the property-only fold and fails the `Jørn` case;
  - carry Lucene's hand-written table, which is the third-party data #58 moved out of this library and which nobody maintains as a standard;
  - CLDR `Latin-ASCII`, which is Consortium data and maintained, but is Latin-only transliteration with its own release cycle;
  - **collation primary weights from DUCET**: two characters with the same primary weights are the same letter at primary strength. That is the standard's own definition of ignoring accents, it covers every script, and it ships with each Unicode release. Not yet measured: how DUCET's primary equivalence classes compare with Lucene's table, and how contractions, expansions and variable-weighted punctuation turn into a string mapping.
- **Dashes and spaces:** straightforward from `Dash`, `Pd` and `Zs`, and agreed to fold. The space part adds a single code point, U+1680 OGHAM SPACE MARK, because NFKC_Casefold already folds every other space separator. The dash part folds U+2212 MINUS SIGN to `-`, which is right for a search key. It also folds the wave dash `〜` in Japanese ranges, the katakana-hiragana double hyphen, the two- and three-em dashes, and U+1806 MONGOLIAN TODO SOFT HYPHEN, which marks a line break rather than a written hyphen. Keep Lucene's one exclusion, U+2053 SWUNG DASH, which is a tilde-like mark rather than a hyphen. Lucene also excludes the vertical dash presentation forms, but that exclusion is moot, because NFKC_Casefold turns them into em and en dashes, which fold anyway.
- **Digits:** decimal and digit characters to `0`-`9` by their numeric value, and agreed to fold.
- **Kana voicing marks:** removing them is what Lucene does and what `Diacritic` implies, but it conflates distinct Japanese words. It could be kept by excluding U+3099 and U+309A from the removed set. Undecided.
- **CJK radicals, dingbat digits, Suzhou numerals:** no property covers them. NFKC_Casefold already folds the KangXi radicals block, so the supplement radicals are the gap.

### The shape: separate rules, with a preset that enables them all

A caller should be able to choose what is folded, with everything on by default. Boolean parameters on one fold were rejected: two outputs under one id would make a stored key impossible to re-derive. Each part is instead its own text rule, so the id lists exactly what ran and the resolver can rebuild it. A named preset enables them all:

- `diacritic.removed`: `Diacritic` characters removed, then recomposed. It is the alternative to `mark.removed`, so a policy cannot enable both. It leaves the kana voicing marks alone.
- A separate rule removes the kana voicing marks, so that choice is one switch rather than a variant of another rule.
- `dash.folded`: `Dash` and `Pd` characters to `-`, except U+2053.
- `digit.folded`: other scripts' decimal digits to `0`-`9`.
- Spaces likely need no rule of their own, since NFKC_Casefold already folds every space separator but U+1680.
- `TextPolicy.SearchFoldedU17` is the preset, run after `nfkc.casefold` in the fixed order every rule has.

**Defaults, agreed.** The preset enables:

- `nfkc.casefold`, `diacritic.removed`, `dash.folded` and `digit.folded`;
- the base-letter fold for `ø` and its kind, if that rule is built.

It leaves the kana voicing rule **off**. `が` and `か` are different words, and conflating them should be a deliberate choice, even though Lucene makes the opposite one. A caller who wants Lucene's behaviour adds the rule.

**Callers cannot add rules to a text policy, by design.** The rule set is closed, because a rule nobody named cannot be rebuilt from a stored id. The open extension point is `NormalizationStep` with combined resolvers. Another library can publish its own named, resolvable step, such as a Lucene port's `lucene.utr30.u17` running on `composeWith`. Not yet tested: whether a third-party step can sit inside a text chain rather than after it. Nothing stops two libraries choosing the same link name either, so a naming convention, such as prefixing with the publishing library's name, is worth documenting.

The new rules run between `mark.removed` and the keep-set rules. Ranks are internal and only the order shows in ids, so no existing id changes. The lint check's copy of the ranks has to follow.

**The space-ordering snag is resolved.** The space rules used to run before the normalization form, so a space NFKC produced was never collapsed. [ADR-0005](../decisions/ADR-0005-making-every-text-policy-idempotent.md) fixed this for every policy in `0.0.8`: the space rules run after a rule that creates or exposes whitespace, and the form runs again after rules that delete characters. The search rules inherit that. `diacritic.removed` deletes characters, so it belongs in the set the form re-runs after and the space rules move after.

### Rejected

- **Exact Lucene parity.** Its bytes depend on Lucene's data and Lucene's release cadence, and they belong with the Lucene port.
- **Collation keys as the output.** Opaque bytes tied to a locale tailoring cannot be a frozen, readable canonical form. Using DUCET *data* to derive a string mapping is a different thing and stays open.
- **General_Category `M` removal.** It breaks Indic scripts.

## Findings

**Measured:**

- The four property-defined parts of Lucene's fold reproduce from the pinned UCD exactly.
- A fold built from them alone covers all but 1,084 of the 13,449 code points Lucene's fold changes.
- What remains is hand-written data, led by 469 letters with no decomposition (`ø`, `đ`, `ł`, `æ`, `þ` and their kind).
- `Diacritic` removal turns `が` into `か` and `ゔ` into `う`.

**By argument, not measured:**

- No standard defines a search fold, so `search.folded` is this library's own definition, and the id must make clear it is not anybody else's.
- DUCET primary equivalence is the most standard source for the `ø` group and for scripts beyond Latin. Its fit has not been measured.

## Recommendation

**Build the search fold from Unicode-published data only, as separate rules with a preset that enables them all (see *The shape* above):**

- NFKC_Casefold, then `Diacritic` removal with recomposition, then dashes to `-`, space separators to a space, and other scripts' digits to `0`-`9`.
- Every part comes from the UCD that is already pinned, so it is versioned with the release in the id, `text.u17:search.folded`, like every other Unicode rule here.
- On today's numbers it folds 12,804 code points, against Lucene's 13,449.

**Before committing, measure the DUCET option for letters without a decomposition.** That one decision decides whether `Jørn` matches `Jorn`, and it is the difference between a fold users find correct and one they find half-done. If DUCET's primary equivalence covers that group without pulling in tailoring or contractions, add it as a fifth part. If it does not, ship without it and say so in the rule's documentation, rather than carrying a hand-written table.

**Still open:**

- whether kana voicing marks are removed;
- the DUCET measurement;
- the exact names of the preset and its rules, which become permanent once released.

**Outcome:** decided in [ADR-0006](../decisions/ADR-0006-folding-text-for-search.md) and built in `0.0.8`. The collation table supplied the `ø` group: ICU's root collator agrees with all 396 folds at primary strength, and a same-script guard keeps katakana from folding to hiragana.

**Not needed by the Lucene port.** That project has its own exact `ICUFoldingFilter`, and this fold is deliberately not that.
