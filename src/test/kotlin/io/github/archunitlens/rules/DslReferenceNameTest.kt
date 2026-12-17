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
 * Member positions are checked against the union of the member subject types, and each member row against the type
 * that `that()` or `should()` returns for every subject of its subject column, so a name that only some subjects declare
 * passes only for those subjects. ArchUnit methods that the parser does not support are not listed here: the DSL
 * comparison of the ArchUnit reference version reports upstream additions.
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

    fun testEveryMemberRowExistsInTheReferenceTypeOfEachOfItsSubjects() {
        assertEquals(reference.subjectTypes("fields"), reference.subjectTypes("noFields"))
        assertEquals(reference.subjectTypes("methods"), reference.subjectTypes("noMethods"))
        val missing = rowsMissingFromSubjectTypes(MEMBER_TABLES)
        assertTrue("Member rows that the type of one of their subjects does not declare: $missing", missing.isEmpty())
    }

    /** `beStatic` is declared by `MethodsShould` and `FieldsShould`, but not by `CodeUnitsShould` of `constructors()`. */
    fun testReportsAMemberRowWhoseSubjectTypeDoesNotDeclareIt() {
        val constructorTypes = reference.subjectTypes("constructors")
        assertEquals("CodeUnitsThat" to "CodeUnitsShould", constructorTypes)
        assertFalse(reference.methodNames(constructorTypes.second).contains("beStatic"))

        val everySubject = DslLeaf("beStatic", DslArguments.None, setOf(RulePolarity.NEGATIVE), MEMBER_SUBJECTS.toSet()) { "flag" }
        val withEverySubject = MEMBER_TABLES + ("MEMBER_CONDITION_LEAVES" to (MEMBER_CONDITION_LEAVES.filter { it.name != "beStatic" } + everySubject to SHOULD))
        assertEquals(
            mapOf("MEMBER_CONDITION_LEAVES" to setOf("beStatic for Constructors")),
            rowsMissingFromSubjectTypes(withEverySubject),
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

    /**
     * The rows of each member table, as `name for Subject`, that the type of a subject of their subject column does not
     * declare: the type that `that()` (for [THAT]) or `should()` (for [SHOULD]) returns after that subject's entry point.
     */
    private fun rowsMissingFromSubjectTypes(tables: Map<String, Pair<List<DslLeaf<*, *>>, Boolean>>): Map<String, Set<String>> {
        val subjectNames = MEMBER_SUBJECTS.associateWith { subject ->
            val (that, should) = reference.subjectTypes(SUBJECT_ENTRY_POINTS.getValue(subject))
            reference.methodNames(that) to reference.methodNames(should)
        }
        return tables.mapValues { (_, rowsAndPosition) ->
            val (rows, isShould) = rowsAndPosition
            rows.flatMap { row ->
                row.subjects.filter { subject ->
                    val (thatNames, shouldNames) = subjectNames.getValue(subject)
                    row.name !in (if (isShould) shouldNames else thatNames)
                }.map { "${row.name} for $it" }
            }.toSet()
        }.filterValues { it.isNotEmpty() }
    }

    private companion object {
        const val THAT = false
        const val SHOULD = true

        val MEMBER_TABLES: Map<String, Pair<List<DslLeaf<*, *>>, Boolean>> = mapOf(
            "MEMBER_PREDICATE_LEAVES" to (MEMBER_PREDICATE_LEAVES to THAT),
            "MEMBER_CONDITION_LEAVES" to (MEMBER_CONDITION_LEAVES to SHOULD),
        )

        /** An ArchUnit entry point of each member subject; the negative one of a subject returns the same type. */
        val SUBJECT_ENTRY_POINTS = mapOf(
            MemberSubjectKind.Fields to "fields",
            MemberSubjectKind.Methods to "methods",
            MemberSubjectKind.Constructors to "constructors",
        )
    }
}
