package io.github.archunitlens.rules

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.unresolvedSourcePointer

/** The known blind spots (#182) belong to the rules whose leaves name what javac generates, and to no other rule. */
class KnownBlindSpotsTest : BasePlatformTestCase() {
    fun testCallOfGeneratedMethodHasItsBlindSpot() {
        assertEquals(listOf("blindSpot.boxing"), keysOf(ConditionExpr.CallMethod("java.lang.Integer", "valueOf", listOf("int"))))
        assertEquals(listOf("blindSpot.enhancedFor"), keysOf(ConditionExpr.CallMethod("java.util.List", "iterator", emptyList())))
        assertEquals(
            listOf("blindSpot.boundMethodReference"),
            keysOf(ConditionExpr.CallMethod("java.util.Objects", "requireNonNull", listOf("java.lang.Object"))),
        )
        assertEquals(
            listOf("blindSpot.addSuppressed"),
            keysOf(ConditionExpr.CallMethod("java.lang.Throwable", "addSuppressed", listOf("java.lang.Throwable"))),
        )
        assertEquals(listOf("blindSpot.enumSwitchMap"), keysOf(ConditionExpr.CallMethod("com.example.Color", "ordinal", emptyList())))
        assertEquals(listOf("blindSpot.primitiveClassLiteral"), keysOf(ConditionExpr.AccessField("java.lang.Integer", "TYPE")))
        assertEquals(listOf("blindSpot.assert"), keysOf(ConditionExpr.CallConstructor("java.lang.AssertionError", listOf("java.lang.Object"))))
        assertEquals(listOf("blindSpot.assert"), keysOf(ConditionExpr.AccessField("com.example.Service", "\$assertionsDisabled")))
    }

    /** Another overload, member, or owner of the same names is not what javac generates. */
    fun testLeafThatJavacDoesNotGenerateHasNone() {
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.lang.Integer", "valueOf", listOf("java.lang.String"))))
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.util.Objects", "requireNonNull", listOf("java.lang.Object", "java.lang.String"))))
        assertEmpty(keysOf(ConditionExpr.CallMethod("com.example.Legacy", "call", emptyList())))
        assertEmpty(keysOf(ConditionExpr.AccessField("com.example.Legacy", "TYPE")))
        assertEmpty(keysOf(ConditionExpr.CallConstructor("java.lang.IllegalStateException", emptyList())))
        assertEmpty(keysOf(ConditionExpr.HaveSimpleNameEndingWith("Service", required = true)))
    }

    fun testDependencyRuleHasTheDependencyBlindSpots() {
        assertEquals(
            listOf("blindSpot.diamondAnonymousClass", "blindSpot.enclosingInstance", "blindSpot.recordPatternMerge"),
            keysOf(ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, listOf("..legacy.."))),
        )
    }

    /** Each blind spot is listed once, however many leaves of the condition name it. */
    fun testCompoundConditionListsEachBlindSpotOnce() {
        val condition = ConditionExpr.And(
            ConditionExpr.CallMethod("java.lang.Integer", "valueOf", listOf("int")),
            ConditionExpr.Or(
                ConditionExpr.CallMethod("java.lang.Long", "longValue", emptyList()),
                ConditionExpr.AccessField("java.lang.Void", "TYPE"),
            ),
        )
        assertEquals(listOf("blindSpot.boxing", "blindSpot.primitiveClassLiteral"), keysOf(condition))
    }

    fun testEveryBlindSpotHasAText() {
        KnownBlindSpots.TABLE.forEach { spot ->
            assertFalse(spot.descriptionKey, ArchUnitLensBundle.message(spot.descriptionKey).isBlank())
            assertTrue(spot.descriptionKey, spot.issue > 0)
        }
    }

    private fun keysOf(condition: ConditionExpr): List<String> = KnownBlindSpots.of(
        ClassConventionRule(
            RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule"),
            PredicateExpr.All,
            condition,
            unresolvedSourcePointer(),
            polarity = RulePolarity.NEGATIVE,
        ),
    ).map { it.descriptionKey }
}
