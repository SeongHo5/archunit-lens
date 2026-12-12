package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Expected results are those of ArchUnit 1.4.1 `PackageMatcher`, the `archunit` version in
 * `gradle/libs.versions.toml`. The accepted and rejected identifiers and the rejection details are recorded by the
 * ArchUnit oracle from `src/test/testData/archunitOracle/package-identifiers.txt`; see [ArchUnitPackageIdentifiers].
 */
class PackagePatternTest {
    @Test
    fun matchesTheArchUnitPackageMatcherExamples() = assertMatches(
        MatchCase("..pack..", "a.pack", true),
        MatchCase("..pack..", "a.pack.b", true),
        MatchCase("..pack..", "a.b.pack.c.d", true),
        MatchCase("..pack..", "a.packa.b", false),
        MatchCase("*.pack.*", "a.pack.b", true),
        MatchCase("*.pack.*", "a.b.pack.c", false),
        MatchCase("..*pack*..", "a.prepackfix.b", true),
        MatchCase("*.*.pack*..", "a.b.packfix.c.d", true),
        MatchCase("*.*.pack*..", "a.packfix.b", false),
        MatchCase("*.*.pack*..", "a.b.prepack.d", false),
        MatchCase("pack.[a.c|b*].d", "pack.a.c.d", true),
        MatchCase("pack.[a.c|b*].d", "pack.bar.d", true),
        MatchCase("pack.[a.c|b*].d", "pack.a.d", false),
        MatchCase("pack.[a.c|b*].d", "pack.b.c.d", false),
        MatchCase("..service.(*)..", "a.service.hello.b", true),
        MatchCase("..service.(**)", "a.service.hello.more", true),
        MatchCase("my.(*)..service.(**)", "my.company.some.service.hello.more", true),
        MatchCase("..service.(a|b*)..", "a.service.bar.more", true),
    )

    @Test
    fun matchesIssue157EdgeCasesLikeArchUnit() = assertMatches(
        // The first segment is two Hangul characters; ArchUnit 1.4.1 `\w` accepts ASCII only.
        MatchCase("..domain..", "한글.domain", false),
        MatchCase("..domain..", "a\$b.domain", false),
        MatchCase("..domain..", "domain", true),
        MatchCase("com..service", "comservice", true),
    )

    @Test
    fun matchesWildcardCaptureAlternationAndInnerDoubleDotPatterns() = assertMatches(
        MatchCase("..service.*", "com.example.service.order", true),
        MatchCase("..service.*", "com.example.service", false),
        MatchCase("..service.*", "com.example.service.order.detail", false),
        MatchCase("com.example.(*)..", "com.example.billing", true),
        MatchCase("com.example.(*)..", "com.example.billing.api", true),
        MatchCase("com.example.(*)..", "com.example", false),
        MatchCase("com.example.(*)..", "com.examples.billing", false),
        MatchCase("..[api|web]..", "com.example.api", true),
        MatchCase("..[api|web]..", "com.example.web.controller", true),
        MatchCase("..[api|web]..", "com.example.apix", false),
        MatchCase("..[api|web]..", "com.webapp", false),
        MatchCase("com..service", "com.service", true),
        MatchCase("com..service", "com.a.b.service", true),
        MatchCase("com..service", "comx.service", false),
        MatchCase("com..service", "com.xservice", false),
        MatchCase("com.*.service", "com.order.service", true),
        MatchCase("com.*.service", "com.service", false),
        MatchCase("한글..", "한글.domain", true),
        MatchCase("a\$b..", "a\$b.domain", false),
        // `$` stays a regular-expression end anchor, as in ArchUnit 1.4.1.
        MatchCase("com.a\$b", "com.a\$b", false),
        MatchCase("com.foo\$", "com.foo", true),
        MatchCase("", "", true),
        MatchCase("", "com", false),
        MatchCase("..", "", true),
        MatchCase("..", "a", false),
        MatchCase("..", "a.b", true),
        MatchCase("*", "a", true),
        MatchCase("*", "a.b", false),
        MatchCase("(**)", "a.b", true),
    )

    @Test
    fun keepsResultsOfExactAndLeadingOrTrailingDoubleDotPatterns() = assertMatches(
        MatchCase("..domain..", "com.example.domain.order", true),
        MatchCase("..domain..", "com.example.notdomain.order", false),
        MatchCase("..service..", "com.example.service", true),
        MatchCase("..service..", "com.example.service.order", true),
        MatchCase("..service..", "com.example.services", false),
        MatchCase("..service..", "com.example.notservice", false),
        MatchCase("org.springframework.web..", "org.springframework.web.client", true),
        MatchCase("org.springframework.web..", "org.springframework.web.client.RestClient", true),
        MatchCase("org.springframework.web..", "com.example.org.springframework.web", false),
        MatchCase("..controller", "com.example.presentation.controller", true),
        MatchCase("..controller", "com.example.presentation.controller.api", false),
        MatchCase("com.example.service", "com.example.service", true),
        MatchCase("com.example.service", "com.example.service.impl", false),
    )

    @Test
    fun acceptsTheIdentifiersThatArchUnitAccepts() {
        assertTrue(ArchUnitPackageIdentifiers.ACCEPTED.isNotEmpty() && ArchUnitPackageIdentifiers.REJECTED.isNotEmpty())
        ArchUnitPackageIdentifiers.ACCEPTED.forEach { identifier ->
            assertEquals(identifier, null, PackagePattern.invalidReason(identifier))
            assertTrue(identifier, PackagePattern.isSupported(identifier))
            assertEquals(identifier, PackagePattern.of(identifier).identifier)
        }
    }

    @Test
    fun rejectsIdentifiersWithTheArchUnitReason() {
        ArchUnitPackageIdentifiers.REJECTED.forEach { (identifier, reason) ->
            assertEquals(identifier, reason, PackagePattern.invalidReason(identifier))
            assertFalse(identifier, PackagePattern.isSupported(identifier))
            val exception = runCatching { PackagePattern.of(identifier) }.exceptionOrNull()
            assertTrue("$identifier: $exception", exception is IllegalArgumentException)
        }
    }

    private data class MatchCase(
        val pattern: String,
        val packageName: String,
        val matches: Boolean,
    )

    private fun assertMatches(vararg cases: MatchCase) {
        val mismatches = cases.filter { PackagePattern.of(it.pattern).matches(it.packageName) != it.matches }
        assertTrue("Results that differ from ArchUnit 1.4.1 PackageMatcher: $mismatches", mismatches.isEmpty())
    }
}
