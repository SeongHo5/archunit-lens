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
        assertEquals(
            listOf("blindSpot.primitiveClassLiteral", "blindSpot.initializerWrite"),
            keysOf(ConditionExpr.AccessField("java.lang.Integer", "TYPE")),
        )
        assertEquals(listOf("blindSpot.assert"), keysOf(ConditionExpr.CallConstructor("java.lang.AssertionError", listOf("java.lang.Object"))))
        assertEquals(
            listOf("blindSpot.assert", "blindSpot.initializerWrite"),
            keysOf(ConditionExpr.AccessField("com.example.Service", "\$assertionsDisabled")),
        )
    }

    /**
     * Any field can be initialized in its declaration, which javac compiles into a write that Lens does not synthesize
     * (`constantFieldAccess/primitiveAndStringConstants` in the oracle's known differences), so every `accessField` rule
     * lists it, and no other leaf does: an `accessClassesThat` rule reports the write.
     */
    fun testEveryFieldAccessRuleListsTheInitializerWrite() {
        assertEquals(listOf("blindSpot.initializerWrite"), keysOf(ConditionExpr.AccessField("com.example.constants.Constants", "INSTANCE")))
        assertFalse("blindSpot.initializerWrite" in keysOf(ConditionExpr.CallMethod("com.example.Legacy", "call", emptyList())))
        assertFalse("blindSpot.initializerWrite" in keysOf(ConditionExpr.CallConstructor("com.example.Legacy", emptyList())))
    }

    /**
     * A JDK type known by its name not to be an enum or an `Iterable` does not get the blind spots that javac generates
     * only on one; the enum and the `Iterable` of the same names do.
     */
    fun testOwnerOfAnotherKindHasNoBlindSpotOfThatKind() {
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.util.Map", "values", emptyList())))
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.util.HashMap", "values", emptyList())))
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.util.stream.Stream", "iterator", emptyList())))
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.util.stream.IntStream", "iterator", emptyList())))

        assertEquals(listOf("blindSpot.enumSwitchMap"), keysOf(ConditionExpr.CallMethod("java.util.concurrent.TimeUnit", "values", emptyList())))
        assertEquals(listOf("blindSpot.enumSwitchMap"), keysOf(ConditionExpr.CallMethod("java.util.Locale\$Category", "ordinal", emptyList())))
        assertEquals(listOf("blindSpot.enhancedFor"), keysOf(ConditionExpr.CallMethod("java.util.Collection", "iterator", emptyList())))
    }

    /** Another overload, member, or owner of the same names is not what javac generates. */
    fun testLeafThatJavacDoesNotGenerateHasNone() {
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.lang.Integer", "valueOf", listOf("java.lang.String"))))
        assertEmpty(keysOf(ConditionExpr.CallMethod("java.util.Objects", "requireNonNull", listOf("java.lang.Object", "java.lang.String"))))
        assertEmpty(keysOf(ConditionExpr.CallMethod("com.example.Legacy", "call", emptyList())))
        assertEquals(listOf("blindSpot.initializerWrite"), keysOf(ConditionExpr.AccessField("com.example.Legacy", "TYPE")))
        assertEmpty(keysOf(ConditionExpr.CallConstructor("java.lang.IllegalStateException", emptyList())))
        assertEmpty(keysOf(ConditionExpr.HaveSimpleNameEndingWith("Service", required = true)))
    }

    fun testDependencyRuleHasTheDependencyBlindSpots() {
        assertEquals(
            listOf("blindSpot.diamondAnonymousClass", "blindSpot.enclosingInstance", "blindSpot.recordPatternMerge"),
            keysOf(ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..legacy..")))),
        )
    }

    /**
     * Issue #167: an access rule counts no type that a declaration names, so the blind spots of a dependency rule are not
     * its own; the accesses of a class to itself that javac generates and Lens does not synthesize are.
     */
    fun testAccessRuleHasTheAccessBlindSpots() {
        assertEquals(
            listOf("blindSpot.syntheticFields", "blindSpot.assert", "blindSpot.bridgeMethodCall"),
            keysOf(ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..legacy..")))),
        )
    }

    /**
     * Issue #167: an `only` rule has the blind spots of its kind, and those of the JDK classes that only the code of javac
     * names, unless the packages of its target allow all of them. A target that no package decides may forbid them.
     */
    fun testOnlyRuleListsTheJdkClassesThatItDoesNotAllow() {
        fun only(kind: DependencyKind, target: PredicateExpr) = keysOf(ConditionExpr.Dependency(kind, DependencyMode.ONLY, target))
        val dependencies = listOf("blindSpot.diamondAnonymousClass", "blindSpot.enclosingInstance", "blindSpot.recordPatternMerge")
        val accesses = listOf("blindSpot.syntheticFields", "blindSpot.assert", "blindSpot.bridgeMethodCall")
        listOf(
            PredicateExpr.ResideInPackages(listOf("..domain..", "java..")),
            PredicateExpr.ResideInPackages(listOf("java.lang..", "java.util..")),
            PredicateExpr.ResideOutsideOfPackages(listOf("..infra..")),
        ).forEach { target ->
            assertEquals(target.toString(), dependencies, only(DependencyKind.DEPEND_ON, target))
            assertEquals(target.toString(), accesses, only(DependencyKind.ACCESS, target))
        }
        listOf(
            PredicateExpr.ResideInPackages(listOf("..domain..")),
            PredicateExpr.ResideInPackages(listOf("..domain..", "java.lang..")),
            PredicateExpr.AreInterfaces(true),
        ).forEach { target ->
            assertEquals(
                target.toString(),
                dependencies + "blindSpot.implicitJdkTypes" + "blindSpot.generatedJdkCalls",
                only(DependencyKind.DEPEND_ON, target),
            )
            assertEquals(target.toString(), accesses + "blindSpot.generatedJdkCalls", only(DependencyKind.ACCESS, target))
        }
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
        assertEquals(listOf("blindSpot.boxing", "blindSpot.primitiveClassLiteral", "blindSpot.initializerWrite"), keysOf(condition))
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
