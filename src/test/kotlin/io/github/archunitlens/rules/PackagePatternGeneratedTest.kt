package io.github.archunitlens.rules

import io.github.archunitlens.inspections.ArchUnitOracleComparison
import io.github.archunitlens.testing.GeneratedCases
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Compares [PackagePattern] with ArchUnit's `PackageMatcher` on the package identifiers and package names that the
 * ArchUnit oracle generates (`PackagePatternCases` in `src/oracle/java`): for every identifier whether
 * `PackageMatcher.of` rejects it and with which detail, and for every package name of an accepted identifier whether
 * it matches.
 *
 * The generated cases and ArchUnit's results come from the oracle run, because ArchUnit stays off the test classpath.
 * So the reference result exists only for the recorded pairs, and a failure reports the smallest recorded pair that
 * fails instead of shrinking it further; the oracle generates small cases first.
 */
class PackagePatternGeneratedTest {
    private val verdicts = ArchUnitOracleComparison.parseVerdicts(
        File(
            checkNotNull(System.getProperty(VERDICTS_PROPERTY)) {
                "System property $VERDICTS_PROPERTY is not set. Run this test through Gradle: ./gradlew test"
            },
        ).readLines(),
    )
    private val seed = checkNotNull(verdicts.generatedPackageSeed) { "The oracle verdicts hold no generated package identifiers" }
    private val patterns = verdicts.generatedPackagePatterns

    @Test
    fun acceptsAndRejectsGeneratedIdentifiersLikeArchUnit() {
        val failures = patterns.mapNotNull { pattern ->
            val reason = PackagePattern.invalidReason(pattern.identifier)
            val ofThrows = runCatching { PackagePattern.of(pattern.identifier) }.exceptionOrNull() is IllegalArgumentException
            when {
                reason != pattern.rejection -> Mismatch(pattern.index, pattern.identifier, null, "ArchUnit: ${pattern.rejection ?: "accepted"}, Lens: ${reason ?: "accepted"}")
                // A rejected identifier must never reach matching; PackagePattern.of is the only way to it.
                ofThrows != (pattern.rejection != null) -> Mismatch(pattern.index, pattern.identifier, null, "PackagePattern.of throws: $ofThrows")
                else -> null
            }
        }
        assertNoMismatch("PackagePattern accepts and rejects identifiers like PackageMatcher.of", failures)
    }

    @Test
    fun matchesGeneratedPackageNamesLikeArchUnit() {
        val failures = patterns.filter { it.rejection == null }.flatMap { pattern ->
            val compiled = PackagePattern.of(pattern.identifier)
            pattern.matches.mapNotNull { (packageName, archUnitMatches) ->
                val lensMatches = compiled.matches(packageName)
                Mismatch(pattern.index, pattern.identifier, packageName, "ArchUnit: $archUnitMatches, Lens: $lensMatches")
                    .takeIf { lensMatches != archUnitMatches }
            }
        }
        assertNoMismatch("PackagePattern matches package names like PackageMatcher.matches", failures)
    }

    /**
     * The generator reaches the non-ASCII and `$` segments of #157: the segment matcher that ArchUnit Lens used before
     * that fix disagrees with ArchUnit on recorded pairs whose package name has such a segment, for identifiers that
     * matcher supported.
     */
    @Test
    fun generatedCasesFindTheIssue157DifferenceOfThePreviousMatcher() {
        val differences = patterns.filter { it.rejection == null && Issue157SegmentMatcher.isSupported(it.identifier) }.flatMap { pattern ->
            pattern.matches.filter { (packageName, archUnitMatches) ->
                Issue157SegmentMatcher.matches(pattern.identifier, packageName) != archUnitMatches
            }.keys.map { pattern.identifier to it }
        }
        val nonAscii = differences.filter { (identifier, packageName) ->
            identifier.all(::isAsciiWordOrDot) && !packageName.all(::isAsciiWordOrDot)
        }
        assertTrue("The previous segment matcher agrees with ArchUnit on every generated pair", differences.isNotEmpty())
        assertTrue(
            "No generated pair with an ASCII identifier and a non-ASCII or \$ package segment shows the #157 difference; " +
                "differences: ${differences.take(5)}",
            nonAscii.isNotEmpty(),
        )
    }

    @Test
    fun generatedCasesCoverTheIdentifierSyntax() {
        val accepted = patterns.filter { it.rejection == null }
        val coverage = mapOf(
            "accepted identifiers" to accepted.size,
            "rejected identifiers" to patterns.size - accepted.size,
            "accepted with .." to accepted.count { ".." in it.identifier },
            "accepted with *" to accepted.count { it.identifier.replace("(*)", "").replace("(**)", "").contains('*') },
            "accepted with (*)" to accepted.count { "(*)" in it.identifier },
            "accepted with (**)" to accepted.count { "(**)" in it.identifier },
            "accepted with [a|b]" to accepted.count { '[' in it.identifier && '|' in it.identifier },
            "accepted with non-ASCII" to accepted.count { identifier -> identifier.identifier.any { it.code > 127 } },
            "accepted with $" to accepted.count { '$' in it.identifier },
            "matching pairs" to accepted.sumOf { pattern -> pattern.matches.count { it.value } },
            "non-matching pairs" to accepted.sumOf { pattern -> pattern.matches.count { !it.value } },
            "package names with non-ASCII or $" to accepted.sumOf { pattern -> pattern.matches.keys.count { !it.all(::isAsciiWordOrDot) } },
        )
        assertTrue("Generated cases do not cover the syntax: $coverage", coverage.values.all { it >= MIN_COVERAGE })
    }

    private data class Mismatch(
        val index: Int,
        val identifier: String,
        val packageName: String?,
        val problem: String,
    ) {
        val size: Int get() = identifier.length + (packageName?.length ?: 0)

        override fun toString(): String = "identifier \"$identifier\"" + (packageName?.let { ", package \"$it\"" } ?: "")
    }

    private fun assertNoMismatch(invariant: String, mismatches: List<Mismatch>) {
        if (mismatches.isEmpty()) return
        val first = mismatches.minBy { it.index }
        val smallest = mismatches.minWith(compareBy<Mismatch> { it.size }.thenBy { it.index })
        throw AssertionError(
            GeneratedCases.failureMessage(
                invariant,
                seed,
                patterns.size,
                mismatches.size,
                first.index,
                first.toString(),
                "$smallest (case ${smallest.index}, the smallest failing recorded pair)",
                smallest.problem,
            ),
        )
    }

    private fun isAsciiWordOrDot(char: Char): Boolean = char == '.' || char == '_' || char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9'

    private companion object {
        const val VERDICTS_PROPERTY = "archunitlens.oracle.verdicts"
        const val MIN_COVERAGE = 10
    }
}

/**
 * The package matcher of ArchUnit Lens before #157 (commit 1880b5f replaced it), kept to show that the generated cases
 * find the difference it had: it compared segments as strings, so `..domain..` matched `한글.domain` and `a$b.domain`.
 */
private object Issue157SegmentMatcher {
    fun isSupported(pattern: String): Boolean {
        val exactSegments = pattern.removePrefix("..").removeSuffix("..")
        return exactSegments.isNotEmpty() &&
            !exactSegments.contains("..") &&
            exactSegments.split('.').all { segment ->
                segment.isNotEmpty() &&
                    Character.isJavaIdentifierStart(segment.first()) &&
                    segment.drop(1).all(Character::isJavaIdentifierPart)
            }
    }

    fun matches(pattern: String, target: String): Boolean {
        val patternSegments = pattern.split("..", ".").filter { it.isNotBlank() }
        val targetSegments = target.split('.').filter { it.isNotBlank() }
        if (patternSegments.isEmpty() || targetSegments.isEmpty()) return false
        return when {
            pattern.startsWith("..") && pattern.endsWith("..") ->
                targetSegments.size >= patternSegments.size && targetSegments.windowed(patternSegments.size).any { it == patternSegments }
            pattern.startsWith("..") -> targetSegments.takeLast(patternSegments.size) == patternSegments
            pattern.endsWith("..") -> targetSegments.take(patternSegments.size) == patternSegments
            else -> targetSegments == patternSegments
        }
    }
}
