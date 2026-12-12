package io.github.archunitlens.rules

import io.github.archunitlens.inspections.ArchUnitOracleComparison
import java.io.File

/**
 * Package identifiers of `src/test/testData/archunitOracle/package-identifiers.txt` with the result that the ArchUnit
 * oracle recorded for them: [ACCEPTED] are the ones `PackageMatcher.of` of the pinned ArchUnit version accepts, and
 * [REJECTED] maps the ones it throws for to the exception detail. Shared by the tests of [PackagePattern] and of the
 * rule lint, so that both compare with what ArchUnit itself does.
 */
object ArchUnitPackageIdentifiers {
    private val results: Map<String, String?> = run {
        val identifiers = File(DATA_FILE).readLines()
            .filterNot { it.isBlank() || it.startsWith("#") }
            .map { line ->
                require(line.length >= 2 && line.startsWith('"') && line.endsWith('"')) { "$DATA_FILE: expected a quoted identifier, got: $line" }
                line.substring(1, line.length - 1)
            }
        val path = checkNotNull(System.getProperty(VERDICTS_PROPERTY)) {
            "System property $VERDICTS_PROPERTY is not set. Run this test through Gradle: ./gradlew test"
        }
        val recorded = ArchUnitOracleComparison.parseVerdicts(File(path).readLines()).packageIdentifiers
        check(recorded.keys.toList() == identifiers) {
            "The oracle verdicts do not cover $DATA_FILE in order; regenerate them with ./gradlew generateArchUnitOracleVerdicts"
        }
        recorded
    }

    val ACCEPTED: List<String> = results.filterValues { it == null }.keys.toList()

    val REJECTED: Map<String, String> = results.mapNotNull { (identifier, detail) -> detail?.let { identifier to it } }.toMap()
}

private const val DATA_FILE = "src/test/testData/archunitOracle/package-identifiers.txt"
private const val VERDICTS_PROPERTY = "archunitlens.oracle.verdicts"
