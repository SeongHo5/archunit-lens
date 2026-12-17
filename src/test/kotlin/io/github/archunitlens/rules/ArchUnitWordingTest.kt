package io.github.archunitlens.rules

import io.github.archunitlens.assertSamplesCoverSealedLeaves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The ArchUnit wording of `RuleDslText.kt` apart from the oracle, which pins every worded form against ArchUnit's rule
 * descriptions (`ArchUnitOracleDifferentialTest`): the samples of that check cover every node type, and the forms that
 * ArchUnit writes in a way ArchUnit Lens does not reproduce have no wording.
 */
class ArchUnitWordingTest {
    @Test
    fun samplesCoverEveryNodeType() {
        assertSamplesCoverSealedLeaves(PredicateExpr::class.java, ArchUnitWordingSamples.predicates)
        assertSamplesCoverSealedLeaves(ConditionExpr::class.java, ArchUnitWordingSamples.conditions)
        assertSamplesCoverSealedLeaves(MemberPredicateExpr::class.java, ArchUnitWordingSamples.memberPredicates)
        assertSamplesCoverSealedLeaves(MemberConditionExpr::class.java, ArchUnitWordingSamples.memberConditions)
    }

    @Test
    fun simpleNamesFollowArchUnitsFormatter() {
        assertEquals("String", archUnitSimpleName("java.lang.String"))
        assertEquals("Inner", archUnitSimpleName("com.example.Outer\$Inner"))
        assertEquals("Thing", archUnitSimpleName("Thing"))
        assertEquals("int", archUnitSimpleName("int"))
        assertEquals("", archUnitSimpleName("com.example.Outer\$1"))
        assertEquals("Local", archUnitSimpleName("com.example.Outer\$1Local"))
    }

    @Test
    fun codeAccessWithAnArrayTypeAndOpaqueLeavesHaveNoWording() {
        assertEquals("call method Util.find(String, int)", ConditionExpr.CallMethod("com.example.Util", "find", listOf("java.lang.String", "int")).archUnitText())
        assertEquals("call constructor Util.<init>()", ConditionExpr.CallConstructor("com.example.Util", emptyList()).archUnitText())
        assertNull(ConditionExpr.CallMethod("com.example.Util", "find", listOf("java.lang.String[]")).archUnitText())
        assertNull(ConditionExpr.CallConstructor("com.example.Util", listOf("int[]")).archUnitText())
        assertNull(ConditionExpr.Leaf("unknown").archUnitText())
        assertNull(PredicateExpr.Leaf("unknown").archUnitText())
        // A node without wording leaves its parents without wording.
        assertNull(ConditionExpr.And(ConditionExpr.BeInterfaces(true), ConditionExpr.Leaf("unknown")).archUnitText())
        assertNull(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.Leaf("unknown")).archUnitText())
    }

    @Test
    fun packageListsAreWordedByTheDslMethodThatWroteThem() {
        assertEquals("reside in a package '..a..'", PredicateExpr.ResideInPackages(listOf("..a.."), packageList = false).archUnitText())
        assertEquals("reside in any package ['..a..']", PredicateExpr.ResideInPackages(listOf("..a.."), packageList = true).archUnitText())
        assertEquals("reside in any package ['..a..', '..b..']", PredicateExpr.ResideInPackages(listOf("..a..", "..b..")).archUnitText())
        assertEquals("reside outside of package '..a..'", ConditionExpr.ResideOutsideOfPackages(listOf("..a..")).archUnitText())
        assertEquals("reside outside of packages ['..a..', '..b..']", ConditionExpr.ResideOutsideOfPackages(listOf("..a..", "..b..")).archUnitText())
    }
}
