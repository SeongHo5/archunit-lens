package io.github.archunitlens.rules

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.testing.ArchUnitReferenceDsl

/**
 * Every DSL name the parser recognizes must exist in the ArchUnit reference version at the position where the parser
 * accepts it; otherwise no compiling rule can contain it and the parser code for it is dead. The reference types are
 * read as compiled PSI from the JAR that the `test` task attaches, with inherited methods, as a user's chain sees them.
 *
 * Member positions are checked against the union of the member subject types, so a name that only some subjects
 * declare passes. ArchUnit methods that the parser does not support are not listed here: the DSL comparison of the
 * ArchUnit reference version reports upstream additions.
 */
class DslReferenceNameTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    private val reference get() = ArchUnitReferenceDsl(project)

    fun testEveryParserNameExistsInTheReferenceAtItsPosition() {
        val missing = namesMissingFromReference(parserPositions())
        assertTrue("Parser names that ArchUnit does not declare at that position: $missing", missing.isEmpty())
    }

    fun testReportsAParserNameThatTheReferenceDoesNotDeclare() {
        val reference = parserPositions().getValue("MEMBER_CONDITION_LEAF_NAMES").second
        assertTrue(reference.contains("haveNameNotMatching"))
        assertFalse(reference.contains("notHaveNameMatching"))

        val inventedName = ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES + "notHaveNameMatching"
        val withInventedName = parserPositions() + ("MEMBER_CONDITION_LEAF_NAMES" to (inventedName to reference))
        assertEquals(
            mapOf("MEMBER_CONDITION_LEAF_NAMES" to setOf("notHaveNameMatching")),
            namesMissingFromReference(withInventedName),
        )
    }

    /** Parser name set and the reference method names of its position, keyed by the name of the parser set. */
    private fun parserPositions(): Map<String, Pair<Set<String>, Set<String>>> {
        val classesThat = reference.methodNames("ClassesThat")
        val membersThat = reference.methodNames("MembersThat", "MethodsThat", "FieldsThat", "CodeUnitsThat")
        val membersShould = reference.methodNames("MembersShould", "MethodsShould", "FieldsShould", "CodeUnitsShould")
        return mapOf(
            "ARCHUNIT_SUBJECT_ENTRY_POINTS" to (ARCHUNIT_SUBJECT_ENTRY_POINTS to reference.entryPointNames()),
            "CLASS_PREDICATE_LEAF_NAMES" to (ArchRuleParser.CLASS_PREDICATE_LEAF_NAMES to classesThat),
            "CLASS_CONDITION_LEAF_NAMES" to (ArchRuleParser.CLASS_CONDITION_LEAF_NAMES to reference.methodNames("ClassesShould")),
            "CODE_ACCESS_CONDITION_LEAF_NAMES" to (ArchRuleParser.CODE_ACCESS_CONDITION_LEAF_NAMES to reference.methodNames("ClassesShould")),
            "DEPENDENCY_CONDITION_LEAF_NAMES" to (ArchRuleParser.DEPENDENCY_CONDITION_LEAF_NAMES to reference.methodNames("ClassesShould")),
            "DEPENDENCY_TARGET_LEAF_NAMES" to (ArchRuleParser.DEPENDENCY_TARGET_LEAF_NAMES to classesThat),
            "MEMBER_PREDICATE_LEAF_NAMES" to (ArchRuleParser.MEMBER_PREDICATE_LEAF_NAMES to membersThat),
            "MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES" to (ArchRuleParser.MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES to classesThat),
            "MEMBER_CONDITION_LEAF_NAMES" to (ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES to membersShould),
        )
    }

    private fun namesMissingFromReference(positions: Map<String, Pair<Set<String>, Set<String>>>): Map<String, Set<String>> = positions
        .mapValues { (_, namesAndReference) -> namesAndReference.first - namesAndReference.second }
        .filterValues { it.isNotEmpty() }
}
