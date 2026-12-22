package io.github.archunitlens.rules

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.RealJdkProjectDescriptor
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.addArchUnitJavaModifierDeclaration

/**
 * Every row of a specification table is accepted at its position, and a name is accepted at no position whose table has
 * no row of that name. At a member position a row is accepted in a rule of exactly the subjects that its subject column
 * lists, of either polarity. The conversion functions look rows up by name, so no per-name branch can exist without a
 * row. The target of a dependency condition is a position of the class predicate table.
 */
class DslSpecPositionTest : BasePlatformTestCase() {
    /** Without a JDK, `theClass(Class)` and `theClass(String)` are ambiguous, since neither parameter type resolves. */
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.addFileToProject("com/example/Iface.java", "package com.example; public interface Iface {}")
        myFixture.addFileToProject("com/example/Base.java", "package com.example; public class Base { int field; void run() {} }")
    }

    fun testEveryRowIsAcceptedAtItsPositionOnly() {
        val cases = POSITIONS.flatMap { position ->
            DSL_LEAF_TABLES.flatMap { table ->
                table.filter { row -> table === position.table || row.name !in position.names }
                    .map { row -> Case(position, table, row, accepted = table === position.table && position.takes(row)) }
            }
        }.distinctBy { Triple(it.position.chain(it.row), it.table === it.position.table, it.accepted) }
        val outcomes = live(cases.map { it.position.chain(it.row) })
        val mismatches = cases.zip(outcomes).filter { (case, live) -> live != case.accepted }
            .map { (case, live) -> "${case.position.chain(case.row)}: expected live=${case.accepted}, was live=$live" }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
        val acceptedRows = cases.filter { it.accepted }.map { DSL_LEAF_TABLES.indexOfFirst { table -> table === it.table } to it.row.name }.toSet()
        val allRows = DSL_LEAF_TABLES.flatMapIndexed { index, table -> table.map { index to it.name } }.toSet()
        assertEquals("Rows that no position accepts", emptySet<Pair<Int, String>>(), allRows - acceptedRows)
        assertTrue(cases.any { !it.accepted && it.table === it.position.table })
        assertTrue(cases.any { !it.accepted && it.table !== it.position.table })
    }

    /**
     * Every class condition is evaluated in rules of both polarities, alone and on either side of `andShould()` and
     * `orShould()`, for every entry point of a class subject (#159); the conditions that are matched access by access or
     * dependency by dependency are evaluated in negative rules only, and never next to a class condition.
     */
    fun testClassConditionRowsAreAcceptedByBothPolaritiesAndOnEitherSideOfAJoin() {
        val entryPoints = ARCHUNIT_ENTRY_POINTS.filterIsInstance<SubjectEntryPoint>().filter { it.path == EntryPointPath.CLASS_RULE }
        assertEquals(setOf("classes", "noClasses", "theClass", "noClass"), entryPoints.map { it.name }.toSet())
        entryPoints.forEach { entry ->
            val start = "${entry.name}(${if (entry.argument == EntryPointArgument.CLASS) "Base.class" else ""}).should()"
            val templates = listOf("$start.%s") + listOf("andShould", "orShould").flatMap { join ->
                listOf("$start.beEnums().$join().%s", "$start.%s.$join().beEnums()")
            }
            templates.forEach { template ->
                val outcomes = live(CLASS_CONDITION_LEAVES.map { row -> template.format(call(row)) })
                assertEquals(template, emptyList<String>(), CLASS_CONDITION_LEAVES.zip(outcomes).filterNot { it.second }.map { it.first.name })
                val accesses = live(CODE_ACCESS_CONDITION_LEAVES.map { row -> template.format(call(row)) })
                val alone = template == templates.first()
                assertEquals(template, setOf(alone && entry.polarity == RulePolarity.NEGATIVE), accesses.toSet())
            }
        }
    }

    /** The subject column lists only member subjects, and only member positions have one. */
    fun testOnlyMemberRowsHaveASubjectColumn() {
        val memberTables = listOf(MEMBER_PREDICATE_LEAVES, MEMBER_CONDITION_LEAVES)
        DSL_LEAF_TABLES.forEach { table ->
            val withSubjects = table.filter { it.subjects.isNotEmpty() }.map { it.name }
            if (memberTables.any { it === table }) {
                assertEquals("Member rows without subjects", table.map { it.name }, withSubjects)
            } else {
                assertEquals("Class rows with subjects", emptyList<String>(), withSubjects)
            }
        }
        assertEquals(MEMBER_SUBJECTS.toSet(), memberTables.flatten().flatMap { it.subjects }.toSet())
    }

    private class Case(
        val position: Position,
        val table: List<DslLeaf<*, *>>,
        val row: DslLeaf<*, *>,
        val accepted: Boolean,
    )

    /**
     * A position of a rule chain in a rule of one entry point; [template] puts a call there. [subject] is the member subject
     * of the rule, or `null` for a class position, where every row of [table] is accepted in a rule of [polarity].
     */
    private class Position(
        val table: List<DslLeaf<*, *>>,
        val template: String,
        val polarity: RulePolarity,
        val subject: MemberSubjectKind? = null,
    ) {
        val names: Set<String> = table.map { it.name }.toSet()

        fun takes(row: DslLeaf<*, *>): Boolean = polarity in row.polarities && (subject == null || subject in row.subjects)

        fun chain(row: DslLeaf<*, *>): String = template.format(call(row))
    }

    /** Whether each chain becomes a live rule, all of them fields of one rules file. */
    private fun live(chains: List<String>): List<Boolean> {
        val file = myFixture.configureByText(
            "ArchitectureRules.java",
            buildString {
                appendLine("import com.example.Base;")
                appendLine("import com.example.Iface;")
                appendLine("import com.tngtech.archunit.junit.ArchTest;")
                appendLine("import com.tngtech.archunit.lang.ArchRule;")
                appendLine("import com.tngtech.archunit.core.domain.JavaModifier;")
                appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;")
                appendLine("class ArchitectureRules {")
                chains.forEachIndexed { index, chain -> appendLine("    @ArchTest static final ArchRule rule$index = $chain;") }
                appendLine("}")
            },
        )
        val sources = ArchRuleSourceFinder.findInFile(file).associateBy { it.ruleName }
        return chains.indices.map { index -> ArchRuleParser.discover(sources.getValue("rule$index"))?.liveRule != null }
    }

    private companion object {
        /** A call of the row's method with arguments that its check accepts and its reader reads at its own position. */
        fun call(row: DslLeaf<*, *>): String = "${row.name}(${ARGUMENTS.getValue(row.arguments.check)})"

        val ARGUMENTS = mapOf(
            DslArgumentCheck.NONE to "",
            DslArgumentCheck.TEXT to "\"A\"",
            DslArgumentCheck.REGEX to "\".*A\"",
            DslArgumentCheck.TYPE_NAME to "Iface.class",
            DslArgumentCheck.PACKAGE_IDENTIFIER to "\"..a..\"",
            DslArgumentCheck.PACKAGE_IDENTIFIERS to "\"..a..\", \"..b..\"",
            DslArgumentCheck.JAVA_MODIFIER to "JavaModifier.FINAL",
            DslArgumentCheck.OWNER_AND_NAME to "Base.class, \"field\"",
            DslArgumentCheck.METHOD_TARGET to "Base.class, \"run\"",
            DslArgumentCheck.CONSTRUCTOR_TARGET to "Base.class",
            DslArgumentCheck.PARAMETER_TYPES to "Iface.class, int.class",
        )

        val POSITIONS: List<Position> = listOf(
            Position(CLASS_PREDICATE_LEAVES, "classes().that().%s.should().beInterfaces()", RulePolarity.POSITIVE),
            Position(CLASS_CONDITION_LEAVES, "classes().should().%s", RulePolarity.POSITIVE),
            // After another code access condition, since a single condition of noClasses() may also be a class condition.
            Position(CODE_ACCESS_CONDITION_LEAVES, "noClasses().should().accessField(Base.class, \"field\").andShould().%s", RulePolarity.NEGATIVE),
            Position(DEPENDENCY_CONDITION_LEAVES, "noClasses().should().%s.resideInAPackage(\"..a..\")", RulePolarity.NEGATIVE),
            Position(DEPENDENCY_CONDITION_LEAVES, "classes().should().%s.resideInAPackage(\"..a..\")", RulePolarity.POSITIVE),
            Position(CLASS_PREDICATE_LEAVES, "noClasses().should().dependOnClassesThat().%s", RulePolarity.NEGATIVE),
            Position(CLASS_PREDICATE_LEAVES, "classes().should().onlyDependOnClassesThat().%s", RulePolarity.POSITIVE),
            Position(MEMBER_DECLARING_CLASS_PREDICATE_LEAVES, "methods().that().areDeclaredInClassesThat().%s.should().beStatic()", RulePolarity.POSITIVE),
        ) + MEMBER_ENTRY_POINTS.flatMap { entry ->
            listOf(
                Position(MEMBER_PREDICATE_LEAVES, "${entry.name}().that().%s.should().${entry.condition}", entry.polarity, entry.subject),
                Position(MEMBER_CONDITION_LEAVES, "${entry.name}().should().%s", entry.polarity, entry.subject),
            )
        }
    }
}

/**
 * The member entry points that the parser takes: the rows of [ARCHUNIT_ENTRY_POINTS] of the member rule path, with their
 * subject, their polarity, and a condition that a rule of them takes, which completes a chain whose selector is tested.
 * [DslSpecPositionTest] proves that each member row is accepted at exactly the entry points whose subject its subject
 * column lists, and the DSL appendix of the support matrix lists those entry points as the subjects of the row. An entry
 * point whose row moves to the member rule path is listed here without an edit.
 */
internal val MEMBER_ENTRY_POINTS: List<MemberEntryPoint> = ARCHUNIT_ENTRY_POINTS
    .filterIsInstance<SubjectEntryPoint>()
    .filter { it.path == EntryPointPath.MEMBER_RULE }
    .map { row ->
        val subject = checkNotNull(row.memberSubject)
        // The first condition without an argument that a rule of the entry point takes.
        val condition = MEMBER_CONDITION_LEAVES.first { it.arguments == DslArguments.None && subject in it.subjects }
        MemberEntryPoint(row.name, subject, row.polarity, "${condition.name}()")
    }

internal class MemberEntryPoint(
    val name: String,
    val subject: MemberSubjectKind,
    val polarity: RulePolarity,
    val condition: String,
) {
    /** Whether a rule of this entry point takes [row], by the subject column of the row. */
    fun takes(row: DslLeaf<*, *>): Boolean = subject in row.subjects
}
