# Making text policies fast without giving up idempotence

RAD-0003 · 2026-12-16
Keywords: normalizeText slow, text policy twice as slow, second pass, repeat until stable, fixed point cost, idempotence cost, performance regression 0.0.8, NFC quick check, ASCII fast path, allocation per rule
Measured against: `:unicode` at the 0.0.8 development head (commit `b3f3e1d`), JVM only, OpenJDK 26.0.2.1 on an Apple M5 Pro, 2026-12-16. Inputs: 1,000 strings built from 20 realistic samples (English, French, German, Scandinavian, Vietnamese, Greek, Russian, Japanese, Hindi, Hebrew, a soft hyphen, an em dash, an email address, digits, a ligature, a compatibility character). The best of 300 interleaved rounds was kept, after 100 rounds of warm-up. Native, JS and wasm were not measured.

## Question

[ADR-0005](../decisions/ADR-0005-making-every-text-policy-idempotent.md) made every text policy idempotent. Rules that undo earlier rules move after them, the normalization form re-runs after rules that disturb it, and a policy with more than one rule repeats its rules until the text stops changing. That last step costs a confirming second pass on every normalization. How much does it cost, and how can the guarantee be kept while paying less? Tracked in [#61](https://github.com/aughtone/aughtone-normalize/issues/61), for the release after 0.0.8.

## Trail

### What it costs

| Policy | `apply` | One pass | Ratio |
| :--- | ---: | ---: | ---: |
| `text.u17:nfc` | 225 ns | 225 ns | 1.00 |
| `text.u17:nfkc.casefold` | 426 ns | 425 ns | 1.00 |
| `text:space.trimmed:case.lower` | 342 ns | 172 ns | 1.99 |
| `text.u17:space.trimmed:case.folded:nfc` | 832 ns | 415 ns | 2.01 |
| `text.u17:nfkc:space.trimmed:space.collapsed` | 846 ns | 426 ns | 1.99 |
| `SearchFoldedU17` (5 rules) | 4,728 ns | 2,455 ns | 1.93 |

Single-rule policies never repeat. Every multi-rule policy pays almost exactly double. Over all 1,000 inputs, under every policy above, **the second pass changed nothing**: it is pure confirmation.

A first attempt that warmed up for 30 rounds and timed each policy in a separate block gave ratios of 1.84 for NFC and 2.96 for trim-lowercase. Both were artifacts of JIT order. Interleaving the two measurements and discarding the first hundred rounds removed them, and single-rule policies then measured 1.00, as they must.

### Where the cycles actually are

The repetition exists for one class of problem: a pair of rules where each can undo the other, so no order settles it. Every case the tests found so far needs **a case rule and a removal rule in the same policy**:

- full case folding can put back a combining mark a removal rule took away (`İ` folds to `i` and U+0307);
- removing a mark can expose a letter the case rule would have changed (`ΐ` has no simple uppercase, but the `ι` inside it does).

Everything else is settled in one pass by the reordering and by re-running the form. The evidence is an exhaustive test of every code point across those rule pairs, and a random test of every buildable rule combination. That is strong evidence; it is not a proof.

### Options

1. **Repeat only where a cycle is possible.** Repeat when the policy holds a case rule and `mark.removed` or `diacritic.removed`, and run once otherwise. This gives every policy in the table above except the search preset its single-pass cost back. The risk is a cycle not yet found. The mitigation is that the existing fuzz test, which checks `apply` for idempotence, would then be checking single-pass behaviour for every non-repeating configuration. A new cycle would fail the build rather than ship. Bytes cannot change, because a configuration that converges in one pass gives the same result with or without the confirming pass.
2. **Confirm cheaply instead of re-running.** During the first pass, record whether a rule that can feed a cycle changed anything: whether the removal rule removed something, or the case rule changed something after the removal. Run the second pass only then. This costs some flags and is invisible in bytes. It is more intricate than option 1, and it composes with it.
3. **Make the single pass cheaper.** Today every rule decodes the string into a list of boxed code points and builds a new string. `SearchFoldedU17` does that at least seven times, counting the decomposition and recomposition inside its rules. Three improvements would help:
   - carry one primitive code-point buffer through all the rules;
   - take an ASCII fast path, where most Unicode rules are the identity;
   - check the UAX #15 quick-check property (`NFC_QC`, `NFKC_QC`), which says when text is already in a form and normalization can be skipped.

   None of these changes bytes. They need the frozen corpora and the exhaustive tests as their guard.
4. **Rejected: drop the repetition and accept the known cycles.** That reopens the bug ADR-0005 closed.

## Findings

**Measured:**

- Multi-rule policies cost 1.93-2.01× their single-pass time on the JVM, and single-rule policies cost 1.00×.
- On realistic text the second pass changed nothing.
- The single pass of the search preset is about 2.5 µs per short string.

**By argument, not measured:**

- Every known cycle needs a case rule plus a removal rule.
- The per-rule string rebuilding dominates the single pass.
- Native, JS and wasm will show the same doubling, since the second pass is the same work.

## Recommendation

**Do options 1 and 3, in that order, in the release after 0.0.8.**

- **Option 1** is small and removes the doubling for nearly every policy callers actually build. The fuzz test then guards it.
- **Option 3** is the larger change and benefits every policy, single-rule ones included.
- **Option 2** is worth doing only if, after those, the search preset's remaining confirmation still matters.

Measure each against the table above, and add native and JS runs before claiming anything about them. None of this may change a canonical byte, and the frozen corpora are the test of that.
