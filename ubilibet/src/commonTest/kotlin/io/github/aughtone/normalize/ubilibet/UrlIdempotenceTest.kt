package io.github.aughtone.normalize.ubilibet

import io.github.aughtone.types.outcome.Outcome
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Normalizing a normalized domain or URL returns it unchanged, under every published policy.
 *
 * Up to `0.0.7` the lenient URL policy accepted a colon inside the host, which the lenient domain rules
 * allow, and wrote `http://a:b:80/` as `http://a:b/` - a URL whose host and port it then read differently,
 * and refused. A colon outside an IPv6 literal is now refused as `InvalidHost` under every URL policy.
 */
class UrlIdempotenceTest {

    @Test
    fun aColonInTheHostIsRefused() {
        for (policy in UbilibetPolicies.policies.filterIsInstance<UrlPolicy>()) {
            for (url in listOf("http://a:b:80/", "http://exa:mple.com:8080/x")) {
                val outcome = normalizeUrl(url, policy)
                assertTrue(outcome is Outcome.Failure && outcome.exception is UrlNormalizationError.InvalidHost, "${policy.id} must refuse <$url>")
            }
        }
    }

    @Test
    fun everyPolicyReadsItsOwnOutputBackUnchanged() {
        val seeds = listOf(
            "Example.COM", "b\u00FCcher.example", "xn--bcher-kva.example", "fa\u00DF.de", "EXAMPLE.com.",
            "http://Example.COM:80/a/./b/../c?%7e=1#f", "https://\u00C9XAMPLE.com:443/%41", "ftp://example.com/a%2fb",
        )
        val noise = listOf(":", ".", "-", "%", "_", " ", "\u200D", "\uFF0E", "\u3002", "A", "0")
        val random = Random(71)
        val inputs = seeds + List(3_000) {
            val base = StringBuilder(seeds[random.nextInt(seeds.size)])
            repeat(random.nextInt(0, 3)) { base.insert(random.nextInt(base.length + 1), noise[random.nextInt(noise.size)]) }
            base.toString()
        }
        val failures = mutableListOf<String>()
        for (policy in UbilibetPolicies.policies) {
            for (input in inputs) {
                val once = when (policy) {
                    is DomainPolicy -> (normalizeDomain(input, policy) as? Outcome.Success)?.data?.canonical
                    is UrlPolicy -> (normalizeUrl(input, policy) as? Outcome.Success)?.data?.canonical
                    else -> null
                } ?: continue
                val twice = when (policy) {
                    is DomainPolicy -> (normalizeDomain(once, policy) as? Outcome.Success)?.data?.canonical
                    is UrlPolicy -> (normalizeUrl(once, policy) as? Outcome.Success)?.data?.canonical
                    else -> null
                }
                if (twice != once && failures.size < 20) failures += "${policy.id}: <$input> -> <$once> -> <$twice>"
            }
        }
        assertTrue(failures.isEmpty(), "not idempotent:\n" + failures.joinToString("\n"))
    }
}
