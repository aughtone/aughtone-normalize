# Making every text policy idempotent

ADR-0005 · 2026-12-16 · Status: accepted
Keywords: normalizing twice gives a different result, normalizeText not idempotent, re-normalize stored value, trim before NFKC leaves a space, casefold then NFKC capitals, MHz, space.removed with alnum.only.spaced, rule order changed, policy id changed in 0.0.8, legacy text policy id, mark removal Hangul jamo

## Context

`normalizeText` promises that normalizing an already-normalized value returns it unchanged. That promise is what makes it safe to re-normalize a stored canonical value, or input that may already be canonical, and compare the result. Up to `0.0.7` it was false for many configurations a caller could build. Every text rule ran once, in a fixed order, and some rules undid the work of rules that ran before them:

- **The space rules ran before rules that create or expose whitespace.** NFKC turns U+00A8 DIAERESIS into a space and a combining mark, so `space.trimmed:nfkc` produced a leading space. Removing marks or default-ignorables can leave the spaces either side of them adjacent. Measured over every code point: 50 broke `space.trimmed:space.collapsed:nfkc`, 2,543 broke `space.trimmed:space.collapsed:nfd:mark.removed`, and 4,224 broke the same with `nfkc.casefold`.
- **A case rule ran before a compatibility form, which can produce capitals.** SQUARE MHZ becomes `MHz` under NFKC after the folding has already run. This broke between 656 and 816 code points per combination.
- **Rules that delete characters ran after the form, and nothing restored it.** What was either side of a deleted character can compose, as Hangul jamo do either side of a removed mark, or arrive out of canonical order, as two marks do either side of a removed soft hyphen. This applies to `mark.removed`, `space.removed` and the keep-set rules.
- **`space.removed` with `alnum.only.spaced`:** the keep-set stands a space in for each run of punctuation, and the next pass removes it.

Fixing any of these changes bytes. The suite's rule is that changed bytes must never travel under an unchanged identity, because a caller who stored a hash under an id must be able to re-derive it. There is a complication: a text policy is also a step inside other modules' chains (`username.basic:text.u17:…`), and a chain records only its base policy's version. So a policy version number cannot mark a step's change. Only the id can.

## Decision

**Every text policy is idempotent, and the id changes wherever the order a policy runs in changes.** The release is still in beta, which makes this the cheapest moment it will ever be.

- **The space rules run after the normalization form and mark removal,** just before the keep-set rules, in any policy that also holds `nfkc`, `nfkd`, `nfkc.casefold` or `mark.removed`. Elsewhere the two places give identical bytes, so the space rules stay first and those ids are untouched.
- **A case rule runs after the form** in a policy with `nfkc` or `nfkd`. With the canonical forms it stays first, since they produce nothing a case rule would change.
- **The form runs once more after every later rule that can leave text out of it:** a case rule, `mark.removed`, `space.removed` and the keep-set rules.
- **`space.removed` with `alnum.only.spaced` is refused** as `ContradictoryRules`.
- **A policy with more than one rule applies them again until the text stops changing**, capped at eight passes. The moves above make one pass enough nearly always, so the second pass usually only confirms it. What they cannot settle is a cycle that no order breaks. Full case folding puts back a combining mark a removal rule took away (`İ` folds to `i` and U+0307), and removing a mark can expose a letter the case rule would have changed (`ΐ` has no simple uppercase, but the `ι` inside it does). Running to a fixed point is how Unicode itself defines NFKC_Casefold. It makes idempotence a property of the construction rather than of an argument about every pair of rules.

Because an id lists rules in the order they run, the first two moves give the affected configurations new ids, such as `text.u17:nfkc:space.trimmed` and `text.u17:nfkc:case.folded`. That is exactly the set whose bytes changed. **Every id `0.0.7` could produce still resolves, to the bytes it was derived under.** Resolution rebuilds the old order and the single pass for an id that nothing builds any more. That covers both a reordered configuration and the now-refused pair. A rule published after `0.0.7` never had such an id, so that spelling is refused for it.

**Some configurations change bytes under an unchanged id:** those whose order did not move but which now run the form again or repeat to a fixed point, such as `text.u17:nfc:mark.removed` and `text.u17:case.upper:nfd:mark.removed`. The order did not change, so the id cannot. Only inputs whose old output was itself not idempotent are affected:
- a combining mark between Hangul jamo;
- marks separated by a deleted character;
- a precomposed letter with no simple case mapping, under a case rule and a removal rule.

This is recorded as Breaking. A policy rebuilt from a `0.0.7` id that nothing builds any more runs exactly once, as that release did.

## Consequences

- **The promise is now tested rather than asserted.** A JVM test runs every code point through every combination of a space rule with a whitespace-moving rule, and every case rule with each compatibility form. Another runs every buildable combination of the Unicode rules, over 400 of them, on random strings drawn from the characters that interact. A frozen corpus pins the new ids and bytes and the old ones on every target.
- **Callers building an affected configuration get a new id.** They must keep storing the id they stored, never translate it. Old values re-derive under the old id; new values are normalized under the new one. The two are different policies.
- **The rule order is no longer a single fixed list.** It depends on what else the policy holds. The lint check's copy of the order follows the same rule, and a policy written in the old order now gets the out-of-order warning, which is accurate.
- **A policy with more than one rule costs a second pass to confirm it is stable.** That is the price of idempotence by construction. A single-rule policy, such as `TextPolicy.NfcU17`, still runs once.
- **Future rules must declare what they disturb.** A rule that deletes characters after the form joins the set the form re-runs after. A rule that creates whitespace or capitals joins the set the space or case rules move after. The search rules of [ADR-0006](ADR-0006-folding-text-for-search.md) are built on this.

## Rejected

- **A policy version 2 for the changed configurations.** It cannot mark a text policy used as a step, because chains record only their base's version, so a stored chain could not tell old bytes from new.
- **Repeating the rules until the result stops changing, *instead of* reordering them.** It guarantees idempotence with no reasoning about order. But on its own it changes bytes under unchanged ids for every affected configuration, and gives up the property that an id says what ran and in what order. It is adopted only as the final step, after the reordering has given every configuration whose order changed a new id.
- **Documenting the exceptions instead of fixing them.** It leaves a promise that is false for common configurations, such as trimming before NFKC, and a search preset would have hit it constantly.
