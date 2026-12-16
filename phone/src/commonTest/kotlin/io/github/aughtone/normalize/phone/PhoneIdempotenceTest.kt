package io.github.aughtone.normalize.phone

import io.github.aughtone.types.outcome.Outcome
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Normalizing a normalized phone number returns it unchanged, under every published policy.
 *
 * Up to `0.0.7` a lenient policy accepted a national prefix written twice: `+43 001 58058-0` became
 * `+4301580580`, which parses again with a second trunk `0` stripped, to `+431580580`. Every policy now
 * refuses input whose E.164 form would not read back as itself, as `NotValidForRegion`, which is what a
 * strict policy already said about it.
 */
class PhoneIdempotenceTest {

    private val policies = PhonePolicies.policies.filterIsInstance<PhonePolicy>()

    @Test
    fun aNationalPrefixWrittenTwiceIsRefused() {
        for (policy in policies) {
            val outcome = normalizePhone("+43 001 58058-0", policy)
            assertTrue(outcome is Outcome.Failure && outcome.exception is PhoneNormalizationError.NotValidForRegion, "${policy.id}")
        }
    }

    @Test
    fun everyPolicyReadsItsOwnOutputBackUnchanged() {
        val seeds = listOf(
            "+1 212-555-0123", "+44 20 7946 0958", "+49 30 901820", "+81 3-1234-5678", "+43 1 58058-0", "+33 1 23 45 67 89",
            "+61 2 9876 5432", "+43 001 58058", "+44 0020 7946 0958",
        )
        val noise = listOf("0", "00", " ", "-", "(", ")", ".", "\u0966", "\uFF10", "1")
        val random = Random(72)
        val inputs = seeds + List(2_000) {
            val base = StringBuilder(seeds[random.nextInt(seeds.size)])
            repeat(random.nextInt(0, 3)) { base.insert(1 + random.nextInt(base.length), noise[random.nextInt(noise.size)]) }
            base.toString()
        }
        val failures = mutableListOf<String>()
        var checked = 0
        for (policy in policies) {
            for (input in inputs) {
                val once = (normalizePhone(input, policy) as? Outcome.Success)?.data?.canonical ?: continue
                checked++
                val twice = (normalizePhone(once, policy) as? Outcome.Success)?.data?.canonical
                if (twice != once && failures.size < 20) failures += "${policy.id}: <$input> -> <$once> -> <$twice>"
            }
        }
        assertTrue(checked > 500, "only $checked numbers were accepted")
        assertTrue(failures.isEmpty(), "not idempotent:\n" + failures.joinToString("\n"))
    }
}
