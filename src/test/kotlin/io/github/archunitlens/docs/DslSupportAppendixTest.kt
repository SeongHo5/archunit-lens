package io.github.archunitlens.docs

import io.github.archunitlens.rules.ARCHUNIT_ENTRY_POINTS
import io.github.archunitlens.rules.ArchitectureEntryPoint
import io.github.archunitlens.rules.CLASS_CONDITION_LEAVES
import io.github.archunitlens.rules.CLASS_PREDICATE_LEAVES
import io.github.archunitlens.rules.CODE_ACCESS_CONDITION_LEAVES
import io.github.archunitlens.rules.DEPENDENCY_CONDITION_LEAVES
import io.github.archunitlens.rules.DSL_LEAF_TABLES
import io.github.archunitlens.rules.DslArguments
import io.github.archunitlens.rules.DslEntryPoint
import io.github.archunitlens.rules.DslLeaf
import io.github.archunitlens.rules.EntryPointArgument
import io.github.archunitlens.rules.EntryPointPath
import io.github.archunitlens.rules.MEMBER_CONDITION_LEAVES
import io.github.archunitlens.rules.MEMBER_DECLARING_CLASS_PREDICATE_LEAVES
import io.github.archunitlens.rules.MEMBER_ENTRY_POINTS
import io.github.archunitlens.rules.MEMBER_PREDICATE_LEAVES
import io.github.archunitlens.rules.MEMBER_SUBJECTS
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PrefixEntryPoint
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.SubjectEntryPoint
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.TypeLookup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Path

/**
 * The appendix "Appendix: supported DSL methods" of `docs/rule-support-matrix.md` is the rendering of the rows of
 * [DSL_LEAF_TABLES], so a row cannot be added, changed or removed without the document. A failure prints the expected
 * block; replace the block between the two marker comments, markers included, with it. No Gradle task writes the
 * block: this test is its only writer.
 *
 * Format: one table per entry of [DSL_LEAF_TABLES], in that order, under the title of its [AppendixPosition]; one row
 * per method, sorted by name so that a new row has one place to go, whatever the order of the specification table. A new
 * table of the specification (a member position or an entry point) only needs an [AppendixPosition] in [POSITIONS]: a
 * table without one, and a position without a table, fail [testEveryTableHasOneTitleAndEveryTitleOneTable].
 *
 * A table of a member position, whose rows have a subject column, has the column Subjects in place of Polarity: the
 * positive entry points of [MEMBER_ENTRY_POINTS] that take the row. The negative entry point of a subject takes the same
 * rows, which the description of the table says and [testBothPolaritiesOfAMemberSubjectTakeTheSameRows] checks.
 *
 * The block begins with the rows of [ARCHUNIT_ENTRY_POINTS], the entry point table, sorted by name in the same way.
 */
class DslSupportAppendixTest {
    @Test
    fun testAppendixOfTheMatrixIsTheRenderingOfTheDslSpecificationRows() {
        val matrix = Path.of(MATRIX).toFile().readText()
        val mismatch = appendixMismatch(matrix, renderAppendix(DSL_LEAF_TABLES, POSITIONS, ARCHUNIT_ENTRY_POINTS))
        assertNull(mismatch, mismatch)
    }

    @Test
    fun testEveryEntryPointIsRenderedOnceBeforeTheMethodTables() {
        val body = renderAppendix(DSL_LEAF_TABLES, POSITIONS, ARCHUNIT_ENTRY_POINTS).lines()
        assertEquals("### $ENTRY_POINT_TITLE", body[1])
        val section = body.drop(2).takeWhile { !it.startsWith("### ") }
        val rows = section.filter { it.startsWith("| `") }
        assertEquals(ARCHUNIT_ENTRY_POINTS.map { it.name }.sorted(), rows.map { it.substringAfter("| `").substringBefore("`") })
        assertEquals(
            "| `noConstructors` | none | constructors | negative | yes (member rules) | yes |",
            rows.single { it.startsWith("| `noConstructors`") },
        )
        assertEquals(
            "| `theClass` | `Class` or class name | one class | positive | yes (class rules) | yes |",
            rows.single { it.startsWith("| `theClass`") },
        )
        assertEquals("| `priority` | `Priority` | n/a | n/a | as the entry point after it | no |", rows.single { it.startsWith("| `priority`") })
        assertEquals("| `layeredArchitecture` | none | layers | n/a | yes | no |", rows.single { it.startsWith("| `layeredArchitecture`") })
    }

    @Test
    fun testEveryTableHasOneTitleAndEveryTitleOneTable() {
        val untitled = DSL_LEAF_TABLES.filter { table -> POSITIONS.none { it.table === table } }
        assertTrue("A table of DSL_LEAF_TABLES has no AppendixPosition in POSITIONS: add a title for it", untitled.isEmpty())
        val stale = POSITIONS.filter { position -> DSL_LEAF_TABLES.none { it === position.table } }.map { it.title }
        assertTrue("AppendixPosition of a table that is not in DSL_LEAF_TABLES: $stale", stale.isEmpty())
        assertEquals(POSITIONS.size, POSITIONS.map { it.table }.distinct().size)

        val failure = runCatching { renderAppendix(DSL_LEAF_TABLES, POSITIONS.drop(1)) }.exceptionOrNull()
        assertNotNull("A table without a title must not render", failure)
        assertTrue(failure!!.message!!.contains("no AppendixPosition"))
    }

    @Test
    fun testEveryRowIsRenderedOnceUnderItsTable() {
        val body = renderAppendix(DSL_LEAF_TABLES, POSITIONS).lines()
        for (position in POSITIONS) {
            val section = body.dropWhile { it != "### ${position.title}" }.drop(1).takeWhile { !it.startsWith("### ") }
            val rows = section.filter { it.startsWith("| `") }
            assertEquals(position.title, position.table.map { it.name }.sorted(), rows.map { it.substringAfter("| `").substringBefore("`") })
        }
    }

    /** Negative control: a removed row, or a row that was added without the document, fails and prints the expected block. */
    @Test
    fun testReportsARemovedRowAndPrintsTheExpectedBlock() {
        val expected = renderAppendix(DSL_LEAF_TABLES, POSITIONS)
        val document = "# Matrix\n\n$expected\n\nTail\n"
        assertNull(appendixMismatch(document, expected))
        assertNull("The check must not depend on the line endings of the checkout", appendixMismatch(document.replace("\n", "\r\n"), expected))

        val removedRow = expected.lines().first { it.startsWith("| `haveSimpleNameEndingWith` |") }
        val withoutRow = document.replace("$removedRow\n", "")
        assertFalse(withoutRow == document)
        val message = appendixMismatch(withoutRow, expected)
        assertNotNull(message)
        assertTrue(message!!, message.contains(expected))
        assertTrue(message, message.contains(removedRow))

        val extraRow = document.replace(removedRow, "$removedRow\n| `haveSimpleNameEndsWith` | text | n/a | positive |")
        assertTrue(appendixMismatch(extraRow, expected)!!.contains(expected))
    }

    @Test
    fun testReportsMissingAndRepeatedMarkers() {
        val expected = renderAppendix(DSL_LEAF_TABLES, POSITIONS)
        val withoutMarkers = appendixMismatch("# Matrix\n", expected)
        assertNotNull(withoutMarkers)
        assertTrue(withoutMarkers!!.contains(expected))
        assertNotNull(appendixMismatch("$expected\n$expected\n", expected))
        assertNotNull(appendixMismatch("$END\n$START\n", expected))
    }

    /** A new table is rendered under its own title, in the order of the list. */
    @Test
    fun testRendersAConstructedTableWithItsTitle() {
        val table: List<DslLeaf<*, *>> = listOf(
            DslLeaf("haveName", DslArguments.Text, setOf(RulePolarity.POSITIVE, RulePolarity.NEGATIVE)) { it },
            DslLeaf("beStatic", DslArguments.None, setOf(RulePolarity.NEGATIVE)) { "static" },
            DslLeaf("areAssignableTo", DslArguments.TypeName(TypeLookup.RESOLVED_INTERFACE), setOf(RulePolarity.POSITIVE)) { it },
        )
        val rendered = renderAppendix(listOf(table), listOf(AppendixPosition(table, "Member conditions", "Constructed.")))
        assertEquals(
            listOf(
                START,
                "### Member conditions",
                "",
                "Constructed.",
                "",
                "| Method | Arguments | Must the target resolve | Polarity |",
                "| --- | --- | --- | --- |",
                "| `areAssignableTo` | type name (`Class` or name string) | yes (an interface on the class path) | positive |",
                "| `beStatic` | none | n/a | negative |",
                "| `haveName` | text | n/a | positive, negative |",
                END,
            ),
            rendered.lines(),
        )
    }

    /** At a member position, the Subjects column lists the positive entry points of the subjects that take the row. */
    @Test
    fun testRendersTheSubjectsOfAMemberTable() {
        val anyPolarity = setOf(RulePolarity.POSITIVE, RulePolarity.NEGATIVE)
        val table: List<DslLeaf<*, *>> = listOf(
            DslLeaf("bePublic", DslArguments.None, anyPolarity, MEMBER_SUBJECTS.toSet()) { "public" },
            DslLeaf("beStatic", DslArguments.None, anyPolarity, setOf(MemberSubjectKind.Methods, MemberSubjectKind.Fields)) { "static" },
            DslLeaf("haveName", DslArguments.Text, anyPolarity, setOf(MemberSubjectKind.Constructors)) { it },
        )
        val rendered = renderAppendix(listOf(table), listOf(AppendixPosition(table, "Member conditions", "Constructed.")))
        assertEquals(
            listOf(
                START,
                "### Member conditions",
                "",
                "Constructed.",
                "",
                "| Method | Subjects | Arguments | Must the target resolve |",
                "| --- | --- | --- | --- |",
                "| `bePublic` | `members()`, `fields()`, `codeUnits()`, `methods()`, `constructors()` | none | n/a |",
                "| `beStatic` | `fields()`, `methods()` | none | n/a |",
                "| `haveName` | `constructors()` | text | n/a |",
                END,
            ),
            rendered.lines(),
        )
    }

    /** The Subjects column names only the positive entry point of a subject, so the negative one must take the same rows. */
    @Test
    fun testBothPolaritiesOfAMemberSubjectTakeTheSameRows() {
        val expected = MEMBER_SUBJECTS.flatMap { subject -> RulePolarity.entries.map { subject to it } }.toSet()
        assertEquals(expected, MEMBER_ENTRY_POINTS.map { it.subject to it.polarity }.toSet())
        val rows = (MEMBER_PREDICATE_LEAVES + MEMBER_CONDITION_LEAVES + MEMBER_DECLARING_CLASS_PREDICATE_LEAVES)
        assertEquals(emptyList<String>(), rows.filter { it.polarities != RulePolarity.entries.toSet() }.map { it.name })
    }

    companion object {
        private const val MATRIX = "docs/rule-support-matrix.md"
        const val START = "<!-- dsl-appendix:start -->"
        const val END = "<!-- dsl-appendix:end -->"

        /** The title and the sentence under it of one table of [DSL_LEAF_TABLES]; the table is matched by identity. */
        internal class AppendixPosition(
            val table: List<DslLeaf<*, *>>,
            val title: String,
            val description: String,
        )

        private const val SUBJECTS_COLUMN = "The Subjects column lists the entry points whose rules take the method; the " +
            "negative entry point of the same subject, such as `noMethods()` for `methods()`, takes it too. A rule with " +
            "another member subject, whose ArchUnit type does not declare the method, does not compile."

        internal val POSITIONS: List<AppendixPosition> = listOf(
            AppendixPosition(
                CLASS_PREDICATE_LEAVES,
                "Class predicates after `that()`",
                "Selectors after `classes().that()` and `noClasses().that()`, and the target class predicate after a dependency " +
                    "condition below. A positive rule starts with `classes()`, a negative rule with `noClasses()`. `theClass(...)` " +
                    "and `noClass(...)` take no selector, as in ArchUnit.",
            ),
            AppendixPosition(
                CLASS_CONDITION_LEAVES,
                "Class conditions after `should()`",
                "Conditions after `should()` in a rule of `classes()` or `theClass(...)`, which are positive, or `noClasses()` or " +
                    "`noClass(...)`, which are negative, joined left to right by `andShould()` and `orShould()`, and never together " +
                    "with the code access and dependency conditions below.",
            ),
            AppendixPosition(
                CODE_ACCESS_CONDITION_LEAVES,
                "Code access conditions after `should()`",
                "Conditions that the inspection matches access by access. Only a `noClasses()` or `noClass(...)` rule takes them, " +
                    "joined by `andShould()` and `orShould()`, and never together with other class conditions.",
            ),
            AppendixPosition(
                DEPENDENCY_CONDITION_LEAVES,
                "Dependency conditions after `should()`",
                "Conditions that the inspection matches dependency by dependency. A rule of the listed polarity takes one as its " +
                    "whole condition, followed by one class predicate of the first table that selects the target classes: a " +
                    "negative rule forbids them, and a positive rule allows no other class.",
            ),
            AppendixPosition(
                MEMBER_DECLARING_CLASS_PREDICATE_LEAVES,
                "Class predicates after `areDeclaredInClassesThat()`",
                "Predicates on the declaring class in a member rule such as `methods().that().areDeclaredInClassesThat()`. " +
                    "The rules of every member entry point take them, of either polarity.",
            ),
            AppendixPosition(
                MEMBER_PREDICATE_LEAVES,
                "Member predicates after `that()`",
                "Predicates on the member itself after `that()` of a member rule, such as `methods().that()`. $SUBJECTS_COLUMN",
            ),
            AppendixPosition(
                MEMBER_CONDITION_LEAVES,
                "Member conditions after `should()`",
                "Conditions after `should()` of a member rule, such as `noFields().should()`, joined by `andShould()` and " +
                    "`orShould()`. $SUBJECTS_COLUMN",
            ),
        )

        private val HEADER = listOf("| Method | Arguments | Must the target resolve | Polarity |", "| --- | --- | --- | --- |")
        private val MEMBER_HEADER = listOf("| Method | Subjects | Arguments | Must the target resolve |", "| --- | --- | --- | --- |")

        const val ENTRY_POINT_TITLE = "Entry points"

        private const val ENTRY_POINT_DESCRIPTION = "The public static methods of `ArchRuleDefinition`, and `layeredArchitecture()` and " +
            "`onionArchitecture()` of `Architectures`, that begin a rule. " +
            "`priority(...)` begins none itself: the entry point of the `Creator` it returns follows it, and the rule has the " +
            "verdict that it has without the priority. The rules of an entry point that is not evaluated keep their subject " +
            "and polarity as metadata."

        private val ENTRY_POINT_HEADER = listOf(
            "| Entry point | Arguments | Subject | Polarity | Evaluated | After `priority(...)` |",
            "| --- | --- | --- | --- | --- | --- |",
        )

        /**
         * The marked block, markers included: the rows of [entryPoints], when there are any, then the tables of [tables]
         * under the titles of [positions], one row per method.
         */
        internal fun renderAppendix(
            tables: List<List<DslLeaf<*, *>>>,
            positions: List<AppendixPosition>,
            entryPoints: List<DslEntryPoint> = emptyList(),
        ): String {
            val entryPointSection = entryPoints.takeIf { it.isNotEmpty() }?.let { rows ->
                val lines = rows.sortedBy { it.name }.map { row ->
                    val onCreator = if (row.onCreator) "yes" else "no"
                    when (row) {
                        is PrefixEntryPoint -> "| `${row.name}` | ${entryPointArgument(row.argument)} | n/a | n/a | as the entry point after it | $onCreator |"
                        is ArchitectureEntryPoint -> "| `${row.name}` | ${entryPointArgument(row.argument)} | layers | n/a | " +
                            "${if (row.chainType == null) "no (metadata only)" else "yes"} | $onCreator |"
                        is SubjectEntryPoint -> "| `${row.name}` | ${entryPointArgument(row.argument)} | ${subject(row.subject)} | " +
                            "${polarities(setOf(row.polarity))} | ${evaluated(row.path)} | $onCreator |"
                    }
                }
                (listOf("### $ENTRY_POINT_TITLE", "", ENTRY_POINT_DESCRIPTION, "") + ENTRY_POINT_HEADER + lines).joinToString("\n")
            }
            val sections = listOfNotNull(entryPointSection) + tables.map { table ->
                val position = positions.firstOrNull { it.table === table }
                    ?: error("A table of DSL_LEAF_TABLES (first row ${table.firstOrNull()?.name}) has no AppendixPosition: add a title for it")
                val bySubject = table.any { it.subjects.isNotEmpty() }
                val rows = table.sortedBy { it.name }.map { leaf ->
                    val argumentCells = "${arguments(leaf.arguments)} | ${mustResolve(leaf.arguments)}"
                    if (bySubject) {
                        "| `${leaf.name}` | ${subjects(leaf)} | $argumentCells |"
                    } else {
                        "| `${leaf.name}` | $argumentCells | ${polarities(leaf.polarities)} |"
                    }
                }
                val header = if (bySubject) MEMBER_HEADER else HEADER
                (listOf("### ${position.title}", "", position.description, "") + header + rows).joinToString("\n")
            }
            return (listOf(START) + sections.joinToString("\n\n") + END).joinToString("\n")
        }

        /** The positive entry points that take [leaf], in the order of [MEMBER_SUBJECTS]. */
        private fun subjects(leaf: DslLeaf<*, *>): String = MEMBER_ENTRY_POINTS
            .filter { it.polarity == RulePolarity.POSITIVE && it.takes(leaf) }
            .sortedBy { MEMBER_SUBJECTS.indexOf(it.subject) }
            .joinToString(", ") { "`${it.name}()`" }

        private fun entryPointArgument(argument: EntryPointArgument): String = when (argument) {
            EntryPointArgument.NONE -> "none"
            EntryPointArgument.CLASS -> "`Class` or class name"
            EntryPointArgument.CLASSES_TRANSFORMER -> "`ClassesTransformer`"
            EntryPointArgument.PRIORITY -> "`Priority`"
        }

        private fun subject(subject: SubjectKind): String = when (subject) {
            SubjectKind.Classes -> "classes"
            SubjectKind.SingleClass -> "one class"
            SubjectKind.Members -> "members"
            SubjectKind.Fields -> "fields"
            SubjectKind.CodeUnits -> "code units"
            SubjectKind.Constructors -> "constructors"
            SubjectKind.Methods -> "methods"
            is SubjectKind.CustomTransformer -> "objects of the transformer"
            SubjectKind.Layers -> "layers"
            SubjectKind.NotDetermined -> "not determined"
        }

        private fun evaluated(path: EntryPointPath): String = when (path) {
            EntryPointPath.CLASS_RULE -> "yes (class rules)"
            EntryPointPath.MEMBER_RULE -> "yes (member rules)"
            EntryPointPath.METADATA_ONLY -> "no (metadata only)"
        }

        /** The argument kind in words. The `when` is exhaustive, so a new kind of [DslArguments] fails to compile here. */
        private fun arguments(arguments: DslArguments<*>): String = when (arguments) {
            DslArguments.None -> "none"
            DslArguments.Text -> "text"
            DslArguments.RegularExpression -> "regular expression"
            is DslArguments.TypeName -> "type name (`Class` or name string)"
            is DslArguments.PackageIdentifiers -> if (arguments.single) "package identifier" else "package identifiers (one or more)"
            DslArguments.JavaModifier -> "`JavaModifier`"
            DslArguments.OwnerAndName -> "owner class, field name"
            DslArguments.MethodTarget -> "owner class, method name, parameter classes"
            DslArguments.ConstructorTarget -> "owner class, parameter classes"
            DslArguments.ParameterTypes -> "parameter classes (one class literal per parameter)"
        }

        private fun mustResolve(arguments: DslArguments<*>): String = when (arguments) {
            is DslArguments.TypeName -> when (arguments.lookup) {
                TypeLookup.QUALIFIED_NAME -> "no (a String is used as written)"
                TypeLookup.RESOLVED_CLASS -> "yes (a class on the class path)"
                TypeLookup.RESOLVED_INTERFACE -> "yes (an interface on the class path)"
            }
            DslArguments.OwnerAndName, DslArguments.MethodTarget, DslArguments.ConstructorTarget -> "yes (the owner must be a class)"
            DslArguments.ParameterTypes -> "yes (each class literal)"
            else -> "n/a"
        }

        private fun polarities(polarities: Set<RulePolarity>): String = RulePolarity.entries
            .filter { it in polarities }
            .joinToString(", ") { it.name.lowercase() }

        /**
         * `null` when the block of [document] between the markers equals [expected]; otherwise a message that names the
         * first differing line and prints the expected block. Line endings are ignored, for a checkout with CRLF.
         */
        internal fun appendixMismatch(
            document: String,
            expected: String,
        ): String? {
            val text = document.replace("\r\n", "\n")
            val start = text.indexOf(START)
            val end = text.indexOf(END)
            val once = text.split(START).size == 2 && text.split(END).size == 2
            if (!once || start > end) {
                return "$MATRIX must contain the marker comments $START and $END once each, in this order, at the end of " +
                    "\"Appendix: supported DSL methods\". Add this block:\n$expected"
            }
            val actual = text.substring(start, end + END.length)
            if (actual == expected) return null
            val actualLines = actual.lines()
            val expectedLines = expected.lines()
            val line = (0 until maxOf(actualLines.size, expectedLines.size)).first { actualLines.getOrNull(it) != expectedLines.getOrNull(it) }
            return "The DSL appendix of $MATRIX differs from the rows of DslSpec.kt at line ${line + 1} of the block " +
                "(document: ${actualLines.getOrNull(line) ?: "<end of block>"}, rows: ${expectedLines.getOrNull(line) ?: "<end of block>"}). " +
                "Replace the block between the markers, markers included, with:\n$expected"
        }
    }
}
