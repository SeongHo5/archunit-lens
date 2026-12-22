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
            PredicateExpr.ResideInPackages(listOf("..domain..", "java.util..")),
            PredicateExpr.AreInterfaces(true),
        ).forEach { target ->
            assertEquals(
                target.toString(),
                dependencies + "blindSpot.implicitJdkTypes" + "blindSpot.generatedJdkCalls",
                only(DependencyKind.DEPEND_ON, target),
            )
            assertEquals(target.toString(), accesses + "blindSpot.generatedJdkCalls", only(DependencyKind.ACCESS, target))
        }

        // The superinterface of an annotation type is in java.lang.annotation, and generated code calls no class of it.
        val exactPackages = PredicateExpr.ResideInPackages(listOf("..app..", "java.lang", "java.util"))
        assertEquals(dependencies + "blindSpot.implicitJdkTypes", only(DependencyKind.DEPEND_ON, exactPackages))
        assertEquals(accesses, only(DependencyKind.ACCESS, exactPackages))
        val withoutUtilities = PredicateExpr.ResideInPackages(listOf("..app..", "java.lang.."))
        assertEquals(dependencies + "blindSpot.generatedJdkCalls", only(DependencyKind.DEPEND_ON, withoutUtilities))
    }

    /**
     * Issue #168: a layer rule judges dependencies, so it has the blind spots of a dependency rule while it has a constraint,
     * and those of the JDK classes that only javac names when a constraint on what a layer accesses considers and does not
     * allow them. ArchUnit also fails a rule for an empty layer that is not optional.
     */
    fun testLayerRuleHasTheBlindSpotsOfItsDependenciesAndOfAnEmptyLayer() {
        val dependencies = listOf("blindSpot.diamondAnonymousClass", "blindSpot.enclosingInstance", "blindSpot.recordPatternMerge")
        val jdkClasses = listOf("blindSpot.implicitJdkTypes", "blindSpot.generatedJdkCalls")
        val web = LayerDefinition("Web", listOf("..web.."))
        val jdk = LayerDefinition("Jdk", listOf("java.."), optional = true)
        val isNotAccessed = LayerConstraint("Web", DependencyEnd.ORIGIN)
        val accessesNothing = LayerConstraint("Web", DependencyEnd.TARGET)
        val rule = LayerRule(LayerDependencyScope.All, listOf(web), listOf(isNotAccessed))

        assertEquals(dependencies + EMPTY_LAYER, keysOf(rule))
        assertEquals(dependencies, keysOf(rule.copy(optionalLayers = true)))
        assertEquals(dependencies, keysOf(rule.copy(layers = listOf(web.copy(optional = true)))))
        assertEquals(dependencies + EMPTY_LAYER, keysOf(rule.copy(layers = listOf(web, jdk))))
        assertEquals(listOf(EMPTY_LAYER), keysOf(rule.copy(constraints = emptyList())))
        assertEmpty(keysOf(LayerRule(LayerDependencyScope.All, emptyList(), emptyList())))

        assertEquals(dependencies + jdkClasses + EMPTY_LAYER, keysOf(rule.copy(constraints = listOf(accessesNothing))))
        assertEquals(dependencies + EMPTY_LAYER, keysOf(rule.copy(dependencies = LayerDependencyScope.InLayers, constraints = listOf(accessesNothing))))
        assertEquals(
            dependencies + EMPTY_LAYER,
            keysOf(rule.copy(layers = listOf(web, jdk), constraints = listOf(LayerConstraint("Web", DependencyEnd.TARGET, listOf("Jdk"))))),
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
        assertEquals(listOf("blindSpot.boxing", "blindSpot.primitiveClassLiteral", "blindSpot.initializerWrite"), keysOf(condition))
    }

    /**
     * Issue #159: a member rule lists the members that javac generates and that its subject selects and its condition may
     * not be satisfied by, so a rule that the private `$values()` satisfies does not list it.
     */
    fun testMemberRuleListsTheGeneratedMembersThatMayViolateIt() {
        val public = MemberConditionExpr.HaveModifier("public", required = true)
        assertEquals(
            listOf(ENUM_VALUES_METHOD, DESERIALIZE_LAMBDA),
            keysOf(MemberSubjectKind.Methods, public),
        )
        assertEquals(
            listOf(ENUM_VALUES_FIELD, ENCLOSING_INSTANCE, CAPTURED_VARIABLE, ASSERT_FIELD, ENUM_SWITCH_CLASS),
            keysOf(MemberSubjectKind.Fields, public),
        )
        assertEquals(listOf(ENUM_CONSTANT_BODY), keysOf(MemberSubjectKind.Constructors, public))
        assertEquals(
            listOf(ENUM_VALUES_METHOD, ENUM_CONSTANT_BODY, STATIC_INITIALIZER, ENUM_SWITCH_CLASS, DESERIALIZE_LAMBDA),
            keysOf(MemberSubjectKind.CodeUnits, public),
        )
        assertEquals(
            listOf(ENUM_VALUES_FIELD, ENUM_VALUES_METHOD, ENUM_CONSTANT_BODY, ENCLOSING_INSTANCE, CAPTURED_VARIABLE, ASSERT_FIELD, ENUM_SWITCH_CLASS, DESERIALIZE_LAMBDA),
            keysOf(MemberSubjectKind.Members, public),
        )

        assertEmpty(keysOf(MemberSubjectKind.Methods, MemberConditionExpr.BePrivate))
        assertEmpty(keysOf(MemberSubjectKind.Methods, public, RulePolarity.NEGATIVE))
        assertEquals(listOf(ENUM_VALUES_METHOD, DESERIALIZE_LAMBDA), keysOf(MemberSubjectKind.Methods, MemberConditionExpr.BePrivate, RulePolarity.NEGATIVE))
        assertEquals(
            listOf(ENCLOSING_INSTANCE, CAPTURED_VARIABLE, ASSERT_FIELD, ENUM_SWITCH_CLASS),
            keysOf(MemberSubjectKind.Fields, MemberConditionExpr.BePrivate),
        )
        assertEquals(
            listOf(STATIC_INITIALIZER, ENUM_SWITCH_CLASS),
            keysOf(MemberSubjectKind.CodeUnits, MemberConditionExpr.HaveName("<clinit>", required = true), RulePolarity.NEGATIVE),
        )
    }

    /** No generated member but a bridge method carries an annotation, so a rule that forbids one is not affected. */
    fun testAnnotationLeavesListTheGeneratedMembersOnlyWhenTheyRequireAnAnnotation() {
        fun annotated(required: Boolean) = MemberConditionExpr.BeAnnotatedWith("com.example.Inject", metaAnnotated = false, required = required)
        assertEmpty(keysOf(MemberSubjectKind.Members, annotated(true), RulePolarity.NEGATIVE))
        assertEmpty(keysOf(MemberSubjectKind.Members, annotated(false)))
        assertEquals(listOf(ENUM_VALUES_METHOD, DESERIALIZE_LAMBDA), keysOf(MemberSubjectKind.Methods, annotated(true)))
        assertEmpty(
            keysOf(MemberSubjectKind.Methods, annotated(true), predicate = MemberPredicateExpr.IsAnnotatedWith("com.example.Rest", metaAnnotated = false)),
        )
    }

    /** The name of a captured variable depends on the code, so only a leaf that `val$` alone decides leaves its field out. */
    fun testNameLeavesReadTheNamesThatJavacGenerates() {
        fun fields(condition: MemberConditionExpr) = keysOf(MemberSubjectKind.Fields, condition, RulePolarity.NEGATIVE)
        assertEquals(listOf(ENUM_VALUES_FIELD), fields(MemberConditionExpr.HaveName("\$VALUES", required = true)))
        assertEmpty(fields(MemberConditionExpr.HaveName("id", required = true)))
        assertEquals(listOf(CAPTURED_VARIABLE), fields(MemberConditionExpr.HaveName("val\$id", required = true)))
        assertEquals(
            listOf(ENCLOSING_INSTANCE, CAPTURED_VARIABLE, ENUM_SWITCH_CLASS),
            fields(MemberConditionExpr.HaveNameMatching(".*Service", required = true)),
        )
        fun selected(predicate: MemberPredicateExpr) = keysOf(MemberSubjectKind.Fields, MemberConditionExpr.BePrivate, predicate = predicate)
        assertEquals(listOf(ENCLOSING_INSTANCE), selected(MemberPredicateExpr.HaveNameStartingWith("this", required = true)))
        assertEquals(listOf(CAPTURED_VARIABLE), selected(MemberPredicateExpr.HaveNameStartingWith("val\$name", required = true)))
        assertEmpty(selected(MemberPredicateExpr.HaveNameStartingWith("name", required = true)))
        assertEquals(
            listOf(ENCLOSING_INSTANCE, CAPTURED_VARIABLE, ASSERT_FIELD, ENUM_SWITCH_CLASS),
            selected(MemberPredicateExpr.HaveNameContaining("s", required = true)),
        )
        assertEquals(
            listOf(ENCLOSING_INSTANCE, CAPTURED_VARIABLE, ASSERT_FIELD, ENUM_SWITCH_CLASS),
            selected(MemberPredicateExpr.HaveNameEndingWith("Disabled", required = true)),
        )
    }

    /** The selector rules a generated member out, unless it reads the declaring class, which depends on the code. */
    fun testSelectorLeavesOutTheGeneratedMembersItExcludes() {
        val public = MemberConditionExpr.HaveModifier("public", required = true)
        fun methods(predicate: MemberPredicateExpr) = keysOf(MemberSubjectKind.Methods, public, predicate = predicate)
        val api = MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..api..")))
        val notPrivate = MemberPredicateExpr.HaveModifier("private", required = false)
        assertEquals(listOf(ENUM_VALUES_METHOD, DESERIALIZE_LAMBDA), methods(api))
        assertEmpty(methods(notPrivate))
        assertEmpty(methods(MemberPredicateExpr.And(api, notPrivate)))
        assertEquals(listOf(ENUM_VALUES_METHOD, DESERIALIZE_LAMBDA), methods(MemberPredicateExpr.Or(api, notPrivate)))
        assertEquals(listOf(ENUM_VALUES_METHOD), methods(MemberPredicateExpr.HaveRawParameterTypes(emptyList(), required = true)))
        assertEquals(
            listOf(DESERIALIZE_LAMBDA, BRIDGE),
            methods(MemberPredicateExpr.HaveRawParameterTypes(listOf("java.lang.invoke.SerializedLambda"), required = true)),
        )
        assertEquals(listOf(DESERIALIZE_LAMBDA, BRIDGE), methods(MemberPredicateExpr.HaveRawReturnType("java.lang.Object", required = true)))
        assertEquals(
            listOf(ASSERT_FIELD, ENCLOSING_INSTANCE, CAPTURED_VARIABLE).toSet(),
            keysOf(MemberSubjectKind.Fields, public, predicate = MemberPredicateExpr.HaveRawType("boolean", required = true)).toSet(),
        )
    }

    /** A bridge method differs from the method that Lens reports in `final` and in the erased types, and in nothing else. */
    fun testBridgeMethodMattersOnlyToTheFactsInWhichItDiffers() {
        val final = MemberConditionExpr.HaveModifier("final", required = true)
        assertEquals(listOf(ENUM_VALUES_METHOD, DESERIALIZE_LAMBDA, BRIDGE), keysOf(MemberSubjectKind.Methods, final))
        assertEmpty(keysOf(MemberSubjectKind.Methods, final, RulePolarity.NEGATIVE))
        assertEquals(
            listOf(ENUM_VALUES_METHOD, DESERIALIZE_LAMBDA, BRIDGE),
            keysOf(MemberSubjectKind.Methods, MemberConditionExpr.HaveRawReturnType("java.lang.String")),
        )
        assertEquals(listOf(BRIDGE), keysOf(MemberSubjectKind.Methods, MemberConditionExpr.Or(final, MemberConditionExpr.BePrivate)))
        assertFalse(BRIDGE in keysOf(MemberSubjectKind.Methods, MemberConditionExpr.HaveModifier("public", required = true)))
        assertFalse(BRIDGE in keysOf(MemberSubjectKind.Methods, MemberConditionExpr.HaveName("compareTo", required = true)))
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

    private fun keysOf(layerRule: LayerRule): List<String> = KnownBlindSpots.of(
        LayerConventionRule(RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule"), layerRule, unresolvedSourcePointer()),
    ).map { it.descriptionKey }

    private fun keysOf(
        subject: MemberSubjectKind,
        condition: MemberConditionExpr,
        polarity: RulePolarity = RulePolarity.POSITIVE,
        predicate: MemberPredicateExpr = MemberPredicateExpr.All,
    ): List<String> = KnownBlindSpots.of(
        MemberConventionRule(
            RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule"),
            subject,
            predicate,
            condition,
            polarity = polarity,
            sourcePointer = unresolvedSourcePointer(),
        ),
    ).map { it.descriptionKey }

    private companion object {
        const val ENUM_VALUES_FIELD = "blindSpot.enumValuesField"
        const val ENUM_VALUES_METHOD = "blindSpot.enumValuesMethod"
        const val ENUM_CONSTANT_BODY = "blindSpot.enumConstantBodyConstructor"
        const val STATIC_INITIALIZER = "blindSpot.staticInitializer"
        const val ENCLOSING_INSTANCE = "blindSpot.enclosingInstanceField"
        const val CAPTURED_VARIABLE = "blindSpot.capturedVariableField"
        const val ASSERT_FIELD = "blindSpot.assertField"
        const val ENUM_SWITCH_CLASS = "blindSpot.enumSwitchClass"
        const val DESERIALIZE_LAMBDA = "blindSpot.deserializeLambda"
        const val BRIDGE = "blindSpot.bridgeMethod"
        const val EMPTY_LAYER = "blindSpot.emptyLayer"
    }
}
