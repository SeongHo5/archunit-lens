package io.github.archunitlens.rules

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.unresolvedSourcePointer
import java.util.Locale
import java.util.ResourceBundle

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
     * and those of the JDK classes that only javac names, among them the superclass of the classes that it generates, when a
     * constraint on what a layer accesses considers and does not allow them. ArchUnit also fails a rule for an empty layer that
     * is not optional.
     */
    fun testLayerRuleHasTheBlindSpotsOfItsDependenciesAndOfAnEmptyLayer() {
        val dependencies = listOf("blindSpot.diamondAnonymousClass", "blindSpot.enclosingInstance", "blindSpot.recordPatternMerge")
        val jdkClasses = listOf("blindSpot.implicitJdkTypes", "blindSpot.generatedJdkCalls")
        val generatedClasses = listOf("blindSpot.generatedClass", "blindSpot.generatedConstructorClass")
        val web = LayerDefinition("Web", listOf("..web.."))
        val jdk = LayerDefinition("Jdk", listOf("java.."), optional = true)
        val isNotAccessed = LayerConstraint("Web", DependencyEnd.ORIGIN)
        val accessesNothing = LayerConstraint("Web", DependencyEnd.TARGET)
        val rule = LayerRule(LayerDependencyScope.All, listOf(web), listOf(isNotAccessed))

        assertEquals(dependencies + EMPTY_LAYER, keysOf(rule))
        assertEquals(dependencies, keysOf(rule.copy(optionalLayers = true, optionalLayersIfNotCopied = true)))
        assertEquals(dependencies, keysOf(rule.copy(layers = listOf(web.copy(optional = true)))))
        assertEquals(dependencies + EMPTY_LAYER, keysOf(rule.copy(layers = listOf(web, jdk))))
        assertEquals(listOf(EMPTY_LAYER), keysOf(rule.copy(constraints = emptyList())))
        assertEmpty(keysOf(LayerRule(LayerDependencyScope.All, emptyList(), emptyList())))

        assertEquals(dependencies + jdkClasses + EMPTY_LAYER + generatedClasses, keysOf(rule.copy(constraints = listOf(accessesNothing))))
        assertEquals(dependencies + EMPTY_LAYER, keysOf(rule.copy(dependencies = LayerDependencyScope.InLayers, constraints = listOf(accessesNothing))))
        assertEquals(
            dependencies + EMPTY_LAYER,
            keysOf(rule.copy(layers = listOf(web, jdk), constraints = listOf(LayerConstraint("Web", DependencyEnd.TARGET, listOf("Jdk"))))),
        )
    }

    /**
     * Issue #168: ArchUnit finds who accesses a layer also among the classes that it does not import but resolves, so only a
     * rule with a constraint on that, which a test runs without importing every class, has the blind spot. Packages and import
     * options both leave classes out.
     */
    fun testLayerRuleOfATestThatLeavesClassesOutHasTheirBlindSpot() {
        fun isListed(end: DependencyEnd, vararg scopes: AnalyzeScope): Boolean {
            val rule = LayerRule(LayerDependencyScope.InLayers, listOf(LayerDefinition("Web", listOf("..web.."))), listOf(LayerConstraint("Web", end)))
            return "blindSpot.unimportedOrigin" in keysOf(rule, AnalyzeScope.union(scopes.asList()), scopes.asList())
        }
        val somePackages = AnalyzeScope.Packages(listOf("com.example"))
        val noJars = AnalyzeScope.Packages(listOf(""), setOf(BuiltInImportOption.DO_NOT_INCLUDE_JARS))
        val noTests = AnalyzeScope.Packages(listOf(""), setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS))

        assertTrue(isListed(DependencyEnd.ORIGIN, somePackages))
        assertFalse(isListed(DependencyEnd.TARGET, somePackages))
        assertFalse(isListed(DependencyEnd.ORIGIN, AnalyzeScope.All))
        assertFalse(isListed(DependencyEnd.ORIGIN, AnalyzeScope.Packages(listOf("com.example", ""))))

        assertTrue(isListed(DependencyEnd.ORIGIN, noJars))
        assertFalse(isListed(DependencyEnd.TARGET, noJars))
        assertEquals("the union keeps no option", AnalyzeScope.Packages(listOf("")), AnalyzeScope.union(listOf(noJars, noTests)))
        assertTrue(isListed(DependencyEnd.ORIGIN, noJars, noTests))
        assertTrue(isListed(DependencyEnd.ORIGIN, noJars, AnalyzeScope.Packages(listOf(""))))
        assertFalse(isListed(DependencyEnd.TARGET, noJars, noTests))
    }

    /**
     * Issue #168: every constraint of an onion rule is on who may access a part, so it has the blind spots of such a layered
     * rule, while a part has packages. ArchUnit fails it for each part without a class. Before 1.3.0, `as(...)` and
     * `because(...)` lose the optional layers, so an execution path with such an ArchUnit has the blind spot of an empty one.
     * The text of a part without packages then names the releases that accept it instead of a failure in every project.
     */
    fun testOnionRuleHasTheBlindSpotsOfTheConstraintsOnItsParts() {
        val dependencies = listOf("blindSpot.diamondAnonymousClass", "blindSpot.enclosingInstance", "blindSpot.recordPatternMerge")
        val somePackages = AnalyzeScope.Packages(listOf("com.example"))
        val rule = LayerRule.ofOnion(OnionParts(domainModels = listOf("..model..")), emptyList(), optionalLayers = false)
        val everyPart = OnionParts(listOf("..model.."), listOf("..service.."), listOf("..application.."), mapOf("web" to listOf("..web..")))

        assertEquals(dependencies + EMPTY_LAYER + PART_WITHOUT_PACKAGES, keysOf(rule))
        assertEquals(dependencies + EMPTY_LAYER, keysOf(LayerRule.ofOnion(everyPart, emptyList(), optionalLayers = false)))
        assertEquals(
            dependencies + EMPTY_LAYER + PART_WITHOUT_PACKAGES,
            keysOf(LayerRule.ofOnion(everyPart.copy(adapters = everyPart.adapters + ("mail" to emptyList())), emptyList(), optionalLayers = false)),
        )
        assertEquals(dependencies, keysOf(LayerRule.ofOnion(everyPart.copy(domainServices = null), emptyList(), optionalLayers = true)))
        assertEquals(dependencies + EMPTY_LAYER + PART_WITHOUT_PACKAGES + "blindSpot.unimportedOrigin", keysOf(rule, somePackages, listOf(somePackages)))
        assertEquals(listOf(PART_WITHOUT_PACKAGES), keysOf(LayerRule.ofOnion(OnionParts(domainServices = emptyList()), emptyList(), optionalLayers = false), somePackages, listOf(somePackages)))

        val described = rule.copy(optionalLayers = true, optionalLayersIfNotCopied = false)
        fun emptyLayers(layerRule: LayerRule, vararg versions: String?): List<String> = KnownBlindSpots.of(
            LayerConventionRule(RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule"), layerRule, unresolvedSourcePointer()),
            archUnits = versions.map(ArchUnitVersion::parse),
        ).map { it.descriptionKey } - dependencies.toSet()
        val dependsOnTheVersion = listOf(EMPTY_LAYER, PART_WITHOUT_PACKAGES_BEFORE_1_3)
        assertEquals(emptyList<String>(), emptyLayers(described, "1.3.0", "1.5.1"))
        assertEquals(dependsOnTheVersion, emptyLayers(described, null))
        assertEquals(dependsOnTheVersion, emptyLayers(described, "1.5.2"))
        assertEquals(emptyList<String>(), emptyLayers(described.copy(optionalLayersIfNotCopied = true), null))
        assertEquals(dependsOnTheVersion, emptyLayers(described, "1.2.2"))
        assertEquals(dependsOnTheVersion, emptyLayers(described, "1.4.1", "1.2.2"))
        assertEquals(emptyList<String>(), emptyLayers(described.copy(optionalLayersIfNotCopied = true), "1.2.2"))
        listOf("1.4.1", "1.2.2", "1.5.2", null).forEach { version ->
            assertEquals(version, listOf(EMPTY_LAYER, PART_WITHOUT_PACKAGES), emptyLayers(rule, version))
        }
    }

    /**
     * What the Rule Overview says about an onion part without packages: a rule whose layers are not optional fails in every
     * project, and one whose setting only an ArchUnit before 1.3.0 loses must not be said to fail without naming the release.
     */
    fun testTextOfAPartWithoutPackagesNamesTheReleasesOnlyWhenTheyDiffer() {
        val noFallback = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT)
        listOf(Locale.ENGLISH, Locale.KOREAN).forEach { locale ->
            val bundle = ResourceBundle.getBundle("messages.ArchUnitLensBundle", locale, noFallback)
            val fails = bundle.getString(PART_WITHOUT_PACKAGES)
            val dependsOnTheVersion = bundle.getString(PART_WITHOUT_PACKAGES_BEFORE_1_3)
            assertFalse(fails, "1.3.0" in fails)
            assertTrue(dependsOnTheVersion, "1.3.0" in dependsOnTheVersion && "as(...)" in dependsOnTheVersion && "because(...)" in dependsOnTheVersion)
            listOf(fails, dependsOnTheVersion).forEach { text -> assertFalse(text, "always" in text || "항상" in text) }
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

    /**
     * Issue #159: a class rule lists the class that javac generates for an enum `switch`, or below bytecode target 11 for
     * the call of a private constructor (#325), when its selector may select that class and its condition may be violated
     * by it: an anonymous class without a simple name, an annotation, or an interface. The oracle confirms the facts of
     * the class (`classPolarity/generatedClasses`).
     */
    fun testClassRuleListsTheGeneratedClassThatMayViolateIt() {
        fun listed(
            condition: ConditionExpr,
            polarity: RulePolarity,
            predicate: PredicateExpr = PredicateExpr.All,
        ): Boolean {
            val keys = keysOf(condition, polarity, predicate)
            assertEquals("Both generated classes have the same facts", GENERATED_CLASS in keys, GENERATED_CONSTRUCTOR_CLASS in keys)
            return GENERATED_CLASS in keys
        }

        val service = ConditionExpr.HaveSimpleNameEndingWith("Service", required = true)
        val annotated = ConditionExpr.BeAnnotatedWith("com.example.Marker", required = true)
        val nested = ConditionExpr.HavePosition(ClassPosition.NESTED, required = true)
        listOf(service, annotated, ConditionExpr.BeInterfaces(true), ConditionExpr.HaveVisibility(ClassVisibility.PUBLIC, true)).forEach { condition ->
            assertTrue("$condition", listed(condition, RulePolarity.POSITIVE))
            assertFalse("$condition", listed(condition, RulePolarity.NEGATIVE))
        }
        listOf(nested, ConditionExpr.BeAssignableTo("java.lang.Object", true), ConditionExpr.HaveModifier(ClassModifier.SYNTHETIC, true)).forEach { condition ->
            assertFalse("$condition", listed(condition, RulePolarity.POSITIVE))
            assertTrue("$condition", listed(condition, RulePolarity.NEGATIVE))
        }
        // The package and the number of the class depend on the code.
        RulePolarity.entries.forEach { polarity ->
            assertTrue(listed(ConditionExpr.ResideInPackages(listOf("..domain..")), polarity))
            assertTrue(listed(ConditionExpr.HaveNameMatching(".*1", required = true), polarity))
        }

        assertTrue(listed(ConditionExpr.And(nested, ConditionExpr.HaveNameMatching(".*1", required = true)), RulePolarity.NEGATIVE))
        assertFalse(listed(ConditionExpr.And(nested, annotated), RulePolarity.NEGATIVE))
        assertTrue(listed(ConditionExpr.Or(nested, annotated), RulePolarity.NEGATIVE))
        assertFalse(listed(ConditionExpr.Or(nested, annotated), RulePolarity.POSITIVE))

        assertTrue(listed(service, RulePolarity.POSITIVE, PredicateExpr.ResideInPackages(listOf("..service.."))))
        listOf(
            PredicateExpr.AreAnnotatedWith("com.example.Marker"),
            PredicateExpr.HaveSimpleNameEndingWith("Port"),
            PredicateExpr.HavePosition(ClassPosition.ANONYMOUS, expected = false),
            PredicateExpr.HaveFullyQualifiedName("com.example.Order", expected = true),
        ).forEach { assertFalse("$it", listed(service, RulePolarity.POSITIVE, it)) }
        assertTrue(listed(service, RulePolarity.POSITIVE, PredicateExpr.HaveFullyQualifiedName("com.example.Order\$1", expected = true)))
    }

    fun testEveryBlindSpotHasAText() {
        KnownBlindSpots.TABLE.forEach { spot ->
            assertFalse(spot.descriptionKey, ArchUnitLensBundle.message(spot.descriptionKey).isBlank())
            assertTrue(spot.descriptionKey, spot.issue > 0)
        }
    }

    private fun keysOf(
        condition: ConditionExpr,
        polarity: RulePolarity = RulePolarity.NEGATIVE,
        predicate: PredicateExpr = PredicateExpr.All,
    ): List<String> = KnownBlindSpots.of(
        ClassConventionRule(
            RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule"),
            predicate,
            condition,
            unresolvedSourcePointer(),
            polarity = polarity,
        ),
    ).map { it.descriptionKey }

    private fun keysOf(
        layerRule: LayerRule,
        scope: AnalyzeScope = AnalyzeScope.All,
        testScopes: List<AnalyzeScope> = listOf(scope),
    ): List<String> = KnownBlindSpots.of(
        LayerConventionRule(RuleId("com.example.Rules", RuleMemberKind.FIELD, "rule"), layerRule, unresolvedSourcePointer(), scope),
        testScopes,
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
        const val GENERATED_CLASS = "blindSpot.generatedClass"
        const val GENERATED_CONSTRUCTOR_CLASS = "blindSpot.generatedConstructorClass"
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
        const val PART_WITHOUT_PACKAGES = "blindSpot.partWithoutPackages"
        const val PART_WITHOUT_PACKAGES_BEFORE_1_3 = "blindSpot.partWithoutPackagesBefore13"
    }
}
