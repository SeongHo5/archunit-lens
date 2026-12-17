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

    /** The dependency ban has no rows yet; its names still need an argument expectation. */
    @Test
    fun everyLeafNameWithoutARowHasAnArgumentExpectation() {
        val missing = missingExpectations(HAND_KEPT_NAME_SETS, ArchRuleParser.ARGUMENT_EXPECTATION_NAMES)
        assertTrue("Leaf names without an argument expectation: $missing", missing.isEmpty())

        val withFakeLeaf = HAND_KEPT_NAME_SETS + ("DEPENDENCY_CONDITION_LEAF_NAMES" to (ArchRuleParser.DEPENDENCY_CONDITION_LEAF_NAMES + "haveModifier"))
        assertEquals(
            mapOf("DEPENDENCY_CONDITION_LEAF_NAMES" to setOf("haveModifier")),
            missingExpectations(withFakeLeaf, ArchRuleParser.ARGUMENT_EXPECTATION_NAMES),
        )
    }

    /**
     * `ArchRuleFileDependencies` tracks the class that a String argument of these methods names, so a rule is evaluated
     * again when that class appears or disappears: every type-name row.
     */
    @Test
    fun typeNameArgumentNamesFollowTheTypeNameRows() {
        val typeNameRows = DSL_LEAF_TABLES.flatten().filter { it.arguments.check == DslArgumentCheck.TYPE_NAME }.map { it.name }.toSet()
        assertEquals(typeNameRows, ArchRuleParser.TYPE_NAME_ARGUMENT_NAMES)
    }

    /** `memberFallbackReason` names an unresolved type of every member row that takes one. */
    @Test
    fun memberFallbackTypeNamesCoverTheTypeNameRowsOfTheMemberPositions() {
        val typeNameRows = (MEMBER_TABLES + listOf(MEMBER_DECLARING_CLASS_PREDICATE_LEAVES)).flatten()
            .filter { it.arguments.check == DslArgumentCheck.TYPE_NAME }
            .map { it.name }
            .toSet()
        assertEquals(emptySet<String>(), typeNameRows - ArchRuleParser.MEMBER_FALLBACK_TYPE_NAMES)
    }

    /** A subject form changes the polarities or the node of a subject that the row lists, never adds a subject. */
    @Test
    fun rejectsASubjectFormForASubjectThatTheRowDoesNotList() {
        val error = runCatching {
            DslLeaf(
                "beStatic",
                DslArguments.None,
                setOf(RulePolarity.NEGATIVE),
                setOf(MemberSubjectKind.Fields),
                mapOf(MemberSubjectKind.Constructors to SubjectForm(setOf(RulePolarity.POSITIVE))),
            ) { "flag" }
        }.exceptionOrNull()
        assertTrue("$error", error is IllegalArgumentException)
    }

    /** `classFallbackReason` takes one lookup per name from the class predicate and condition rows. */
    @Test
    fun classPredicateAndConditionRowsOfOneNameShareTheirTypeLookup() {
        val lookups = (CLASS_PREDICATE_LEAVES + CLASS_CONDITION_LEAVES)
            .mapNotNull { row -> (row.arguments as? DslArguments.TypeName)?.let { row.name to it.lookup } }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
            .filterValues { it.size > 1 }
        assertTrue("Names with more than one type lookup: $lookups", lookups.isEmpty())
    }

    private fun conflictingChecks(rows: List<DslLeaf<*, *>>): Map<String, Set<DslArgumentCheck>> = rows
        .groupBy({ it.name }, { it.arguments.check })
        .mapValues { it.value.toSet() }
        .filterValues { it.size > 1 }

    private fun duplicateNames(table: List<DslLeaf<*, *>>): Set<String> = table.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys

    private fun missingExpectations(sets: Map<String, Set<String>>, table: Set<String>): Map<String, Set<String>> = sets
        .mapValues { (_, names) -> names - table }
        .filterValues { it.isNotEmpty() }

    private companion object {
        val HAND_KEPT_NAME_SETS = mapOf(
            "DEPENDENCY_CONDITION_LEAF_NAMES" to ArchRuleParser.DEPENDENCY_CONDITION_LEAF_NAMES,
            "DEPENDENCY_TARGET_LEAF_NAMES" to ArchRuleParser.DEPENDENCY_TARGET_LEAF_NAMES,
        )

        val MEMBER_TABLES = listOf(MEMBER_PREDICATE_LEAVES, MEMBER_CONDITION_LEAVES)
    }
}
