package io.github.archunitlens.inspections

import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.VersionBehaviorTable
import io.github.archunitlens.testing.COMPARED_ARCHUNIT_JAR_PROPERTY
import io.github.archunitlens.testing.oracleArchUnitJar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Path
import java.util.jar.Attributes
import java.util.jar.JarFile

/**
 * Asserts the verdicts of the reference and the compared ArchUnit release against `archunit-version-dependent.txt`,
 * without an IntelliJ fixture, and that [VersionBehaviorTable] knows exactly the versions the oracle runs. Which release
 * ArchUnit Lens agrees with is asserted by `ArchUnitOracleDifferentialTest`.
 */
class ArchUnitOracleArchUnitVersionTest {
    private val verdictsByRelease: Map<ArchUnitRelease, OracleVerdicts> = mapOf(
        ArchUnitRelease.REFERENCE to verdicts(REFERENCE_VERDICTS_PROPERTY),
        ArchUnitRelease.COMPARED to verdicts(COMPARED_VERDICTS_PROPERTY),
    )

    @Test
    fun oracleVerdictsOfBothReleasesMatchTheVersionTable() {
        val table = ArchUnitVersionMatrix.parseTable(archUnitVersionTableFile.readLines())
        assertTrue("${ArchUnitVersionMatrix.VERSION_TABLE_FILE} has no version-dependent row", table.any { it.isVersionDependent })

        val failures = ArchUnitVersionMatrix.oracleFailures(verdictsByRelease, table)

        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun comparedReleaseIsTheNewestArchUnitTheVersionTableKnows() {
        val newest = VersionBehaviorTable.NEWEST_KNOWN_ARCHUNIT

        assertEquals(newest.toString(), ArchUnitVersionMatrix.archUnitVersion(verdictsByRelease.getValue(ArchUnitRelease.COMPARED)))
        val manifest = JarFile(oracleArchUnitJar(COMPARED_ARCHUNIT_JAR_PROPERTY)).use { it.manifest.mainAttributes }
        assertEquals(newest.toString(), manifest.getValue(Attributes.Name.IMPLEMENTATION_VERSION))
    }

    @Test
    fun catchClauseDependencyStartsBetweenTheReferenceAndTheComparedRelease() {
        val behavior = VersionBehaviorTable.ArchUnitBehavior.CATCH_CLAUSE_DEPENDENCY
        val reference = ArchUnitVersion.parse(ArchUnitVersionMatrix.archUnitVersion(verdictsByRelease.getValue(ArchUnitRelease.REFERENCE)))
        val compared = ArchUnitVersion.parse(ArchUnitVersionMatrix.archUnitVersion(verdictsByRelease.getValue(ArchUnitRelease.COMPARED)))

        assertEquals("The reference ArchUnit $reference reads no catch clause", false, behavior.isPresentIn(reference))
        assertEquals("The compared ArchUnit $compared reads catch clauses", true, behavior.isPresentIn(compared))
    }

    /**
     * The oracle records ArchUnit's wording of every rule, which ArchUnit Lens reproduces for the requirement line of a
     * warning (#180): each rule has a description, each class that violates a rule has its violation messages, and no
     * class that does not, in both releases.
     */
    @Test
    fun everyRuleHasADescriptionAndEveryViolatingClassItsMessages() {
        verdictsByRelease.forEach { (release, verdicts) ->
            verdicts.scenarios.forEach { scenario ->
                assertEquals("$release ${scenario.id}: rules without a description", emptySet<String>(), scenario.rules - scenario.descriptions.keys)
                assertEquals(
                    "$release ${scenario.id}: classes with violation messages",
                    scenario.verdicts.filterValues { it }.keys,
                    scenario.violationMessages.keys,
                )
                scenario.violationMessages.forEach { (ruleClass, messages) ->
                    assertTrue("$release ${scenario.id} $ruleClass: messages $messages", messages.isNotEmpty() && messages.none(String::isBlank))
                }
            }
        }
    }

    /** The rule descriptions do not depend on the ArchUnit release, so one wording serves every supported release. */
    @Test
    fun ruleDescriptionsAreTheSameInTheReferenceAndTheComparedRelease() {
        val descriptions = verdictsByRelease.mapValues { (_, verdicts) -> verdicts.scenarios.associate { it.id to it.descriptions } }
        val reference = descriptions.getValue(ArchUnitRelease.REFERENCE)

        assertTrue("The reference oracle records no rule description", reference.values.any { it.isNotEmpty() })
        assertEquals(reference, descriptions.getValue(ArchUnitRelease.COMPARED))
    }

    private fun verdicts(property: String): OracleVerdicts {
        val path = checkNotNull(System.getProperty(property)) { "System property $property is not set. Run this test through Gradle: ./gradlew test" }
        return ArchUnitOracleComparison.parseVerdicts(File(path).readLines())
    }
}

private const val REFERENCE_VERDICTS_PROPERTY = "archunitlens.oracle.verdicts"
private const val COMPARED_VERDICTS_PROPERTY = "archunitlens.oracle.verdicts.comparedArchUnit"

internal val archUnitVersionTableFile: File = Path.of("src/test/testData/archunitOracle").resolve(ArchUnitVersionMatrix.VERSION_TABLE_FILE).toFile()
