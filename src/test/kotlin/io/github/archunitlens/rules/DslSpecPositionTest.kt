package io.github.archunitlens.rules

import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * Every row of a class position table is accepted at its position, and a name is accepted at no class position whose
 * table has no row of that name. The conversion functions look rows up by name, so no per-name branch can exist
 * without a row. The target of a dependency condition is a position of the class predicate table.
 */
class DslSpecPositionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.addFileToProject("com/example/Iface.java", "package com.example; public interface Iface {}")
        myFixture.addFileToProject("com/example/Base.java", "package com.example; public class Base { int field; void run() {} }")
    }

    fun testEveryRowIsAcceptedAtItsPositionOnly() {
        val cases = Position.entries.flatMap { position ->
            Position.entries.flatMap { rowPosition ->
                rowPosition.table.filter { row -> rowPosition == position || row.name !in position.names }
                    .map { row -> Case(position, row, accepted = rowPosition == position) }
            }
        }.distinctBy { Triple(it.position, it.row.name, it.accepted) }
        val outcomes = live(cases.map { it.position.chain(it.row) })
        val mismatches = cases.zip(outcomes).filter { (case, live) -> live != case.accepted }
            .map { (case, live) -> "${case.position.chain(case.row)}: expected live=${case.accepted}, was live=$live" }
        assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())
        assertEquals(Position.entries.sumOf { it.table.size }, cases.count { it.accepted })
        assertEquals("every table has a position", DSL_LEAF_TABLES.toSet(), Position.entries.map { it.table }.toSet())
        assertTrue(cases.any { !it.accepted })
    }

    /** `noClasses()` evaluates a single class condition as a convention only when its row takes a negative rule. */
    fun testOnlyClassConditionRowsThatTakeANegativeRuleAreAcceptedByNoClasses() {
        val outcomes = live(CLASS_CONDITION_LEAVES.map { row -> "noClasses().should().${call(row)}" })
        val accepted = CLASS_CONDITION_LEAVES.zip(outcomes).filter { it.second }.map { it.first.name }
        assertEquals(CLASS_CONDITION_LEAVES.filter { RulePolarity.NEGATIVE in it.polarities }.map { it.name }, accepted)
        assertEquals(listOf("beAnnotatedWith"), accepted)
    }

    private class Case(
        val position: Position,
        val row: DslLeaf<*, *>,
        val accepted: Boolean,
    )

    private enum class Position(val table: List<DslLeaf<*, *>>, private val template: String) {
        CLASS_PREDICATE(CLASS_PREDICATE_LEAVES, "classes().that().%s.should().beInterfaces()"),
        CLASS_CONDITION(CLASS_CONDITION_LEAVES, "classes().should().%s"),

        // After another code access condition, since a single condition of noClasses() may also be a class condition.
        CODE_ACCESS_CONDITION(CODE_ACCESS_CONDITION_LEAVES, "noClasses().should().accessField(Base.class, \"field\").andShould().%s"),
        DEPENDENCY_CONDITION(DEPENDENCY_CONDITION_LEAVES, "noClasses().should().%s.resideInAPackage(\"..a..\")"),
        DEPENDENCY_TARGET(CLASS_PREDICATE_LEAVES, "noClasses().should().dependOnClassesThat().%s"),
        MEMBER_DECLARING_CLASS_PREDICATE(MEMBER_DECLARING_CLASS_PREDICATE_LEAVES, "methods().that().areDeclaredInClassesThat().%s.should().beStatic()"),
        ;

        val names: Set<String> get() = table.map { it.name }.toSet()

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
        )
    }
}
