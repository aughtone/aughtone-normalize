package io.github.aughtone.normalize.quodlibet

import io.github.aughtone.normalize.common.Policy
import io.github.aughtone.normalize.email.EmailPolicy
import io.github.aughtone.normalize.email.normalizeEmail
import io.github.aughtone.normalize.iban.IbanPolicy
import io.github.aughtone.normalize.iban.normalizeIban
import io.github.aughtone.normalize.ipv4.Ipv4Policy
import io.github.aughtone.normalize.ipv4.normalizeIpv4
import io.github.aughtone.normalize.ipv6.Ipv6NormalizationError
import io.github.aughtone.normalize.ipv6.Ipv6Policy
import io.github.aughtone.normalize.ipv6.normalizeIpv6
import io.github.aughtone.normalize.mac.MacPolicy
import io.github.aughtone.normalize.mac.normalizeMac
import io.github.aughtone.normalize.pan.PanPolicy
import io.github.aughtone.normalize.pan.normalizePan
import io.github.aughtone.normalize.username.UsernamePolicy
import io.github.aughtone.normalize.username.normalizeUsername
import io.github.aughtone.normalize.uuid.UuidPolicy
import io.github.aughtone.normalize.uuid.normalizeUuid
import io.github.aughtone.types.outcome.Outcome
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Normalizing a normalized value returns it unchanged, under every published policy in this module, with
 * one documented exception: `uuid.hex:bytes.guid` reads its input as a Windows byte dump, so its own
 * output, which is in ordinary order, must be re-normalized under the plain policy instead.
 *
 * Up to `0.0.7` the IPv6 policies that fold IPv4 out wrote `192.0.2.5` for `::ffff:192.0.2.5` and then
 * refused `192.0.2.5`. They now accept it.
 */
class IdempotenceTest {

    private fun canonical(policy: Policy, value: String): String? {
        val outcome = when (policy) {
            is EmailPolicy -> normalizeEmail(value, policy)
            is IbanPolicy -> normalizeIban(value, policy)
            is Ipv4Policy -> normalizeIpv4(value, policy)
            is Ipv6Policy -> normalizeIpv6(value, policy)
            is MacPolicy -> normalizeMac(value, policy)
            is PanPolicy -> normalizePan(value, policy)
            is UuidPolicy -> normalizeUuid(value, policy)
            is UsernamePolicy -> normalizeUsername(value, policy)
            else -> return null
        }
        return (outcome as? Outcome.Success)?.data?.canonical
    }

    private val seeds = listOf(
        "Alice@Example.COM", "a.l.i.c.e+tag@gmail.com", "GB82 WEST 1234 5698 7654 32", "4111 1111 1111 1111",
        "192.168.001.001", "192.0.2.5", "0x7f.1", "2001:DB8::1", "::FFFF:192.0.2.5", "64:ff9b::192.0.2.5", "fe80::1%eth0",
        "00-1A-2B-3C-4D-5E", "001A.2B3C.4D5E", "550E8400-E29B-41D4-A716-446655440000", "{550e8400-e29b-41d4-a716-446655440000}",
        "urn:uuid:550e8400-e29b-41d4-a716-446655440000", "User_Name", "\uFF35ser",
    )

    @Test
    fun everyPolicyReadsItsOwnOutputBackUnchanged() {
        val random = Random(70)
        val noise = listOf(" ", "-", ".", ":", "\u00A0", "\u200D", "\uFF10", "A", "0", "%")
        val inputs = seeds + List(2_000) {
            val base = StringBuilder(seeds[random.nextInt(seeds.size)])
            repeat(random.nextInt(0, 2)) { base.insert(random.nextInt(base.length + 1), noise[random.nextInt(noise.size)]) }
            base.toString()
        }
        val failures = mutableListOf<String>()
        var checked = 0
        for (policy in QuodlibetPolicies.policies) {
            if (policy.id == "uuid.hex:bytes.guid") continue
            for (input in inputs) {
                val once = canonical(policy, input) ?: continue
                checked++
                val twice = canonical(policy, once)
                if (twice != once && failures.size < 20) failures += "${policy.id}: <$input> -> <$once> -> <$twice>"
            }
        }
        assertTrue(checked > 1_000, "only $checked values were accepted: the inputs reach too few policies")
        assertTrue(failures.isEmpty(), "not idempotent:\n" + failures.joinToString("\n"))
    }

    @Test
    fun anIpv4FoldingPolicyAcceptsTheAddressItWrites() {
        val mapped = Ipv6Policy.Rfc5952.unmap()
        assertEquals("192.0.2.5", canonical(mapped, "::ffff:192.0.2.5"))
        assertEquals("192.0.2.5", canonical(mapped, "192.0.2.5"))
        assertEquals("192.0.2.5", canonical(Ipv6Policy.Rfc5952.nat64(), "192.0.2.5"))
        // Only the canonical dotted quad: an IPv6 policy has no standing to choose how to read `010.0.0.1`.
        val refused = normalizeIpv6("010.0.0.1", mapped)
        assertTrue(refused is Outcome.Failure && refused.exception is Ipv6NormalizationError.NotIpv6)
        // And a policy that folds nothing out still refuses IPv4 outright.
        val plain = normalizeIpv6("192.0.2.5", Ipv6Policy.Rfc5952)
        assertTrue(plain is Outcome.Failure && plain.exception is Ipv6NormalizationError.NotIpv6)
    }

    @Test
    fun theGuidByteDumpModeIsNotForItsOwnOutput() {
        val dump = UuidPolicy.Hex.guidBytes()
        // Read once as a dump at the boundary; the stored value is then re-normalized under the plain policy.
        val stored = canonical(dump, "40fc296b47cad1118000000000000000")!!
        assertEquals(stored, canonical(UuidPolicy.Hex, stored))
        assertNotEquals(stored, canonical(dump, stored))
    }
}
