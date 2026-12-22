package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The specification tables of `DslSpec.kt` are consistent with the checks the parser derives from them: argument
 * checks run by method name over the whole chain, so rows of one name must agree on the check, and every row needs an
 * argument expectation unless the static fact resolver validates it. See "Adding a DSL leaf" in CONTRIBUTING.md.
 */
class DslSpecTableTest {
    @Test
    fun rowsOfOneNameAgreeOnTheArgumentCheck() {
        val conflicts = conflictingChecks(DSL_LEAF_TABLES.flatten())
        assertTrue("Names whose rows declare different argument checks: $conflicts", conflicts.isEmpty())
    }

    @Test
    fun detectsTwoRowsOfOneNameWithDifferentArgumentChecks() {
        val table = listOf(
            DslLeaf("haveSimpleName", DslArguments.Text, setOf(RulePolarity.POSITIVE)) { it },
            DslLeaf("haveSimpleName", DslArguments.None, setOf(RulePolarity.POSITIVE)) { "flag" },
            DslLeaf("areInterfaces", DslArguments.None, setOf(RulePolarity.POSITIVE)) { "flag" },
        )
        assertEquals(
            mapOf("haveSimpleName" to setOf(DslArgumentCheck.TEXT, DslArgumentCheck.NONE)),
            conflictingChecks(CLASS_PREDICATE_LEAVES + table),
        )
    }

    /** The parser indexes each table by name, so a second row of one name in one table would be dropped silently. */
    @Test
    fun everyTableHasOneRowPerName() {
        val duplicates = DSL_LEAF_TABLES.map { table -> duplicateNames(table) }.filter { it.isNotEmpty() }
        assertTrue("Names with more than one row in a table: $duplicates", duplicates.isEmpty())
        assertEquals(setOf("areNotEnums"), duplicateNames(MEMBER_DECLARING_CLASS_PREDICATE_LEAVES + MEMBER_DECLARING_CLASS_PREDICATE_LEAVES.last()))
    }

    @Test
    fun everyRowHasAnArgumentExpectationUnlessTheFactResolverChecksIt() {
        val rows = DSL_LEAF_TABLES.flatten()
        val missing = rows.filter { it.arguments.check != DslArgumentCheck.JAVA_MODIFIER }.map { it.name } - ArchRuleParser.ARGUMENT_EXPECTATION_NAMES
        assertTrue("Rows without an argument expectation: $missing", missing.isEmpty())
        val modifierRows = rows.filter { it.arguments.check == DslArgumentCheck.JAVA_MODIFIER }.map { it.name }.toSet()
        assertEquals(setOf("haveModifier", "doNotHaveModifier", "notHaveModifier"), modifierRows)
        assertTrue("$modifierRows must stay out of the name-keyed expectations", modifierRows.intersect(ArchRuleParser.ARGUMENT_EXPECTATION_NAMES).isEmpty())
        // Member rules have no static fact resolver, so a JavaModifier row there would take any argument.
        assertTrue((MEMBER_TABLES + listOf(MEMBER_DECLARING_CLASS_PREDICATE_LEAVES)).flatten().none { it.arguments.check == DslArgumentCheck.JAVA_MODIFIER })
    }

    /**
     * `ArchRuleFileDependencies` tracks the class that a String argument of these methods names, so a rule is evaluated
     * again when that class appears or disappears: every type-name row, and the entry points that name a class.
     */
    @Test
    fun typeNameArgumentNamesFollowTheTypeNameRows() {
        val typeNameRows = DSL_LEAF_TABLES.flatten().filter { it.arguments.check == DslArgumentCheck.TYPE_NAME }.map { it.name }.toSet()
        assertEquals(typeNameRows + setOf("theClass", "noClass"), ArchRuleParser.TYPE_NAME_ARGUMENT_NAMES)
    }

    /** A subject node changes the node of a subject that the row lists, never adds a subject. */
    @Test
    fun rejectsANodeForASubjectThatTheRowDoesNotList() {
        val anyPolarity = RulePolarity.entries.toSet()
        val constructorNode = mapOf<MemberSubjectKind, (Unit) -> String>(MemberSubjectKind.Constructors to { "constructor flag" })
        val listed = DslLeaf("beStatic", DslArguments.None, anyPolarity, setOf(MemberSubjectKind.Constructors), constructorNode) { "flag" }
        assertEquals(setOf(MemberSubjectKind.Constructors), listed.subjects)
        val error = runCatching {
            DslLeaf("beStatic", DslArguments.None, anyPolarity, setOf(MemberSubjectKind.Fields), constructorNode) { "flag" }
        }.exceptionOrNull()
        assertTrue("$error", error is IllegalArgumentException)
    }

    /** A member rule of either polarity takes the same rows (#159), so a member row cannot state a polarity. */
    @Test
    fun rejectsAMemberRowOfOnePolarity() {
        RulePolarity.entries.forEach { polarity ->
            val error = runCatching {
                DslLeaf("beStatic", DslArguments.None, setOf(polarity), setOf(MemberSubjectKind.Fields)) { "flag" }
            }.exceptionOrNull()
            assertTrue("$polarity: $error", error is IllegalArgumentException)
        }
    }

    private fun conflictingChecks(rows: List<DslLeaf<*, *>>): Map<String, Set<DslArgumentCheck>> = rows
        .groupBy({ it.name }, { it.arguments.check })
        .mapValues { it.value.toSet() }
        .filterValues { it.size > 1 }

    private fun duplicateNames(table: List<DslLeaf<*, *>>): Set<String> = table.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys

    private companion object {
        val MEMBER_TABLES = listOf(MEMBER_PREDICATE_LEAVES, MEMBER_CONDITION_LEAVES)
    }
}
