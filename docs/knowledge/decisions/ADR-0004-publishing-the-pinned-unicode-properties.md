# Publishing the pinned Unicode properties

ADR-0004 · 2026-12-06 · Status: accepted · amended 2026-12-16, the pinned set grew
Keywords: is there a public isDefaultIgnorable, how do I read a Unicode property, general category lookup, bidi class lookup, why is the table internal, why does this return a String and not an enum, why no enum for general category, analysis surface, inspection API, property oracle, DefaultIgnorable, UNICODE_VERSION, detect do not repair, Trojan Source, zero width space

## Context

The suite pins eighteen Unicode properties from UCD 17.0.0 by the [ADR-0002](ADR-0002-generating-the-unicode-tables.md) generator, and until now kept every one of them `internal`. A consumer needing any of these answers had to carry the same UCD data again and process it again in a second library, while a pinned, checksum-verified and tested copy sat here.

That is waste, and the maintainer's decision was that it should stop: this library already knows what these values are and already cares about them, so it should offer a facility for others to use them. The question this record answers is not *whether* but **which properties, in what shape** — because answering that once is cheaper than answering it eighteen times, each instance setting a precedent the next has to live with.

**The suite's every other output is a frozen canonical form under a policy id.** A property query is not that: it has no output to freeze and mints no identity. So the real tension is that publishing one makes this library a Unicode property oracle as well as a normalizer, and the next request is for another property. The rule below is what stops that from being decided case by case by whoever happens to be holding the request.

**Three constraints were already settled elsewhere and are not reopened here.** Where a table lives is [ADR-0003](ADR-0003-bundling-modules-by-weight.md): a table needed by more than one module lives in `:unicode`, one needed by exactly one lives in that module — so a query surface is distributed across the modules that own the tables, never gathered into a new coordinate. What a caller *carries* is ADR-0003's amendment: *"carrying is what the toolchain cannot strip, not what appears in a POM"* — the tables are `by lazy`, so unreferenced ones are removed by dead-code elimination on JS and wasm, by R8 on Android, and never loaded on the JVM. And the epoch is already in the data: every generated object declares `const val UNICODE_VERSION`.

**One fact that earlier write-ups of this question got wrong.** It was asserted that the encoded strings and `RangeTable` are internal, as a state to be preserved. `RangeTable` is not internal and was not when that was written: it is public in `:unicode` behind `@RequiresOptIn(InternalNormalizeApi, level = ERROR)`, alongside `UnicodeProperties`, which already exposes `combiningClass`, `isVirama`, `bidiClass`, `pairedBracket` and `mirrorGlyph`. So a caller willing to write the opt-in can already decode a pinned table. The *encoded strings* are genuinely internal, the generated objects being `internal object`. The opt-in's own documentation says what that status means — nothing marked with it carries the suite's stability promise, and a caller who opts in is choosing to track this repository rather than its published contract. That is the right home for a precedent and the wrong foundation for a security gate, which is the distinction this record has to keep.

## Decision

**A pinned property becomes public when a caller can act on the answer without reimplementing one of our algorithms. It stays internal when its only use is inside an algorithm we already expose.**

`defaultIgnorable` passes: a caller can refuse, flag or report on the answer, and nothing about doing so duplicates normalization. `compositionExclusions` fails: it means nothing outside an NFC implementation, and a caller holding it is building the thing this library already is.

**The surface is demand-driven, not inventory-driven.** A property becomes public because a consumer asked for it and the rule admits it — not because the generator happens to pin it. The pinned set exists to serve this suite's normalizers, so it is not the right public surface by default, and an inventory-driven API would be eighteen stability obligations taken on speculatively. This also settles what the generator answers to: it still pins what the normalizers need, and a property it does not already pin is a separate decision with its own cost rather than an automatic consequence of a request.

### The query vocabulary

**A membership property** — one whose answer is yes or no — gets three entry points and a hit type, as shipped for `Default_Ignorable_Code_Point`:

- `operator fun contains(codePoint: Int): Boolean`, so both `codePoint in Property` and `Property.contains(codePoint)` read naturally. It takes a code point and not a `Char`, because half a surrogate pair is not a member of anything.
- `fun isPresentIn(value: String): Boolean`, short-circuiting at the first hit and allocating nothing. The clean path is almost all text, and a caller should not pay for detail it will not read.
- `fun occurrencesIn(value: String): List<Occurrence>`, each hit **pairing the code point with its UTF-16 index** in one value.

**The pairing is the part that generalises, so the reasoning is recorded rather than the shape alone.** A code point alone cannot say where, and the same one often occurs twice. An index alone makes every caller decode the surrogate pair again. Two parallel lists can drift out of step at exactly the moment the caller is already reporting a fault. A supplementary member is therefore reported once, with the index of its leading surrogate and its whole code point, so slicing the reported span returns exactly the character found.

**An occurrence localises content**, and a caller whose paths are deliberately value-blind must be able to avoid it: the index says where in the input something sits, which narrows a sensitive value for whoever reads the log. The membership test and the short-circuiting check carry no position, so they serve that caller, and every doc comment for a finder says so.

**A valued property** — one whose answer is a category, class or mapping — gets a lookup returning the UCD's own spelling as a `String`, and a `null` or a documented default where the property has no value for a code point.

### Valued properties return strings, not enums

**Rejected: an enum per Unicode property.** It is the type-safe option and it was the tempting one. It is rejected because the stability obligation does not fit the data: Unicode adds general categories, bidi classes and joining types between releases, and every addition is a new enum constant, which silently breaks every exhaustive `when` a consumer wrote. The library would then face a choice it should never have to make — withhold the new Unicode value, or ship a breaking change in a patch release whose only content is a data refresh. A data refresh must never be a source-breaking event, because the whole point of pinning the data here is that consumers can take ours and stop carrying their own.

Returning the UCD's spelling has no such problem, and it is also **already the shipped precedent**: `UnicodeProperties.bidiClass(codePoint)` returns `"L"` and its siblings as strings today. Choosing enums now would mean contradicting shipped code to buy type safety that expires at the next UCD release.

The cost is real and accepted: a caller comparing against `"Lu"` gets no compiler help and a typo is a silent mismatch. A caller who wants an enum can map the string to one of its own, where it owns the exhaustiveness decision and the breaking change — which is the right place for both.

### What stays internal regardless of the rule

**The encoded table strings.** Each property is an encoded string — `first-last:value` entries joined by `;` — and publishing those would freeze a private format as a public contract. Whatever ships is a decoded query. This is not a stylistic preference: the encoding is chosen for size and is expected to change.

**No new ungated surface beyond what a decided property needs,** and nothing moves from `@RequiresOptIn` to stable without a decision to do so. `RangeTable` and `UnicodeProperties` stay where they are, opt-in, which is neither a promise nor a secret.

### A query never repairs

**An analysis surface detects and refuses. It does not clean, strip or fold, and nothing here ever does so in the same pass as a decision.** This is the one rule in this record that is about security rather than API shape, and it is why no property query ships a strip operation.

The reason is that for this class of problem the repair *is* the vulnerability. `／etc/passwd` written with a fullwidth solidus is inert text until NFKC turns it into `/etc/passwd`. `rm<ZWSP>-rf` is not a command until the zero-width space is stripped. A caller inspecting text before executing, dialling or resolving it wants to know and stop, and a library that helpfully produces the cleaned-up string has manufactured the dangerous value and handed it over with the refusal already passed. A rewriting rule would also mint a policy id, which is a larger commitment than a query — but the security argument stands on its own and applies even where the identity argument does not.

## The pinned properties against the rule

Listed in full so there is no silent subset. There were eighteen when this was decided; the rows after `generalCategoryMarks` were pinned later, and each was dispositioned against the same rule when it arrived. "Deferred" means the rule admits it but no consumer has asked; it becomes an issue when one does.

| Module | Object | Property | Disposition |
| :--- | :--- | :--- | :--- |
| `:confusables` | `ConfusableTables` | `defaultIgnorable` | **Public** — `DefaultIgnorable`, #46 |
| `:confusables` | `ConfusableTables` | `confusableMappings` | Internal — reachable only as a skeleton, which is an equivalence between two strings and not a property of one; exposing the raw mapping invites it to be read as a verdict |
| `:unicode` | `TextTables` | `generalCategories` | Deferred — passes the rule, valued, no request yet |
| `:unicode` | `TextTables` | `whiteSpace` | Deferred — passes the rule, membership |
| `:unicode` | `TextTables` | `controls` | Deferred — passes the rule, membership |
| `:unicode` | `TextTables` | `caseFolding` | Internal — a mapping whose use is case-insensitive comparison, which the text rules already expose |
| `:unicode` | `TextTables` | `simpleLowercase` | Internal — as `caseFolding` |
| `:unicode` | `TextTables` | `simpleUppercase` | Internal — as `caseFolding` |
| `:unicode` | `CharacterProperties` | `bidiClasses` | **Public behind the opt-in today** via `UnicodeProperties.bidiClass`; a stable surface is a decision not yet taken |
| `:unicode` | `CharacterProperties` | `bidiBrackets` | Opt-in today via `UnicodeProperties.pairedBracket`; otherwise internal — its use is inside the bidirectional algorithm |
| `:unicode` | `CharacterProperties` | `bidiMirroring` | Opt-in today via `UnicodeProperties.mirrorGlyph`; otherwise internal — as `bidiBrackets` |
| `:unicode` | `NormalizationTables` | `combiningClasses` | Opt-in today via `UnicodeProperties.combiningClass`; passes the rule, since a caller can act on "is this a combining mark" without reimplementing anything |
| `:unicode` | `NormalizationTables` | `canonicalDecompositions` | Internal — fails the rule; its only use is an algorithm we expose as NFC and NFD |
| `:unicode` | `NormalizationTables` | `compatibilityDecompositions` | Internal — fails the rule, as `canonicalDecompositions`. A caller wanting to know whether NFKC would fold a character structurally is asking a real question, but the answer is a comparison against our own output, not a table read |
| `:unicode` | `NormalizationTables` | `compositionExclusions` | Internal — the clearest failure of the rule; meaningless outside an NFC implementation |
| `:ubilibet` | `IdnaTables` | `idnaMappings` | Deferred — passes the rule for status, valued; the mapping itself is UTS-46 processing, which `:ubilibet` exposes |
| `:ubilibet` | `IdnaTables` | `joiningTypes` | Internal — its use is inside UTS-46 bidi and ZWJ validation |
| `:ubilibet` | `IdnaTables` | `generalCategoryMarks` | Internal — a derived subset of `generalCategories`, which is the property a caller would want |
| `:unicode` | `ScriptTables` | `scripts` | **Public** — `UnicodeScript.of`, #59. The first valued property on a stable surface: it returns the long name as `Scripts.txt` spells it, a `String` |
| `:unicode` | `ScriptTables` | `scriptExtensions` | **Public** — `UnicodeScript.extensionsOf`, #59, as a set of long names |
| `:unicode` | `ScriptTables` | `scriptAliases` | **Public** — `UnicodeScript.shortNameOf`, #59: the ISO 15924 spelling of a long name, which `ScriptExtensions.txt` and ICU's `UScript` both use |
| `:unicode` | `TextTables` | `nfkcCasefold` | Internal — reachable as the `nfkc.casefold` text rule, #57; the table is that rule's mapping and nothing else |

## Consequences

**A membership property is now ordinary agent work.** The rule, the vocabulary, the module placement, the epoch handling and the no-repair constraint are all settled here, so a request for one is an implementation with a precedent rather than a design question. A *valued* property is the first of its kind and should be reviewed when it arrives, because the string decision above has not yet been exercised on a stable surface.

**The epoch moves, and that is a documented property of the surface rather than a defect.** A query reads `UNICODE_VERSION` from the table it answers from, and a later release of this library answers from later Unicode data — a code point that was not a member can become one. This is the opposite of a policy, where `skeleton.u17` names its release precisely so its bytes never move, and the difference has to be stated at every query, because a caller meeting a query first will reasonably assume the suite's usual guarantee. A caller needing an answer stable across upgrades records `UNICODE_VERSION` beside whatever it derived and compares it.

**A published property is a wider set than its name suggests, and saying so is part of shipping it.** `Default_Ignorable_Code_Point` is the worked example: three of its ranges carry text people legitimately type — the variation selectors in emoji presentation sequences, the tag characters that spell flag sequences, and the selectors Japanese ideographic variation sequences use — so a gate refusing any member refuses ordinary emoji and some ordinary Japanese. The doc comment names them, and a test asserts it, so the warning cannot quietly become false. Every later property gets the same treatment: what the predicate actually covers is the library's business, and composing a narrower policy is the caller's.

**The suite accepts being a property oracle for a bounded set.** That is the real cost of this record. The mitigation is the rule and the demand-driven scope rather than a promise to be careful: an inventory-driven surface would be eighteen stability obligations, and a case-by-case one would be eighteen inconsistent precedents.

**Rejected: keeping everything internal and letting consumers carry their own UCD data.** The status quo, and it is coherent — the suite would publish only frozen canonical forms, one kind of thing. It is rejected because the duplication is real, it is already happening, and a second hand-rolled copy of a Unicode property is both a maintenance cost and a correctness risk that this library is better placed to carry.

**Rejected: a new module for the analysis surface.** It would give the oracle its own coordinate and keep the normalizers clean. ADR-0003 already decides against it: the tables live where they are needed, a caller referencing one query ships one table, and a gathering module would make every caller depend on every table to get one answer.

**Rejected: a shared vocabulary type in `:common`.** A result or epoch type in `:common` would stop the three modules' query surfaces drifting, which is a genuine risk. It is rejected for now because there is one property published and nothing to unify yet, and a contract in `:common` is the hardest thing in the suite to change later. Revisit when a second module publishes a property, which is the point at which drift becomes observable rather than hypothetical.
