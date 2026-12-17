package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every name the parser accepts as a DSL leaf must have an argument expectation, otherwise invalid arguments pass
 * without validation. See "Adding a DSL leaf" in CONTRIBUTING.md.
 */
class ArchRuleParserLeafNameTableTest {
    private val leafNameSets: Map<String, Set<String>> = mapOf(
        "CLASS_PREDICATE_LEAF_NAMES" to ArchRuleParser.CLASS_PREDICATE_LEAF_NAMES,
        "CLASS_CONDITION_LEAF_NAMES" to ArchRuleParser.CLASS_CONDITION_LEAF_NAMES,
        "CODE_ACCESS_CONDITION_LEAF_NAMES" to ArchRuleParser.CODE_ACCESS_CONDITION_LEAF_NAMES,
        "DEPENDENCY_CONDITION_LEAF_NAMES" to ArchRuleParser.DEPENDENCY_CONDITION_LEAF_NAMES,
        "DEPENDENCY_TARGET_LEAF_NAMES" to ArchRuleParser.DEPENDENCY_TARGET_LEAF_NAMES,
        "MEMBER_PREDICATE_LEAF_NAMES" to ArchRuleParser.MEMBER_PREDICATE_LEAF_NAMES,
        "MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES" to ArchRuleParser.MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES,
        "MEMBER_CONDITION_LEAF_NAMES" to ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES,
    )

    @Test
    fun everyLeafNameHasAnArgumentExpectation() {
        val missing = missingExpectations(leafNameSets, ArchRuleParser.ARGUMENT_EXPECTATION_NAMES)
        assertTrue("Leaf names without an argument expectation (validateStaticArguments): $missing", missing.isEmpty())
    }

    @Test
    fun namesWithoutExpectationStayDocumentedAndAbsentPerSet() {
        NAMES_WITHOUT_EXPECTATION.forEach { (setName, allowed) ->
            val set = leafNameSets.getValue(setName)
            assertTrue("$setName no longer holds $allowed; delete the allowlist entry", set.containsAll(allowed))
            val nowCovered = allowed.intersect(ArchRuleParser.ARGUMENT_EXPECTATION_NAMES)
            assertTrue("$setName: $nowCovered now have an expectation; delete the allowlist entry", nowCovered.isEmpty())
        }
    }

    @Test
    fun detectsALeafNameThatIsMissingFromTheTable() {
        assertTrue(ArchRuleParser.ARGUMENT_EXPECTATION_NAMES.isNotEmpty())
        assertTrue(leafNameSets.values.all { it.isNotEmpty() })

        val withFakeLeaf = leafNameSets + ("CLASS_CONDITION_LEAF_NAMES" to (ArchRuleParser.CLASS_CONDITION_LEAF_NAMES + "beFakeLeaf"))
        assertEquals(setOf("beFakeLeaf"), missingExpectations(withFakeLeaf, ArchRuleParser.ARGUMENT_EXPECTATION_NAMES)["CLASS_CONDITION_LEAF_NAMES"])

        val withModifierInMemberSet = leafNameSets +
            ("MEMBER_CONDITION_LEAF_NAMES" to (ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES + "haveModifier"))
        assertEquals(
            setOf("haveModifier"),
            missingExpectations(withModifierInMemberSet, ArchRuleParser.ARGUMENT_EXPECTATION_NAMES)["MEMBER_CONDITION_LEAF_NAMES"],
        )
    }

    /**
     * `ArchRuleFileDependencies` tracks the String arguments of these methods as qualified class names, so a rule is
     * re-evaluated when the named class appears or disappears. The set follows the type-name argument expectation.
     */
    @Test
    fun typeNameArgumentNamesFollowTheTypeNameExpectation() {
        assertEquals(
            setOf(
                "areAnnotatedWith", "areNotAnnotatedWith", "beAnnotatedWith", "notBeAnnotatedWith",
                "areMetaAnnotatedWith", "areNotMetaAnnotatedWith", "beMetaAnnotatedWith", "notBeMetaAnnotatedWith",
                "beAssignableTo", "notBeAssignableTo", "areAssignableTo", "areNotAssignableTo",
                "areAssignableFrom", "areNotAssignableFrom", "beAssignableFrom", "notBeAssignableFrom",
                "implement", "doNotImplement", "notImplement", "haveRawReturnType",
            ),
            ArchRuleParser.TYPE_NAME_ARGUMENT_NAMES,
        )
    }

    private fun missingExpectations(sets: Map<String, Set<String>>, table: Set<String>): Map<String, Set<String>> = sets
        .mapValues { (setName, names) -> names - table - NAMES_WITHOUT_EXPECTATION[setName].orEmpty() }
        .filterValues { it.isNotEmpty() }

    private companion object {
        /**
         * Class predicates and conditions whose argument is a `JavaModifier` constant, validated by
         * `validateStaticClassArguments` through the static fact resolver on the class path only. Member leaves must
         * never be listed here.
         */
        val NAMES_WITHOUT_EXPECTATION = mapOf(
            "CLASS_PREDICATE_LEAF_NAMES" to setOf("haveModifier", "doNotHaveModifier"),
            "CLASS_CONDITION_LEAF_NAMES" to setOf("haveModifier", "notHaveModifier"),
        )
    }
}
