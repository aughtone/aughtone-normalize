# Aught One Normalize

[![Maven Central](https://img.shields.io/maven-central/v/io.github.aughtone.normalize/common.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.aughtone.normalize/common)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

Kotlin Multiplatform normalization suite — deterministic, byte-stable canonical forms for hashing and matching identifiers and text.

The point is one property: **the same input produces the same canonical bytes, on any platform, at any time.** If you hash a value into a token and throw the original away — blind tokenization, contact discovery, breach-safe matching — a one-byte difference between two platforms is not a degraded match, it is an undetectable miss. This library exists to make that impossible.

It works just as well for ordinary normalization (search keys, dedupe, display) through the same interface.

> [!WARNING]
> **This suite is alpha (`0.0.x`), and its shape is still being worked out.** Policy ids, constant names and module boundaries may change between releases, and some changes will be breaking. Each one is listed in the [changelog](CHANGELOG.md). Once a release is published, a policy's canonical bytes never change in place. What may change during alpha is which policies exist and what they are called. Before you store a token derived under a policy, check the changelog for the release you depend on, and do not treat an id from an unreleased design as final.

## 📦 Modules

Every normalizer in the roster is built: email, credit-card/PAN, IBAN, IPv4, IPv6 and networks, MAC addresses, UUIDs and usernames in `:quodlibet`; configurable text normalization in `:unicode`; hostnames, domains and URLs in `:ubilibet`; UTS-39 skeletons in `:confusables`; and phone numbers in `:phone`.

| Module | Coordinate | What it does |
|---|---|---|
| `:quodlibet` | `io.github.aughtone.normalize:quodlibet` | every normalizer that carries no lookup table of its own: email and its pieces, credit-card/PAN, IBAN, IPv4, IPv6 and networks, MAC addresses, UUIDs and usernames, each with named frozen policies and typed, value-free errors. It depends on `:ubilibet`, because an address's domain is normalized as a domain — a caller touching no domain ships none of those tables |
| `:unicode` | `io.github.aughtone.normalize:unicode` | configurable text normalization — trim, spaces, case, case folding, NFC/NFD/NFKC/NFKD, NFKC_Casefold, a search key — over ASCII or against tables frozen from a pinned Unicode release, never the platform's; its Android artifact bundles a lint check for rules written out of order |
| `:ubilibet` | `io.github.aughtone.normalize:ubilibet` | every hostname and domain, ASCII included, under UTS-46 with Punycode, URLs, and validating ToUnicode for display — the full IDNA conformance suite passes on every target |
| `:confusables` | `io.github.aughtone.normalize:confusables` | UTS-39 skeletons for spoof detection, including the bidirectional algorithm the standard defines them through, and a query for invisible characters — zero-width spaces, bidi overrides, tag characters |
| `:phone` | `io.github.aughtone.normalize:phone` | phone numbers to E.164, with the region on the policy so a country code is never guessed |
| `:common` | `io.github.aughtone.normalize:common` | the shared `Normalized` contract, the policy identity grammar, and resolution of a stored id back to its policy |

## 📥 Installation

Each module is its own coordinate: depend on the normalizers you use and you carry nothing else. Every module exposes `:common` transitively, and `:ubilibet` and `:confusables` bring `:unicode` with them, so you never name those yourself.

The example below installs `:quodlibet`, which is the table-free bundle — email, PAN, IBAN, IP addresses and networks, MAC addresses, UUIDs and usernames. Swap or add coordinates from the table above for the rest.

**Moving from `0.0.1`?** The email normalizer was published as `io.github.aughtone.normalize:email:0.0.1` and now lives in `:quodlibet`. Change the coordinate; nothing else moves. The package, every type name, the canonical output and the policy versions are unchanged, so no stored value is affected. The relaxed email policy has since been renamed twice: `EmailPolicy.Lenient` (`email.lenient`) became `ByteStableV1Lenient` (`email.byte-stable+lenient`) in `0.0.2`, and in `0.0.3` it is `ByteStableV1Subaddressed` (`email.byte-stable+subaddressed`), because it keeps the `+`-subaddress rather than relaxing a rule. Its bytes never changed; only the name and id did. `email:0.0.1` stays on Maven Central.

**Moving from `0.0.3`?** **Every policy id changes**, and no canonical bytes do. Links now join with `:` instead of `+`, names carry no hyphens, and a link that acts on the value reads `<subject>.<what was done>`: `text.u17+trim+casefold+nfc` becomes `text.u17:space.trimmed:case.folded:nfc`, and `ipv4.dotted-quad+block-24` becomes `ipv4.quad.dotted:block.24`. Email is the one behaviour change: the base now **keeps** the `+`-subaddress, and removing it is the option `email:subaddress.removed`. A stored `0.0.3` id no longer resolves, deliberately — it fails rather than quietly resolving to something else. The [changelog](CHANGELOG.md) lists every rename.

Four more things move in `0.0.4`, and only the first changes bytes. **Whitespace is trimmed more widely**: a no-break space or a byte-order mark around an address or a username is now removed, where it used to end up inside the canonical — so an address pasted out of a formatted page and the same address typed by hand finally produce one token. **A phone extension is refused rather than folded into the number**, which widens what the phone policies reject: `+43 1 58058-0` and its typographic-dash spellings fail instead of returning a different, valid-looking number. **`:quodlibet` now depends on `:ubilibet`**, because an address's domain is normalized as a domain; a consumer that touches no domain ships none of the IDNA tables. And **`iosX64` is no longer published** — Apple silicon simulators use `iosSimulatorArm64`, which is unchanged.

**Moving from `0.0.4`?** Two things change and **no canonical bytes do**. `Outcome`'s accessors follow `kotlin.Result` now — `dataOrNull()` is `getOrNull()`, `dataOrThrow()` is `getOrThrow()`, `dataOrElse { }` is `getOrElse { }` — and the old names are gone rather than deprecated, so a caller sees unresolved references rather than warnings. The one thing the compiler will not catch: a failure callback now receives the `Throwable` itself, whose `message` is nullable, so `it.message` keeps compiling and starts writing `null`; use `it.message ?: it.toString()`. Separately, `ExtensionPolicy.forRegion(region)` writes `phone.extension:region.ca` where it used to write `phone.extension` — it shared an identity with `ExtensionPolicy.E164`, which accepts different input. A stored extension's own bytes are unaffected.

**Moving from `0.0.5`?** One thing changes behaviour, in `:phone`, and **no canonical bytes do**. `PhoneNormalizationError.ExtensionNotSupported` is now `PostDialNotSupported`, and `#`, `,` and `;` are no longer read as an extension marker — they introduce a dialling instruction, which may or may not be an extension. `normalizePhone` refused all three before and still does, under the new name. What changes is `normalizePhoneWithExtension`: `+1 212 555 0123,4` used to return extension `4`, and now refuses, as does a dangling `#` or `,`. A `when` over the error names will stop compiling, which is the change announcing itself; the refusals that used to be acceptances will not. `0.0.6` also added the `removeMarks()` and `keepAlnum()` text rules and a `normalizePhoneWithExtension` overload taking the number and extension separately, none of which moves an existing policy.

**Moving from `0.0.6`?** Nothing you call changes and **no canonical bytes do**, but **which phone numbers a policy accepts can**. The libphonenumber metadata moves to 9.0.45, and validity is part of what `:phone` asks: a number in a range a region has since retired is now refused by a strict policy where it used to be accepted, and the trailing-group guard can stop firing for the same reason, so a lenient policy can accept input it used to refuse as an ambiguous extension — `+263 1312345-6` is now `+26313123456`. Every token you already stored is still correct and still matches, which is why no policy version moves. If you store tokens derived from raw phone input, prefer the strict policies and re-check anything you re-read. Everything else in `0.0.7` is additive: a public `DefaultIgnorable` query in `:confusables` for finding invisible characters, and a Windows native target, `mingwX64`, in every module.

**Moving from `0.0.7`?** Every text policy is now idempotent - normalizing a normalized value returns it unchanged - and fixing that changes some ids and, for a narrow set of inputs, some bytes:

- **Some text policy ids change.** A text policy that combines a space rule with `nfkc`, `nfkd` or `removeMarks`, or a case rule with `nfkc` or `nfkd`, gets a new id, because its rules now run in a different order: `text.u17:space.trimmed:nfkc` is now `text.u17:nfkc:space.trimmed`. **Keep the id you stored.** Every id `0.0.7` could produce still resolves to exactly the bytes it was derived under. Normalize new values under the new id, and never rewrite a stored id into the new spelling.
- **Some outputs change under an unchanged id,** only for input whose old output was not idempotent: a combining mark between Hangul jamo, marks separated by a deleted character, or a precomposed letter with no simple case mapping under a case rule and a removal rule.
- **A few inputs are now refused:**
  - `removeSpace()` with `keepAlnumSpaced()`;
  - a URL host holding a colon outside an IPv6 literal;
  - a phone number with its national prefix written twice, such as `+43 001 58058-0`.

  No accepted URL's or number's bytes change.
- **The IPv6 policies with `ipv4.mapped` or `ipv4.nat64` now accept the dotted quad they write.**
- **A text policy with more than one rule takes about twice as long,** because it confirms its result is stable. [#61](https://github.com/aughtone/aughtone-normalize/issues/61) tracks getting that back.

New in this release: `nfkc.casefold`, the search key `SearchFoldedU17`, and `UnicodeScript`. See the changelog for the rest.

```kotlin
// build.gradle.kts
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("io.github.aughtone.normalize:quodlibet:0.0.8")
        }
    }
}
```

Or with a version catalog:

```toml
# gradle/libs.versions.toml
[versions]
aughtone-normalize = "0.0.8"

[libraries]
aughtone-normalize-quodlibet = { module = "io.github.aughtone.normalize:quodlibet", version.ref = "aughtone-normalize" }
```

**Targets:** JVM, Android, iOS (`arm64`, `simulatorArm64`), macOS (`arm64`), Windows (`mingwX64`), JS (browser), wasmJs (browser), Linux (`x64`, `arm64`).

**Toolchain:** built with Kotlin 2.5.0, Gradle 9.9.3 and AGP 9.5.3, against Android `compileSdk` 37.2 with `minSdk` 17, on a JDK 17 toolchain. The Unicode data is pinned separately at 17.0.0 and does not move with the toolchain — see [ADR-0002](docs/knowledge/decisions/ADR-0002-generating-the-unicode-tables.md).

## 🤖 Guidance for coding agents

Every published module carries a **dependency skill** — a `SKILL.md` written for the agents of the people who depend on it, shipped inside the module's own sources jar at `commonMain/skills/` rather than hosted anywhere. An agent that resolves `io.github.aughtone.normalize:quodlibet` reads the guidance for exactly the version it resolved: what the module is for, the two or three patterns that cover most callers, the traps that compile and are wrong, and every rename with the release it happened in. They live at `<module>/src/commonMain/skills/io-github-aughtone-normalize-<module>/SKILL.md` and follow the [Agent Skills specification](https://agentskills.io/specification) and [what a dependency skill contains](https://github.com/dependencyskills/dependencyskills/blob/master/spec/content.md).

They exist because an agent writing against this suite already believes it knows it, and what it knows is averaged over every version it was trained on. During alpha that is exactly wrong: policy ids have been respelled twice and the email default has flipped. A skill is the one place the library's own authors get to contradict a confident wrong answer, for the version in front of it.

## ⚖️ What is stable, and what is not

These are deliberately different promises, and the distinction matters more here than in most libraries:

- **A published policy's output is frozen forever.** `EmailPolicy.Address` (id `email`, version 1) will produce the same bytes for the same input in every future release. A rules change mints a *new* policy version; it is never an in-place improvement, because that would orphan every token already derived under the old one. Store `policyId` and `policyVersion` beside anything you derive.
- **Except that which phone numbers a policy *accepts* follows the phonenumber metadata.** Validity is part of what `:phone` asks, and every metadata refresh moves it, so a refresh can turn an accepted input into a refused one or the reverse. It never changes the bytes written for an input accepted in both releases, so a stored token stays correct and keeps matching, and no policy version moves for it; each such change is listed as breaking in the changelog. If you re-derive tokens from raw phone input, record `PhoneNumberUtil.metadataVersion` beside them.
- **The Kotlin API is not stable yet.** At `0.0.x` names and signatures may still move. Pin an exact version.

## 📚 Documentation

Start at [docs/README.md](docs/README.md), which explains how the documentation is organized. The knowledge base itself lives in [docs/knowledge/](docs/knowledge/):

- 📐 [Specifications](docs/knowledge/specifications/): how the suite is built and the standards it is held to.
- 🧭 [Architecture Decision Records](docs/knowledge/decisions/): hard-to-reverse choices and why the alternatives lost.
- 🔬 [Research](docs/knowledge/research/): investigations and designs still being worked out.
- 📖 [Developer Guides](docs/knowledge/guides/): building, extending and releasing this project.
- 📌 [Reference](docs/knowledge/reference/): settled facts kept close, including what this suite has decided not to build.
- 📜 [Changelog](CHANGELOG.md): history of changes and release notes.

Work is tracked as issues rather than documents — see [WORKFLOW.md](WORKFLOW.md).

## 🚀 Quick Usage

### Email Normalization (`:quodlibet`)
```kotlin
import io.github.aughtone.normalize.email.normalizeEmail
import io.github.aughtone.normalize.email.EmailPolicy
normalizeEmail(value, EmailPolicy.Address)
    .onSuccess { normalized ->
        // the hash is stable across platforms and builds; keep the policy identity beside it
        store(hash(normalized.canonical), normalized.policyId, normalized.policyVersion)
    }
    .onFailure { error -> log(error) }   // a typed, value-free EmailNormalizationError

// or, where a failure needs no handling of its own
val canonical: String? = normalizeEmail(value, EmailPolicy.Address).getOrNull()?.canonical
```

**The base keeps the `+`-subaddress**, because some mail systems treat it as part of an account and no domain can be asked which behaviour it has. `EmailPolicy.SubaddressRemoved` (`email:subaddress.removed`) removes it, for a caller who knows the provider treats it as a tag.

To match on both, read them from one parse: `normalizeEmailWithSubaddress(value, EmailSubaddressPolicy.V1)` returns the mailbox, byte-identical to `normalizeEmail` under `SubaddressRemoved`, and the subaddress (`tag` for `user+tag@example.com`, `null` without a `+`). The subaddress carries its own id, `email.subaddress`, so a stored tag token records what it is.

**For every piece at once, `normalizeEmailParts(value, emailPolicy, domainPolicy)`** returns the mailbox, the local part (`email.local`), the domain and the subaddress from one reading. Use it instead of splitting the canonical string by hand: a hand-split piece records no policy, so nothing says which reading produced the token. The local part keeps its subaddress whatever the policy does with it.

**The domain is a domain.** It comes back normalized by `normalizeDomain` under the `DomainPolicy` you pass, carrying `domain.ascii.u17` — the same identity and the same bytes as a domain read from a URL or a block list, so the tokens match. `user@Bücher.Example` and `user@XN--BCHER-KVA.example` both give `xn--bcher-kva.example`. There is deliberately no email-flavoured domain identity: two readings of one concept would agree on every ASCII domain and diverge on the rest, which is a silent mismatch rather than a choice.

It is an `Outcome`, because an address can be valid while its domain is not one — `user@[192.0.2.1]` carries an address literal, and a label can fail a UTS-46 check the address carried happily. The address still reads; the domain says why it has no token.

Provider rules — collapsing dots, removing a tag only on domains known to support them — stay with you; this hands you the pieces to apply them to.

### Text Normalization (`:unicode`)
```kotlin
import io.github.aughtone.normalize.unicode.TextPolicy
import io.github.aughtone.normalize.unicode.UnicodeRelease
import io.github.aughtone.normalize.unicode.normalizeText

// ASCII rules only: text:space.trimmed:case.lower. Names no Unicode release, so it never goes stale.
val field = TextPolicy { ascii { trim(); lowercase() } }

// Unicode rules against frozen Unicode 17 data: text.u17:space.trimmed:case.folded:nfc
val caseless = TextPolicy(UnicodeRelease.U17) { unicode { trim(); casefold(); nfc() } }

normalizeText(value, caseless)
    .onSuccess { normalized -> store(normalized.canonical, normalized.policyId, normalized.policyVersion) }
    .onFailure { error -> log(error) }          // a typed, value-free TextNormalizationError
```

`normalizeText` is one configurable normalizer for general text fields. The rules are `stripControl`, `trim`, `collapseSpace`, `removeSpace`, `lowercase`, `uppercase`, `casefold`, the four normalization forms and `nfkcCasefold`, `removeMarks`, the search rules (`foldLetters`, `removeDiacritics`, `removeKanaVoicing`, `foldDashes`, `foldDigits`), `keepAlnum` with its spacing alternative `keepAlnumSpaced`, and `nonEmpty`, and each runs over the character set of the block it sits in: `ascii { }` touches only ASCII, `unicode { }` uses tables frozen from the named Unicode release and shipped with the library, never the platform's. A new OS release cannot change what your application produces, and a new Unicode release is a new policy (`text.u18…`), never a changed one.

**Rules always run in one fixed order** — strip control characters, trim, spaces, case, normalization form, remove combining marks, keep only letters and digits, then the non-empty check — however you write them, so the same rules always produce the same bytes and one configuration has one id. Two moves keep every policy idempotent, so normalizing a normalized value never changes it. The space rules run after the normalization form and mark removal when the policy holds `nfkc`, `nfkd`, `nfkcCasefold` or `removeMarks`, which can create or expose whitespace: `text.u17:nfkc:space.trimmed`. A case rule runs after `nfkc` or `nfkd`, which can produce capitals: `text.u17:nfkc:case.folded`. The form also runs again after any later rule that deletes characters or changes case, and `removeSpace` cannot be combined with `keepAlnumSpaced`. Writing them in a different order still works, and is reported two ways: at runtime through `policy.warnings` and `TextPolicy.warningHandler` (printed by default, replaceable or silenceable), and in the editor by the `TextPolicyRuleOrder` lint check that ships inside the `:unicode` Android artifact. The lint check needs no setup in a build with an Android target, where Android Studio underlines the builder and `./gradlew lint` reports it; JVM-only, iOS and web builds get the runtime warning.

The id states the Unicode release once and only when a rule uses it: `text:space.trimmed:case.lower` is all ASCII, `text.u17:space.trimmed:case.lower.ascii` marks the one ASCII rule inside a Unicode policy. `NfkcU17`, `NfkdU17` and the `nfkc`/`nfkd` rules are deliberately lossy — a ligature becomes its letters and cannot be turned back — so they are for search, not for a token you expect to round-trip. `NfkcCasefoldU17` (`text.u17:nfkc.casefold`) goes one step further for a search key: it is the Unicode NFKC_Casefold mapping, which folds compatibility forms and case and removes default-ignorable characters such as a soft hyphen or a zero-width joiner, in one step. It matches ICU's `nfkc_cf` normalizer at the same Unicode release, and it is not the same as `casefold()` followed by `nfkc()`, which keeps those invisible characters and leaves a capital that only appears after compatibility folding, such as `ᴬ` becoming `A`.

**`TextPolicy.SearchFoldedU17` is a search key** - `résumé`, `RESUME` and `ｒｅｓｕｍｅ` are `resume`, `Jørn` is `jorn`, `Straße` is `strasse`, and `a—b` is `a-b`. It is NFKC_Casefold plus four rules, each of which can be left out or used on its own:
- `foldLetters()` folds `ø`, `đ`, `ł` and `æ` to the letters the Unicode Collation Algorithm treats them as;
- `removeDiacritics()` removes the Unicode `Diacritic` characters, keeping the vowel signs of the Indic scripts;
- `foldDashes()` folds dashes to `-`;
- `foldDigits()` folds every script's digits to `0`-`9`.

Kana voicing marks are kept unless you add `removeKanaVoicing()`. Every part is derived from pinned Unicode data, and no standard defines a search fold, so this one is the suite's own - see [ADR-0006](docs/knowledge/decisions/ADR-0006-folding-text-for-search.md). It is lossy by design: an index key, never a stored value. Named presets such as `TextPolicy.NfcU17`, `TrimLowercase` and `CaselessU17` are conveniences for common configurations, nothing more.

This is not an identifier normalizer: emails, domains, phone numbers and handles have their own.

**Which script a character belongs to is a query, not a rule.** `UnicodeScript` answers from the pinned `Script` and `Script_Extensions` properties, mints no id and rewrites nothing. `UnicodeScript.of(0x0627)` is `"Arabic"`, `extensionsOf(0x30FC)` is `{"Hiragana", "Katakana"}`, and `shortNameOf("Arabic")` is `"Arab"`. Names are the Unicode data's own spelling, as strings rather than an enum, so a new script in a later release breaks no `when`. Like every query here, the answers track the Unicode release the library carries rather than staying frozen, so record `UnicodeScript.UNICODE_VERSION` beside anything you derive from them.

### IP Addresses and Networks (`:quodlibet`)
```kotlin
import io.github.aughtone.normalize.ipv4.Ipv4Policy
import io.github.aughtone.normalize.ipv4.block
import io.github.aughtone.normalize.ipv4.cidr
import io.github.aughtone.normalize.ipv4.normalizeIpv4Block
import io.github.aughtone.normalize.ipv4.normalizeIpv4Blocks
import io.github.aughtone.normalize.ipv4.normalizeIpv4Cidr

normalizeIpv4Block("192.0.2.57", Ipv4Policy.DottedQuad.block(24))       // "192.0.2.0/24"
normalizeIpv4Blocks("192.0.2.57", Ipv4Policy.DottedQuad, listOf(24, 16)) // "192.0.2.0/24", "192.0.0.0/16"
normalizeIpv4Cidr("192.0.2.0/24", Ipv4Policy.DottedQuad.cidr())         // "192.0.2.0/24"; host bits set is refused
```

Block derivation buckets an address into the network it falls in, and every prefix is its own identity (`ipv4.quad.dotted:block.24`). **To match an address against a range from a list, run both through the same block policy**: the range's network address, which CIDR input exposes, and the incoming address, at the same prefix. CIDR input comes strict (`cidr`, refusing host bits) or masked (`cidrMasked`, clearing them), and both write a network exactly as block derivation does.

IPv6 works the same way, and has modes for systems that need a different reading, each named in the id: `unmap()` writes an IPv4-mapped address as IPv4 so it matches the IPv4 spelling of the same host and reads `ipv4.mapped` in the id, `nat64()` does the same for `64:ff9b::/96` as `ipv4.nat64`, and `zone()` keeps a zone identifier as `zone.kept`. A block under `unmap` or `nat64` carries both prefixes: `Ipv6Policy.Rfc5952.unmap().block(24, 64)`.

These policies declare comparable forms (`IpForms`), so the matches they exist for are explicit rather than coincidental: an IPv4 address is comparable with its `ipv4.mapped` or `ipv4.nat64` spelling in `ipv4.address`, and a derived block with a CIDR range in `ipv4.network` or `ipv6.network`. `InetAton` only offers its forms, because its reading of `010` as 8 is an interpretation: opt in with `Ipv4Policy.InetAton.withForms(setOf(IpForms.Ipv4Address))`, which stores `ipv4.inet.aton:form.ipv4.address`.

### MAC Addresses (`:quodlibet`)
```kotlin
import io.github.aughtone.normalize.mac.MacNotation
import io.github.aughtone.normalize.mac.MacPolicy
import io.github.aughtone.normalize.mac.formatMac
import io.github.aughtone.normalize.mac.normalizeMac

normalizeMac("00-00-5E-00-53-01", MacPolicy.Eui48)   // "00:00:5e:00:53:01"
normalizeMac("0000.5e00.5301", MacPolicy.Eui48)      // "00:00:5e:00:53:01"

val address = normalizeMac("0:0:5e:0:53:1", MacPolicy.Eui48).getOrThrow()
formatMac(address, MacNotation.Ieee)                  // "00-00-5E-00-53-01", for display only
```

Every spelling of one address - colon, hyphen, Cisco dotted, bare, any case, leading zeros omitted - normalizes to lowercase colon pairs. The IEEE registry's notation is accepted but never produced, because two canonical notations could never match each other; `formatMac` renders any notation for display, and its output is not an identity to store. EUI-48 and EUI-64 are separate policies and neither is widened into the other.

### UUIDs (`:quodlibet`)
```kotlin
import io.github.aughtone.normalize.uuid.UuidNotation
import io.github.aughtone.normalize.uuid.UuidPolicy
import io.github.aughtone.normalize.uuid.formatUuid
import io.github.aughtone.normalize.uuid.normalizeUuid

normalizeUuid("{919108F7-52D1-4320-9BAC-F847DB4148A8}", UuidPolicy.Hex)         // "919108f7-52d1-4320-9bac-f847db4148a8"
normalizeUuid("urn:uuid:919108f7-52d1-4320-9bac-f847db4148a8", UuidPolicy.Rfc9562)
normalizeUuid("f7089191d15220439bacf847db4148a8", UuidPolicy.Hex.guidBytes())   // a Windows GUID byte dump
```

Any case, braces, a `urn:uuid:` prefix and the bare 32-digit form all normalize to lowercase hyphenated text. `UuidPolicy.Hex` accepts any 128-bit value; `UuidPolicy.Rfc9562` also requires RFC 9562's variant and version bits, and both write the comparable form `uuid`.

**Windows GUIDs store their first three fields little-endian**, so a GUID read from raw bytes and hex-encoded looks like a different UUID, and nothing in the text says which reading is meant. The `guidBytes()` mode is how a caller says the input is a byte dump: it swaps those fields back, and refuses braces and `urn:uuid:`, which only string forms carry. Because the result is only right if the caller is, the mode offers the `uuid` form rather than declaring it: opt in with `withForms(setOf(UuidForms.Uuid))`. `formatUuid` renders braces, a URN, uppercase, bare or GUID byte order for display.

### Hostname and Domain Normalization (`:ubilibet`)
```kotlin
import io.github.aughtone.normalize.ubilibet.DomainPolicy
import io.github.aughtone.normalize.ubilibet.normalizeDomain

normalizeDomain(value, DomainPolicy.AsciiU17)
    .onSuccess { normalized -> store(normalized.canonical) }   // "café.fr" -> "xn--caf-dma.fr"
    .onFailure { error -> log(error) }          // a typed, value-free DomainNormalizationError
```

Every hostname goes through the same function, ASCII included: a second, simpler rule for ASCII names would produce identical bytes under a different policy identity, which is a mismatch waiting to happen. `AsciiU17` applies every UTS-46 check; `AsciiU17Lenient` relaxes hyphen placement, the STD3 character restriction and DNS length, and keeps the bidi and joiner rules — those exist to stop a name that displays as one thing and resolves as another, which is not something leniency should buy.

To show a domain to a person, `toUnicodeDomain(value, policy)` converts it to U-labels under the same checks and reports per label which failed, so a display can show `café.fr` where a label validates and its A-label where it does not. The result is for display, not identity: it carries no policy id, and the canonical form to store and match is always the A-label from `normalizeDomain`.

### Phone Numbers (`:phone`)
```kotlin
import io.github.aughtone.normalize.phone.PhonePolicy
import io.github.aughtone.normalize.phone.normalizePhone

normalizePhone("+1 (212) 555-0123", PhonePolicy.E164).getOrNull()?.canonical               // "+12125550123"
normalizePhone("(212) 555-0123", PhonePolicy.e164ForRegion("us")).getOrNull()?.canonical   // "+12125550123"
```

**An extension can be kept, or refused.** `normalizePhoneWithExtension(value, ExtensionPolicy.E164)` returns the E.164 number and the extension beside it, each with its own identity — the same shape as the email mailbox and its subaddress. Use it when an extension is data you want to keep; use `normalizePhone` when you want one canonical string and nothing else. The marker is the boundary: the number is whatever `normalizePhone` makes of the text before it, so the two calls agree about every number and about every refusal. A marker that can only mean an extension and has nothing after it introduces nothing, so `+1 212 555 0123 ext` is that number with no extension. `#`, `,` and `;` are not extension markers, so `+1 212 555 0123#` is refused. `normalizePhoneWithExtension(number, extension, policy)` is the additive overload for a caller who already holds the two pieces apart, and consults no marker vocabulary on either side.

**An extension is refused, not dropped.** `#`, `,` and `;` are post-dial markers rather than extension markers, and are refused under every policy as `PostDialNotSupported`, and a trailing group written with ordinary formatting — the `+43 1 58058-0` Durchwahl style — is refused when the number is already valid without it. Folding those digits into the subscriber number would produce a different, entirely plausible number, which is the one failure a token cannot survive. "Already valid" is a question about the embedded metadata, so a refresh that retires a range can change the answer — which is one reason to prefer the strict policies for anything you store.

**The region travels on the policy, and nothing is ever guessed.** `E164` accepts only input carrying its own country code; `e164ForRegion` reads national-format input against a region you named. A guessed country code does not fail loudly — it produces a valid-looking token for a *different number*, and by then the input is gone. The region is part of the identity, because it records how national input was read, so `phone.e164` and `phone.e164:region.ca` are different policies. Every phone policy writes the same E.164 number, though, and declares the comparable form `phone.e164` (`PhoneForms.E164`): systems that read numbers with different regions, or leniently, match through `comparability` rather than by trusting that their strings agree.

### Spoof Detection (`:confusables`)
```kotlin
import io.github.aughtone.normalize.confusables.ConfusablePolicy
import io.github.aughtone.normalize.confusables.normalizeSkeleton

val a = normalizeSkeleton("paypal", ConfusablePolicy.SkeletonU17).getOrNull()?.canonical
val b = normalizeSkeleton("раypal", ConfusablePolicy.SkeletonU17).getOrNull()?.canonical   // Cyrillic р and а
// equal canonical values: the second is a lookalike of the first
```

**A skeleton is a check, never an account key.** It is deliberately many-to-one — that is what makes a lookalike collide with its target — so two genuinely different users can share one. Derive your identity from the plain value, compute the skeleton beside it, and use a collision to *flag* something for review.

It is also a `NormalizationStep`, so a table-free normalizer can take it from a caller: `normalizeUsername(value, UsernamePolicy.Basic, listOf(ConfusablePolicy.SkeletonU17))` produces the policy identity `username.basic:skeleton.u17`, which never matches the plain `username.basic`.

**Invisible characters are a query, not a policy.** `DefaultIgnorable` answers from the pinned `Default_Ignorable_Code_Point` property, mints no id and rewrites nothing:

```kotlin
import io.github.aughtone.normalize.confusables.DefaultIgnorable

if (DefaultIgnorable.isPresentIn(input)) {                 // short-circuits, allocates nothing on clean text
    for (hit in DefaultIgnorable.occurrencesIn(input)) {   // each hit pairs the code point with its index
        val name = "U+" + hit.codePoint.toString(16).uppercase().padStart(4, '0')
        println("$name at index ${hit.index}")
    }
}
```

**Detect and refuse; never strip and then act.** Deleting a zero-width space turns `rm<ZWSP>-rf` into a command that runs. And the property is wider than "invisible characters": it includes the variation selector in most emoji and the tag characters that spell flags, so refusing any member refuses ordinary emoji. Its answers track the library's Unicode release rather than freezing — `DefaultIgnorable.UNICODE_VERSION` says which.

### Resolving a Stored Policy (`:common`)

The id and version stored beside a hash resolve back to the policy that produced them, so new values can be normalized the same way as the ones already in a store — and so a policy can be named in a configuration file instead of hardcoded.

```kotlin
import io.github.aughtone.normalize.email.EmailPolicy
import io.github.aughtone.normalize.email.normalizeEmail
import io.github.aughtone.normalize.quodlibet.QuodlibetPolicies

// policyId and policyVersion were stored next to the hash when the first value was normalized
val policy = QuodlibetPolicies.resolve(policyId, policyVersion).getOrThrow() as EmailPolicy
normalizeEmail(newValue, policy)
```

**Matching across policies is explicit.** Values from different policies never match by coincidence, but policies can declare a *comparable form* they both write, and a caller can opt into one a policy offers by naming it in the id (`…:form.ipv4.address`). Ask before matching:

```kotlin
import io.github.aughtone.normalize.common.Comparability
import io.github.aughtone.normalize.common.comparability

when (val result = policies.comparability(idA, versionA, idB, versionB).getOrThrow()) {
    Comparability.SamePolicy -> match()
    is Comparability.InForm -> match()          // result.form names the declaration that allows it
    Comparability.NotComparable -> skip()
}
```

Resolution is explicit: combine the resolvers of the modules you depend on with `+`. There is no global registry and no startup registration, and an unknown id, an unknown link or a version this build does not carry fails loudly rather than resolving to something close — a nearly-right policy silently derives bytes that match nothing already stored.

## 🛠️ Contributing

Read [Getting Started](docs/knowledge/guides/DOC-0003-getting-started.md) first, then [AGENTS.md](AGENTS.md) if you are an agent. The one rule that matters more than the rest: **a published policy's canonical output never changes in place** — see [Normalization Suite Structure](docs/knowledge/specifications/DOC-0001-normalization-suite.md).

## 📄 License

Apache License 2.0 — see [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
