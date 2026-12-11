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
    fun namesWithoutExpectationStayDocumentedAndAbsent() {
        val allLeafNames = leafNameSets.values.flatten().toSet()
        assertTrue("Allowlisted names must still be leaf names: $NAMES_WITHOUT_EXPECTATION", allLeafNames.containsAll(NAMES_WITHOUT_EXPECTATION))
        val nowCovered = NAMES_WITHOUT_EXPECTATION.intersect(ArchRuleParser.ARGUMENT_EXPECTATION_NAMES)
        assertTrue("Remove from NAMES_WITHOUT_EXPECTATION, they now have an expectation: $nowCovered", nowCovered.isEmpty())
    }

    @Test
    fun detectsALeafNameThatIsMissingFromTheTable() {
        assertTrue(ArchRuleParser.ARGUMENT_EXPECTATION_NAMES.isNotEmpty())
        assertTrue(leafNameSets.values.all { it.isNotEmpty() })

        val withFakeLeaf = leafNameSets + ("CLASS_CONDITION_LEAF_NAMES" to (ArchRuleParser.CLASS_CONDITION_LEAF_NAMES + "beFakeLeaf"))
        val missing = missingExpectations(withFakeLeaf, ArchRuleParser.ARGUMENT_EXPECTATION_NAMES)
        assertEquals(setOf("beFakeLeaf"), missing["CLASS_CONDITION_LEAF_NAMES"])
    }

    private fun missingExpectations(sets: Map<String, Set<String>>, table: Set<String>): Map<String, Set<String>> = sets.mapValues { (_, names) -> names - table - NAMES_WITHOUT_EXPECTATION }.filterValues { it.isNotEmpty() }

    private companion object {
        /** `haveModifier`/`notHaveModifier` take a `JavaModifier` constant that the static fact resolver validates. */
        val NAMES_WITHOUT_EXPECTATION = setOf("haveModifier", "notHaveModifier")
    }
}
