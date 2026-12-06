package io.github.aughtone.normalize.phone

import io.github.aughtone.normalize.common.ComparableForm
import io.github.aughtone.normalize.common.LinkKind
import io.github.aughtone.normalize.common.Policy
import io.github.aughtone.normalize.common.PolicyId
import io.github.aughtone.normalize.common.PolicyLink
import io.github.aughtone.normalize.common.PublishedPolicies
import io.github.aughtone.phonenumber.PhoneNumberUtil
import io.github.aughtone.types.outcome.Outcome
import io.github.aughtone.types.outcome.getOrElse

/**
 * A frozen phone-normalization policy.
 *
 * Four of them, covering two independent choices, neither of which is ever made for the caller:
 *
 * - **Where the country code comes from.** [E164] accepts only input that carries its own;
 *   [e164ForRegion] reads national-format input against a region the caller named. Nothing guesses.
 * - **What happens to a number the metadata calls invalid.** The default refuses it; the lenient
 *   variants normalize it anyway. A number can be well-formed and not exist, and which of those a caller
 *   wants depends on whether they are dialling it or matching it.
 *
 * ## The region is in the identity, and every phone policy writes one comparable form
 *
 * `phone.e164` and `phone.e164:region.ca` are different identities: the region records how national input
 * was read. But the output is always the E.164 number, so every phone policy - with or without a region,
 * strict or lenient - declares the comparable form [PhoneForms.E164]. Values from different phone policies
 * are therefore comparable explicitly, through `PolicyResolver.comparability`, rather than by trusting that
 * their strings happen to agree. See ADR-0001.
 *
 * ## Why a phone policy carries a version at all
 *
 * Unlike the Unicode-backed policies, nothing here is frozen against a table this repository controls:
 * the country metadata belongs to the phonenumber library. A version is minted when moving to a newer
 * release of that library changes the **canonical bytes** this policy writes for an input it accepted
 * before - the case where a token already stored stops matching. Most callers will never see a bump, and
 * the field exists so that the one who does can tell.
 *
 * ## What a policy accepts tracks the metadata, and that is not a version bump
 *
 * Which inputs a policy accepts at all is decided partly by libphonenumber's validity data, and that data
 * moves with every refresh: a region retires a range, and a number it used to call valid stops being one.
 * So a refresh can turn an accepted input into a refused one, or a refused one into an accepted one,
 * without changing a single byte the policy writes for anything it accepted in both releases.
 *
 * That does **not** mint a version. Every token already derived is still correct and still matches, so
 * marking them all stale would protect nothing and make matching harder. It is recorded as breaking in
 * the changelog instead, because a caller re-normalizing input it already holds can get a different
 * answer. If you store tokens derived from raw input you may re-read later, record the phonenumber
 * metadata version beside them - [PhoneNumberUtil.metadataVersion] - and treat a change in it as a reason
 * to re-check, not as a reason to distrust what you stored.
 *
 * Two places consult validity, and they move differently:
 *
 * - A **strict** policy refuses a number the metadata calls invalid. A refresh can only move a strict
 *   policy toward refusing more, which fails loudly.
 * - The **trailing-group guard**, which applies to every policy, refuses an input whose number is already
 *   complete without its last group, because the group could be an extension or part of the number and
 *   nothing in the characters says which. It decides "already complete" by asking whether the shorter
 *   number is valid. When a refresh retires that shorter number, the guard stops firing and the group is
 *   taken as part of the number. Under a strict policy the result is then refused anyway unless it is
 *   valid; under a **lenient** policy it is accepted. That is the one way a refresh can turn a refusal
 *   into a silent acceptance - see [E164Lenient].
 */
class PhonePolicy internal constructor(
    override val id: String,
    override val version: Int,
    internal val region: String?,
    internal val requiresValidity: Boolean,
    internal val dropsUnsupportedCharacters: Boolean,
) : Policy {

    internal val hasRegion: Boolean get() = region != null

    /**
     * Every phone policy writes the E.164 number, whatever region read it and however lenient the reading,
     * so all of them declare [PhoneForms.E164].
     */
    override val forms: Set<ComparableForm> = setOf(PhoneForms.E164)

    override fun toString(): String = id

    companion object {
        /** The base link every phone policy is built on. */
        internal val Base: PolicyLink = PolicyLink("phone.e164", LinkKind.Base)

        /**
         * For input that already carries its own country code. National-format input is refused rather
         * than interpreted against a region nobody named.
         */
        val E164: PhonePolicy = PhonePolicy(
            id = chainOf(Base),
            version = 1,
            region = null,
            requiresValidity = true,
            dropsUnsupportedCharacters = false,
        )

        /**
         * As [E164], but a number the metadata calls invalid is normalized rather than refused.
         *
         * **What this accepts tracks the embedded metadata more than [E164] does.** It asks nothing about
         * whether the result is valid, so the only protection it has against reading an extension as part
         * of the number is the trailing-group guard - and that guard depends on validity data a refresh can
         * change. When a region retires a range, input such as `+263 1312345-6`, refused as ambiguous under
         * metadata 9.0.39, is accepted as `+26313123456` under 9.0.45: a different number, from input that
         * read as a number with extension 6. See the class comment for why that is not a version bump.
         *
         * Choose this for matching numbers that may be new, test or not-yet-assigned, where refusing a
         * well-formed number would lose data. For deriving an identifier you will store and match on, prefer
         * [E164], which can only move toward refusing more.
         */
        val E164Lenient: PhonePolicy = PhonePolicy(
            id = chainOf(Base, PolicyLink.Lenient),
            version = 1,
            region = null,
            requiresValidity = false,
            dropsUnsupportedCharacters = true,
        )

        /**
         * For national-format input, read against [region] - an ISO region code such as `"ca"`.
         *
         * The region is part of the policy identity, so it travels with everything derived under it.
         *
         * @throws IllegalArgumentException if [region] is not two ASCII letters, or if the phonenumber
         * library carries no metadata for it. Failing here is the point: a region that cannot be
         * resolved would otherwise surface as a normalization failure much later, or worse, as a
         * plausible number for somewhere else.
         */
        fun e164ForRegion(region: String): PhonePolicy = regionPolicy(region, lenient = false)

        /**
         * As [e164ForRegion], with validity checking relaxed.
         *
         * Carries the same caveat as [E164Lenient]: what it accepts tracks the embedded metadata, and a
         * refresh that retires a range can turn an input refused as ambiguous into an accepted one.
         */
        fun e164ForRegionLenient(region: String): PhonePolicy = regionPolicy(region, lenient = true)

        /** The policies published without a region. The region ones are built on demand. */
        internal val all: List<PhonePolicy> = listOf(E164, E164Lenient)

        private fun regionPolicy(region: String, lenient: Boolean): PhonePolicy {
            val normalized = region.lowercase()
            require(normalized.length == 2 && normalized.all { it in 'a'..'z' }) {
                "region must be a two-letter ISO code, was: $region"
            }
            require(hasMetadata(normalized.uppercase())) {
                "no phone metadata for region: $region"
            }
            val links = buildList {
                add(Base)
                add(PolicyLink("region.$normalized", LinkKind.Parameter))
                if (lenient) add(PolicyLink.Lenient)
            }
            return PhonePolicy(
                id = chainOf(*links.toTypedArray()),
                version = 1,
                region = normalized.uppercase(),
                requiresValidity = !lenient,
                dropsUnsupportedCharacters = lenient,
            )
        }

        /**
         * Whether the library carries metadata for a region.
         *
         * It publishes the set directly since `phonenumber` 0.0.3, so this is a lookup rather than an
         * inference. It used to probe by parsing `+12125551234` against the region and treating a failure
         * as "no such region". That worked against 0.0.2 and silently stopped working at 0.0.3, where a
         * number beginning with `+` carries its own calling code and is parsed whatever the region says -
         * so every region, real or invented, began passing the check. A guard that cannot fail is worse
         * than no guard, because it reads as one: see [ADR-0001] for what an unusable region costs.
         */
        private fun hasMetadata(region: String): Boolean = region in PhoneNumberUtil.getSupportedRegions()

        private fun chainOf(vararg links: PolicyLink): String =
            PolicyId.of(links.toList())
                .getOrElse { error("not a valid policy chain: ${it.message ?: it.toString()}") }
                .rendered
    }
}

/**
 * Every policy this module publishes without a region, and the links every phone policy is built from.
 *
 * A region policy is built on demand rather than enumerated - there are hundreds of regions and a caller
 * uses one or two - so resolution accepts any `region.xx` link whose metadata exists, and rebuilds the
 * policy from it. That holds for both bases: `phone.e164:region.ca` rebuilds a [PhonePolicy] and
 * `phone.extension:region.ca` an [ExtensionPolicy]. The rebuilt id must equal the one asked for, so a
 * combination that names no policy - a lenient extension, say - is refused rather than approximated. That
 * keeps the round trip total: anything this module can produce, it can resolve.
 */
object PhonePolicies : PublishedPolicies() {

    override val policies: List<Policy> = PhonePolicy.all + ExtensionPolicy.all

    override val links: List<PolicyLink> = listOf(PhonePolicy.Base, ExtensionPolicy.Base, PolicyLink.Lenient)

    override fun resolveBase(id: String, version: Int): Outcome<Policy> {
        val region = regionOf(id) ?: return super.resolveBase(id, version)
        val rebuilt = try {
            when {
                id.startsWith("${ExtensionPolicy.Base.name}:") -> ExtensionPolicy.forRegion(region)
                id.endsWith(":lenient") -> PhonePolicy.e164ForRegionLenient(region)
                else -> PhonePolicy.e164ForRegion(region)
            }
        } catch (failure: IllegalArgumentException) {
            return super.resolveBase(id, version)
        }
        return if (rebuilt.id == id && rebuilt.version == version) Outcome.Success(rebuilt) else super.resolveBase(id, version)
    }

    /** The region named by a chain like `phone.e164:region.ca:lenient`, if it names one. */
    private fun regionOf(id: String): String? = id.split(':')
        .firstOrNull { it.startsWith("region.") }
        ?.removePrefix("region.")
}

/**
 * The comparable forms phone policies write.
 *
 * [E164] is the E.164 number: `+` and digits. A region changes only how national-format input is read, and
 * leniency only widens what is accepted, so a number normalized under any phone policy is the same claim in
 * this form.
 */
object PhoneForms {
    /** The E.164 number. Every phone policy writes it, whatever region read the input and however
     * leniently, so values from different phone policies compare through this form rather than by their
     * strings happening to agree. */
    val E164: ComparableForm = ComparableForm("phone.e164")
}
