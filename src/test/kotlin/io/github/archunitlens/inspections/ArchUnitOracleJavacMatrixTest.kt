package io.github.archunitlens.inspections

import io.github.archunitlens.rules.VersionBehaviorTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Path

/**
 * Asserts the verdicts of real ArchUnit for class files compiled with javac 17, 21, and 25 against
 * `version-dependent.txt`, without an IntelliJ fixture.
 *
 * The Gradle build produces one verdict file per javac version, each by running the oracle on a JDK of that
 * version. Which version ArchUnit Lens agrees with is asserted by `ArchUnitOracleDifferentialTest`.
 */
class ArchUnitOracleJavacMatrixTest {
    private val verdictsByJavac: Map<Int, OracleVerdicts> = JavacMatrix.VERSIONS.associateWith { version ->
        val path = checkNotNull(System.getProperty("$VERDICTS_PROPERTY_PREFIX$version")) {
            "System property $VERDICTS_PROPERTY_PREFIX$version is not set. Run this test through Gradle: ./gradlew test"
        }
        ArchUnitOracleComparison.parseVerdicts(File(path).readLines())
    }

    @Test
    fun oracleVerdictsOfEveryJavacVersionMatchTheVersionTable() {
        val table = versionTable()
        assertTrue("$VERSION_TABLE has no version-dependent row", table.any { it.isVersionDependent })

        val failures = JavacMatrix.oracleFailures(verdictsByJavac, table)

        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun ownerOfAnObjectMethodOnAnInterfaceReceiverFollowsTheJavacVersion() {
        val onObject = verdictsByJavacOf("codeAccessOwner/objectMethodOnInterfaceReceiver", "no_Object_toString", RECEIVER_CLASS)
        val onRunnable = verdictsByJavacOf("codeAccessOwner/objectMethodOnInterfaceReceiver", "no_Runnable_toString", RECEIVER_CLASS)

        assertEquals("Runnable.toString() is owned by java.lang.Object only before javac 18", mapOf(17 to true, 21 to false, 25 to false), onObject)
        assertEquals("Runnable.toString() is owned by java.lang.Runnable since javac 18", mapOf(17 to false, 21 to true, 25 to true), onRunnable)
    }

    @Test
    fun versionTableKnowsTheJavacVersionsOfTheMatrix() {
        val onRunnable = verdictsByJavacOf("codeAccessOwner/objectMethodOnInterfaceReceiver", "no_Runnable_toString", RECEIVER_CLASS)
        val fromTable = JavacMatrix.VERSIONS.associateWith { VersionBehaviorTable.JavacBehavior.INTERFACE_OWNS_OBJECT_METHOD.isPresentIn(it) }

        assertEquals(JavacMatrix.VERSIONS.max(), VersionBehaviorTable.NEWEST_KNOWN_JAVAC)
        assertEquals("VersionBehaviorTable agrees with the oracle on the owner of Runnable.toString()", onRunnable, fromTable)
    }

    @Test
    fun innerClassConstructorCallsObjectsRequireNonNullOnlyWithJavac25() {
        val calls = verdictsByJavacOf(
            "codeAccessOwner/innerClassConstructor",
            "no_Objects_requireNonNull",
            "com.example.access.InnerClassConstructor\$Inner",
        )
        val controlInSource = verdictsByJavacOf(
            "codeAccessOwner/innerClassConstructor",
            "no_Objects_requireNonNull",
            "com.example.access.InnerClassConstructor",
        )

        assertEquals(mapOf(17 to false, 21 to false, 25 to true), calls)
        assertEquals("The explicit call in the source is the positive control", mapOf(17 to true, 21 to true, 25 to true), controlInSource)
    }

    private fun verdictsByJavacOf(scenario: String, rule: String, className: String): Map<Int, Boolean?> = verdictsByJavac.mapValues { (_, verdicts) ->
        verdicts.scenarios.firstOrNull { it.id == scenario }?.verdicts?.get(RuleClass(rule, className))
    }

    private fun versionTable(): List<VersionedVerdict> = JavacMatrix.parseTable(versionTableFile.readLines())
}

private const val VERDICTS_PROPERTY_PREFIX = "archunitlens.oracle.verdicts.javac"
private const val VERSION_TABLE = JavacMatrix.VERSION_TABLE_FILE
private const val RECEIVER_CLASS = "com.example.access.ObjectMethodOnInterfaceReceiver"

internal val versionTableFile: File = Path.of("src/test/testData/archunitOracle").resolve(JavacMatrix.VERSION_TABLE_FILE).toFile()
