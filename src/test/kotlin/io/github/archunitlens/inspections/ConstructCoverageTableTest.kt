package io.github.archunitlens.inspections

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Path

/**
 * Guards the "Java language construct x rule family" table of the ArchUnit oracle corpus without an IntelliJ
 * fixture: every cell is filled, every scenario a cell names exists and holds what the cell promises.
 */
class ConstructCoverageTableTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun everyConstructHasAScenarioOrAReasonForEveryRuleFamily() {
        val table = ConstructCoverageTable.parse(corpusTable.readLines())

        val problems = ConstructCoverageTable.problems(table, scenariosRoot)

        assertTrue(problems.joinToString("\n"), problems.isEmpty())
        assertEquals(table.rows.size * table.columns.size, table.cells.size)
        assertTrue("The table must keep the constructs of #150", table.rows.map { it.id }.containsAll(REQUIRED_ROWS))
        assertTrue("The table must keep the rule families of #150", table.columns.map { it.id }.containsAll(REQUIRED_COLUMNS))
    }

    @Test
    fun aRowAddedWithoutCellsFailsForEveryColumn() {
        val lines = corpusTable.readLines() + "row | typeAnnotation | Type annotations | @Target"
        val table = ConstructCoverageTable.parse(lines)

        val problems = ConstructCoverageTable.problems(table, scenariosRoot)

        assertEquals(problems.toString(), table.columns.size, problems.size)
        assertTrue(problems.toString(), problems.all { it.startsWith("Cell typeAnnotation x ") && it.contains("is missing") })
    }

    @Test
    fun aColumnAddedWithoutCellsFailsForEveryRow() {
        val lines = corpusTable.readLines() + "column | slice | Slices | \\bslices\\("
        val table = ConstructCoverageTable.parse(lines)

        val problems = ConstructCoverageTable.problems(table, scenariosRoot)

        assertEquals(problems.toString(), table.rows.size, problems.size)
        assertTrue(problems.toString(), problems.all { it.contains(" x slice is missing") })
    }

    @Test
    fun aCellWithoutScenariosOrReasonFails() {
        scenario("family/covered", "classes().should().haveSimpleNameEndingWith(\"X\")", "class Thing<T> {}")

        val noField = genericProblems("cell | generic | name")
        val noValue = genericProblems("cell | generic | name |")
        val blankScenario = genericProblems("cell | generic | name | family/covered, ")
        val noReason = genericProblems("cell | generic | name | n/a:")

        val empty = "Cell generic x name is empty. Name a scenario or write 'n/a: <reason>'."
        assertEquals(listOf(empty), noField)
        assertEquals(listOf(empty), noValue)
        assertEquals(listOf(empty), blankScenario)
        assertEquals(listOf("Cell generic x name is not applicable without a reason."), noReason)
    }

    @Test
    fun aMissingCellFails() {
        val problems = problems(
            rows = listOf(GENERIC_ROW),
            columns = listOf(NAME_COLUMN, "column | other | Others | haveSimpleName"),
            cells = listOf("cell | generic | name | n/a: nothing to name"),
        )

        assertEquals(problems.toString(), 1, problems.size)
        assertTrue(problems.single(), problems.single().startsWith("Cell generic x other is missing"))
    }

    @Test
    fun aCellThatIsFilledPasses() {
        scenario("family/covered", "classes().should().haveSimpleNameEndingWith(\"X\")", "class Thing<T> {}")

        assertEquals(emptyList<String>(), genericProblems("cell | generic | name | family/covered"))
        assertEquals(emptyList<String>(), genericProblems("cell | generic | name | n/a: generic classes have no name"))
    }

    @Test
    fun aScenarioMustExistAndHoldTheConstructAndTheRuleFamilyOfItsCell() {
        scenario("family/covered", "classes().should().haveSimpleNameEndingWith(\"X\")", "class Thing<T> {}")
        scenario("family/plain", "classes().should().haveSimpleNameEndingWith(\"X\")", "class Thing {}")
        scenario("family/otherRules", "noClasses().should().dependOnClassesThat().resideInAPackage(\"..a..\")", "class Thing<T> {}")
        File(scenariosRootOfTemporaryFolder(), "family/withoutRules").also { it.mkdirs() }.resolve("Thing.java").writeText("class Thing<T> {}")

        fun problemsOf(scenario: String) = genericProblems("cell | generic | name | $scenario")

        assertEquals(emptyList<String>(), problemsOf("family/covered"))
        assertTrue(problemsOf("family/missing").single().contains("has no ArchitectureRules.java"))
        assertTrue(problemsOf("family/withoutRules").single().contains("has no ArchitectureRules.java"))
        assertTrue(problemsOf("family/plain").single().contains("whose sources hold no Generics"))
        assertTrue(problemsOf("family/otherRules").single().contains("whose rules are no Names rule"))
        assertTrue(problemsOf("family/covered, family/covered").single().contains("more than once"))
    }

    @Test
    fun aRowPatternCanNameAFileOfTheScenario() {
        scenario("family/annotated", "classes().should().haveSimpleNameEndingWith(\"X\")", "class Thing {}", "package-info.java" to "@Deprecated package a;")
        scenario("family/plain", "classes().should().haveSimpleNameEndingWith(\"X\")", "class Thing {}")

        fun problemsOf(scenario: String) = problems(
            columns = listOf("column | name | Names | haveSimpleName"),
            rows = listOf("row | packageInfo | package-info | // file: package-info\\.java"),
            cells = listOf("cell | packageInfo | name | $scenario"),
        )

        assertEquals(emptyList<String>(), problemsOf("family/annotated"))
        assertEquals(1, problemsOf("family/plain").size)
    }

    @Test
    fun aCellOfAnUnknownRowOrColumnFails() {
        val problems = genericProblems("cell | generic | name | n/a: none", "cell | enum | name | n/a: none", "cell | generic | slice | n/a: none")

        assertEquals(problems.toString(), 2, problems.size)
        assertTrue(problems.toString(), problems.all { it.contains("names a row or column that is not defined") })
    }

    @Test
    fun aCellListedTwiceFails() {
        val problems = genericProblems("cell | generic | name | n/a: none", "cell | generic | name | n/a: again")

        assertEquals(listOf("Cell generic x name is listed 2 times (lines 4, 5)."), problems)
    }

    @Test
    fun rejectsMalformedAndRepeatedDefinitions() {
        assertThrows(IllegalArgumentException::class.java) { ConstructCoverageTable.parse(listOf("row | generic | Generics")) }
        assertThrows(IllegalArgumentException::class.java) { ConstructCoverageTable.parse(listOf("column | name | Names | (unclosed")) }
        assertThrows(IllegalArgumentException::class.java) { ConstructCoverageTable.parse(listOf("table | generic")) }
        assertThrows(IllegalArgumentException::class.java) {
            ConstructCoverageTable.parse(listOf("row | generic | Generics | a", "row | generic | Again | b"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ConstructCoverageTable.parse(listOf("column | name | Names | a", "column | name | Again | b"))
        }
    }

    @Test
    fun aRegularExpressionMayContainThePipeSeparator() {
        val table = ConstructCoverageTable.parse(listOf("row | sealed | Sealed types | \\bsealed\\s+\\w+|\\bpermits\\s+\\w+"))

        assertEquals("\\bsealed\\s+\\w+|\\bpermits\\s+\\w+", table.rows.single().sourcePattern.pattern)
    }

    private fun genericProblems(vararg cells: String): List<String> = problems(listOf(GENERIC_ROW), listOf(NAME_COLUMN), cells.toList())

    private fun problems(
        rows: List<String>,
        columns: List<String>,
        cells: List<String>,
    ): List<String> = ConstructCoverageTable.problems(ConstructCoverageTable.parse(listOf("# test table") + rows + columns + cells), scenariosRootOfTemporaryFolder())

    private fun scenario(
        id: String,
        rule: String,
        target: String,
        vararg more: Pair<String, String>,
    ): File {
        val directory = File(scenariosRootOfTemporaryFolder(), id).also { it.mkdirs() }
        directory.resolve("ArchitectureRules.java").writeText("class ArchitectureRules { @ArchTest static final ArchRule r = $rule; }")
        directory.resolve("Thing.java").writeText(target)
        more.forEach { (name, text) -> directory.resolve(name).writeText(text) }
        return directory
    }

    private fun scenariosRootOfTemporaryFolder(): File = temporaryFolder.root
}

private const val GENERIC_ROW = "row | generic | Generics | class\\s+\\w+<"
private const val NAME_COLUMN = "column | name | Names | haveSimpleName"

private val REQUIRED_ROWS = listOf(
    "typeParameter",
    "nestedClass",
    "innerClass",
    "localClass",
    "anonymousClass",
    "record",
    "enum",
    "interface",
    "sealed",
    "packageInfo",
)
private val REQUIRED_COLUMNS = listOf("className", "classAnnotation", "member", "codeAccess", "dependency")

private val corpus: Path = Path.of("src/test/testData/archunitOracle")
private val corpusTable: File = corpus.resolve(ConstructCoverageTable.FILE).toFile()
private val scenariosRoot: File = corpus.resolve("scenarios").toFile()
