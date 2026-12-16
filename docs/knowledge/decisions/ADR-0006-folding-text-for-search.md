# Folding text for search

ADR-0006 · 2026-12-16 · Status: accepted
Keywords: search key, accent insensitive, resume matches résumé, Jørn matches Jorn, SearchFoldedU17, search.folded, diacritic.removed, letter.folded, dash.folded, digit.folded, kana.unvoiced, DUCET, collation primary strength, why not ICUFoldingFilter, why not UTR #30, katakana hiragana

## Context

Callers need a search key: one frozen form under which text a person would call the same word is the same bytes. `résumé`, `RESUME` and `ｒｅｓｕｍｅ`, and `Jørn` and `Jorn`. No standard defines such a fold. [RAD-0002](../research/RAD-0002-folding-text-for-search.md) records the research: the withdrawn UTR #30, Lucene's `ICUFoldingFilter` built from it, the Unicode properties that reproduce most of it, and the measurements that settled each part. The exact Lucene fold was built here, then moved to the Lucene port that needs it, because its bytes are one engine family's editorial choice.

The fold had to be durable. Every part must come from data Unicode publishes and the suite already pins, so it is versioned with the release in its id like every other Unicode rule, and nothing in it is hand-written.

## Decision

**The search fold is five optional text rules and a preset that enables four of them.**

| Rule | Builder | What it does | Source |
| :--- | :--- | :--- | :--- |
| `letter.folded` | `foldLetters()` | A letter with no decomposition becomes the letters the Unicode Collation Algorithm treats it as at primary strength: `ø`→`o`, `đ`→`d`, `ł`→`l`, `æ`→`ae`, `ß`→`ss`. Case is kept, a fold never crosses scripts, and letters collation treats as their own (`þ`, `ı`, `ŋ`) are left alone. | `allkeys.txt`, the DUCET of UTS #10 |
| `diacritic.removed` | `removeDiacritics()` | Removes every `Diacritic` character after canonical decomposition, then recomposes. Kana voicing marks are kept. | `PropList.txt` |
| `kana.unvoiced` | `removeKanaVoicing()` | Removes the kana voicing marks: `が`→`か`. | fixed set of six code points |
| `dash.folded` | `foldDashes()` | `Dash` and `Pd` to `-`, except U+2053 SWUNG DASH. | `PropList.txt`, `UnicodeData.txt` |
| `digit.folded` | `foldDigits()` | Every decimal digit to `0`-`9` by its value. | `UnicodeData.txt` |

`TextPolicy.SearchFoldedU17` is `nfkc.casefold` with `letter.folded`, `diacritic.removed`, `dash.folded` and `digit.folded`. Its id is `text.u17:nfkc.casefold:letter.folded:diacritic.removed:dash.folded:digit.folded`. A caller who wants a different fold builds one from the same rules. Each combination has its own id, so every key stays re-derivable.

**The defaults, and why.**

- **Kana voicing is off.** `が` and `か` are different words, and conflating them should be a deliberate choice, although Lucene makes it.
- **Digits are on.** A search for `34` should find `٣٤`.
- **Dashes are on.** They change nothing but which dash was typed.
- **`letter.folded` is on.** `Jørn` not matching `Jorn` is the gap users notice most, and the collation table is the standard's own statement that they are the same letter when accents are ignored.

**`letter.folded` is the one judgement in this record.**

- *Why same-script only:* the DUCET also equates katakana with hiragana at primary strength. Folding one script into another is far beyond what a search key should do silently, so a fold whose letters are not in the source letter's script is dropped.
- *What it maps to:* the plain lowercase letter, or uppercase for an uppercase source, so the rule never changes case on its own.
- *What it covers:* 396 letters at Unicode 17, including Hebrew final forms and Greek final sigma, which collation also equates with their base letters. ICU's root collator agrees with every one at primary strength.

**The rules follow ADR-0005.** `diacritic.removed` and `kana.unvoiced` delete characters, so the space rules move after them and the form runs again after them. `letter.folded` runs before the case rules, which move after it in a policy that has both, because `ß`, which has no simple uppercase, folds to `ss`. Every combination is idempotent, which a JVM test checks across more than a thousand of them.

## Consequences

- **The suite now pins the Default Unicode Collation Element Table**, 2.3 MB, used for one table of 396 entries. A later Unicode release brings a later table, and its folds arrive with a new `text.u18` id, like every other change in Unicode data.
- **The fold is the suite's own definition, and the docs say so.** It is close to Lucene's and deliberately not equal to it. It leaves out Lucene's hand-written folds (the CJK supplement radicals, dingbat digits, IPA letters), so a caller needing Lucene's exact tokens uses the Lucene port.
- **Adding to the fold later is a new rule, never a change to these.** A rule's output is frozen like any policy's.

## Rejected

- **Lucene's `ICUFoldingFilter` exactly.** It carries hand-written third-party data on Lucene's release cadence, and it belongs with the Lucene port.
- **Removing every combining mark instead of `Diacritic`.** It deletes the vowel signs of the Indic scripts, which are part of the word.
- **A transliteration table for `ø`-like letters**, from Lucene or CLDR `Latin-ASCII`. Both are editorial or Latin-only, and the collation table is the standard that already covers every script.
- **One fold with boolean options.** A switch hidden from the id would give two outputs under one identity.
