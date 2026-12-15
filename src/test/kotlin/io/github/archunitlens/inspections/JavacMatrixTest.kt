package io.github.archunitlens.inspections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the pass and fail conditions of the javac version table without an IntelliJ fixture.
 */
class JavacMatrixTest {
    private val owner = "com.example.Owner"

    private fun verdicts(javac: String, vararg lines: String) = ArchUnitOracleComparison.parseVerdicts(
        listOf("# archunit=1.4.1 javac=$javac") + lines.map { "family/case\t$it" },
    )

    private fun matrix(javac17: Boolean, javac21: Boolean, javac25: Boolean): Map<Int, OracleVerdicts> = mapOf(
        17 to verdicts("17.0.21.1", "rule\t$owner\t$javac17"),
        21 to verdicts("21.0.11", "rule\t$owner\t$javac21"),
        25 to verdicts("25.0.2", "rule\t$owner\t$javac25"),
    )

    private fun row(javac17: Boolean, javac21: Boolean, javac25: Boolean, lensMatches: Set<Int>) = VersionedVerdict(
        "family/case",
        "rule",
        owner,
        mapOf(17 to javac17, 21 to javac21, 25 to javac25),
        lensMatches,
    )

    @Test
    fun parsesTableRowsAndSkipsCommentsAndBlankLines() {
        val table = JavacMatrix.parseTable(
            listOf(
                "# scenario | rule | class | javac17 | javac21 | javac25 | lens-matches",
                "",
                "family/case | rule | $owner\$Inner | true | false | false | 21,25",
                "family/case|other|$owner|false|false|false|none",
            ),
        )

        assertEquals(
            listOf(
                VersionedVerdict("family/case", "rule", "$owner\$Inner", mapOf(17 to true, 21 to false, 25 to false), setOf(21, 25)),
                VersionedVerdict("family/case", "other", owner, mapOf(17 to false, 21 to false, 25 to false), emptySet()),
            ),
            table,
        )
        assertEquals(listOf(true, false), table.map { it.isVersionDependent })
        assertEquals("family/case | rule | $owner\$Inner | true | false | false | 21,25", table.first().toEntry())
        assertEquals("family/case | other | $owner | false | false | false | none", table.last().toEntry())
    }

    @Test
    fun rejectsMalformedRowsAndRowsListedTwice() {
        listOf(
            listOf("family/case | rule | $owner | true | false | false"),
            listOf("family/case | rule | $owner | true | false | maybe | 21"),
            listOf("family/case | rule | $owner | true | false | false | 11"),
            listOf("family/case | rule | $owner | true | false | false | "),
            listOf(
                "family/case | rule | $owner | true | false | false | 21",
                "family/case | rule | $owner | true | true | true | 21",
            ),
        ).forEach { lines ->
            assertThrows(lines.toString(), IllegalArgumentException::class.java) { JavacMatrix.parseTable(lines) }
        }
    }

    @Test
    fun matchingTableAndOracleProduceNoFailure() {
        val table = listOf(row(javac17 = true, javac21 = false, javac25 = false, lensMatches = setOf(21, 25)))

        assertTrue(JavacMatrix.oracleFailures(matrix(true, false, false), table).isEmpty())
    }

    @Test
    fun changedOracleVerdictFailsTheRowOfItsVersion() {
        val table = listOf(row(javac17 = true, javac21 = false, javac25 = false, lensMatches = setOf(21, 25)))

        val failure = JavacMatrix.oracleFailures(matrix(true, false, true), table).single()

        assertTrue(failure, failure.startsWith("javac 25: family/case | rule | $owner: the table expects violated=false"))
        assertTrue(failure, failure.contains("the ArchUnit oracle gives true"))
    }

    @Test
    fun rowWithoutOracleVerdictFails() {
        val missing = row(javac17 = true, javac21 = true, javac25 = true, lensMatches = setOf(17, 21, 25)).copy(className = "com.example.Gone")

        val failures = JavacMatrix.oracleFailures(matrix(true, true, true), listOf(missing))

        assertEquals(JavacMatrix.VERSIONS.size, failures.size)
        assertTrue(failures.first(), failures.first().contains("gives no verdict"))
    }

    @Test
    fun verdictThatDiffersBetweenVersionsWithoutRowFailsAndIsPrintedAsRow() {
        val failure = JavacMatrix.oracleFailures(matrix(false, false, true), emptyList()).single()

        assertTrue(failure, failure.startsWith("Unlisted version-dependent verdict"))
        assertTrue(failure, failure.contains("family/case | rule | $owner | false | false | true | <javac versions Lens matches>"))
    }

    @Test
    fun verdictThatIsTheSameInEveryVersionNeedsNoRow() {
        assertTrue(JavacMatrix.oracleFailures(matrix(true, true, true), emptyList()).isEmpty())
    }

    @Test
    fun verdictFileOfAnotherJavacVersionFails() {
        val wrongToolchain = matrix(true, false, false) + (17 to verdicts("21.0.11", "rule\t$owner\ttrue"))

        val failure = JavacMatrix.oracleFailures(wrongToolchain, emptyList()).single()

        assertTrue(failure, failure.startsWith("The javac 17 verdicts were produced by 'archunit=1.4.1 javac=21.0.11'"))
    }

    @Test
    fun scenarioThatAnOlderJavacSkipsCountsOnlyTheVersionsThatCompileIt() {
        val skippedBy17 = matrix(true, false, true) + (17 to verdicts("17.0.21.1").copy(skippedScenarios = setOf("family/case")))
        val row = VersionedVerdict("family/case", "rule", owner, mapOf(17 to null, 21 to false, 25 to true), setOf(21))

        assertTrue(JavacMatrix.oracleFailures(skippedBy17, listOf(row)).isEmpty())
        assertEquals("family/case | rule | $owner | - | false | true | 21", row.toEntry())
        assertTrue(row.isVersionDependent)
        assertEquals(setOf(21), JavacMatrix.matchingVersions(row, lensViolated = false))
        assertTrue(JavacMatrix.oracleFailures(matrix(true, false, false) + (17 to skippedBy17.getValue(17)), emptyList()).isEmpty())

        val unlisted = JavacMatrix.oracleFailures(skippedBy17, emptyList()).single()
        assertTrue(unlisted, unlisted.contains("family/case | rule | $owner | - | false | true | <javac versions Lens matches>"))
    }

    @Test
    fun skippedScenarioMustBeWrittenAsNotCompiledAndOnlyForTheSkippingVersion() {
        val skippedBy17 = matrix(true, false, false) + (17 to verdicts("17.0.21.1").copy(skippedScenarios = setOf("family/case")))
        val expectsVerdict = row(javac17 = true, javac21 = false, javac25 = false, lensMatches = setOf(21, 25))
        val expectsSkip = VersionedVerdict("family/case", "rule", owner, mapOf(17 to null, 21 to false, 25 to false), setOf(21, 25))

        val missing = JavacMatrix.oracleFailures(skippedBy17, listOf(expectsVerdict)).single()
        assertTrue(missing, missing.contains("the table expects violated=true, the ArchUnit oracle gives a skipped scenario"))
        val compiled = JavacMatrix.oracleFailures(matrix(true, false, false), listOf(expectsSkip)).single()
        assertTrue(compiled, compiled.contains("the table expects a skipped scenario, the ArchUnit oracle gives true"))
    }

    @Test
    fun parsesSkippedScenarioMarkersAndNotCompiledTableCells() {
        val parsed = ArchUnitOracleComparison.parseVerdicts(
            listOf("# archunit=1.4.1 javac=17.0.21.1", "requires-javac\tfamily/case\t21", "other/case\trule\t$owner\tfalse"),
        )
        val table = JavacMatrix.parseTable(listOf("family/case | rule | $owner | - | false | true | 21"))

        assertEquals(setOf("family/case"), parsed.skippedScenarios)
        assertEquals(listOf("other/case"), parsed.scenarios.map { it.id })
        assertEquals(mapOf(17 to null, 21 to false, 25 to true), table.single().violatedByJavac)
    }

    @Test
    fun classWithoutClassFileInAnOlderJavacIsWrittenAsAbsentAndCountsAsNotViolated() {
        val local = "$owner\$1"
        val onlyIn25 = matrix(true, true, true) + (25 to verdicts("25.0.2", "rule\t$owner\ttrue", "rule\t$local\ttrue"))
        val table = JavacMatrix.parseTable(listOf("family/case | rule | $local | absent | absent | true | 17,21"))
        val row = table.single()

        assertEquals(mapOf(17 to false, 21 to false, 25 to true), row.violatedByJavac)
        assertEquals(setOf(17, 21), row.absentInJavac)
        assertEquals("family/case | rule | $local | absent | absent | true | 17,21", row.toEntry())
        assertTrue(row.isVersionDependent)
        assertEquals(setOf(17, 21), JavacMatrix.matchingVersions(row, lensViolated = false))
        assertTrue(JavacMatrix.oracleFailures(onlyIn25, table).isEmpty())

        val unlisted = JavacMatrix.oracleFailures(onlyIn25, emptyList()).single()
        assertTrue(unlisted, unlisted.contains("family/case | rule | $local | absent | absent | true | <javac versions Lens matches>"))
        val present = JavacMatrix.oracleFailures(matrix(true, true, true), listOf(row.copy(className = owner)))
        assertEquals(2, present.size)
        assertTrue(present.first(), present.first().contains("the table expects no class file, the ArchUnit oracle gives violated=true"))
    }

    @Test
    fun versionsThatAgreeWithTheLensVerdictAreTheMatches() {
        val row = row(javac17 = true, javac21 = false, javac25 = false, lensMatches = setOf(21, 25))

        assertEquals(setOf(17), JavacMatrix.matchingVersions(row, lensViolated = true))
        assertEquals(setOf(21, 25), JavacMatrix.matchingVersions(row, lensViolated = false))
    }

    @Test
    fun lensMatchColumnOfTheTableMustFollowTheLiveVerdict() {
        val row = row(javac17 = true, javac21 = false, javac25 = false, lensMatches = setOf(21, 25))
        val silent = JavacMatrix.VERSIONS.associateWith { mapOf("family/case" to emptySet<RuleClass>()) }
        val warns = JavacMatrix.VERSIONS.associateWith { mapOf("family/case" to setOf(RuleClass("rule", owner))) }

        assertTrue(JavacMatrix.lensMatchFailures(listOf(row), silent).isEmpty())

        val failure = JavacMatrix.lensMatchFailures(listOf(row), warns).single()
        assertTrue(failure, failure.contains("ArchUnit Lens warns, which matches javac 17, but the table lists 21,25"))
    }

    @Test
    fun lensVerdictOfEachJavacVersionIsComparedWithTheOracleVerdictOfThatVersion() {
        val row = row(javac17 = true, javac21 = false, javac25 = false, lensMatches = setOf(21, 25))
        val followsTheJdk = mapOf(
            17 to mapOf("family/case" to setOf(RuleClass("rule", owner))),
            21 to mapOf("family/case" to emptySet()),
            25 to mapOf("family/case" to emptySet()),
        )

        assertEquals(setOf(17, 21, 25), JavacMatrix.matchingVersions(row, mapOf(17 to true, 21 to false, 25 to false)))
        val failure = JavacMatrix.lensMatchFailures(listOf(row), followsTheJdk).single()
        assertTrue(
            failure,
            failure.contains("ArchUnit Lens warns with JDK 17, is silent with JDK 21, is silent with JDK 25, which matches javac 17,21,25"),
        )
    }
}
