package io.github.archunitlens.rules

import io.github.archunitlens.testing.testData

/** The descriptor of a discovered rule, whether or not the rule is live. */
class RuleDescriptorTest : ArchRuleParserTestCase() {
    fun testDiscoversSupportedRuleDescriptorWithoutChangingLiveRuleParse() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = "com.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controller_classes_should_end_with_controller =
                            classes()
                                    .that()
                                    .resideInAPackage("..controller..")
                                    .should()
                                    .haveSimpleNameEndingWith("Controller")
                                    .because("Controllers stay visible at the edge.");
                }
            """.trimIndent(),
        )

        val discovered = ArchRuleParser.discover(source) ?: error("Expected discovered rule metadata")

        assertEquals("controller_classes_should_end_with_controller", discovered.ruleName)
        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(discovered.liveRule, ArchRuleParser.discover(source)?.liveRule)
        assertEquals(SubjectKind.Classes, discovered.descriptor.subject)
        assertEquals(source.fieldPointer, discovered.descriptor.sourcePointer)
        assertEquals(AnalyzeScope.Packages(listOf("com.example")), discovered.descriptor.scope)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
        assertEquals("Controllers stay visible at the edge.", discovered.descriptor.reason)
    }

    fun testDiscoversDescriptorsForExistingSupportedRuleFamilies() {
        val packageDependencyBan = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .dependOnClassesThat()
                                    .resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )
        assertNotNull(packageDependencyBan.liveRule.asDependencyRule)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), packageDependencyBan.descriptor.predicate)
        assertEquals(
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..infrastructure.."))),
            packageDependencyBan.descriptor.condition,
        )
        assertEquals(RulePolarity.NEGATIVE, packageDependencyBan.descriptor.polarity)
        assertEquals(SupportStatus.Supported, packageDependencyBan.descriptor.supportStatus)

        val classNameSuffix = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controller_classes_should_end_with_controller =
                            classes()
                                    .that()
                                    .resideInAPackage("..controller..")
                                    .should()
                                    .haveSimpleNameEndingWith("Controller");
                }
            """.trimIndent(),
        )
        assertTrue(classNameSuffix.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..controller..")), classNameSuffix.descriptor.predicate)
        assertEquals(ConditionExpr.HaveSimpleNameEndingWith("Controller", required = true), classNameSuffix.descriptor.condition)
        assertEquals(SupportStatus.Supported, classNameSuffix.descriptor.supportStatus)

        val forbiddenAnnotation = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import org.springframework.stereotype.Service;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_be_service =
                            noClasses()
                                    .that()
                                    .resideInAPackage("..domain..")
                                    .should()
                                    .beAnnotatedWith(Service.class);
                }
            """.trimIndent(),
        )
        assertTrue(forbiddenAnnotation.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), forbiddenAnnotation.descriptor.predicate)
        assertEquals(
            ConditionExpr.BeAnnotatedWith("org.springframework.stereotype.Service", required = true),
            forbiddenAnnotation.descriptor.condition,
        )
        assertEquals(RulePolarity.NEGATIVE, forbiddenAnnotation.descriptor.polarity)
        assertEquals(SupportStatus.Supported, forbiddenAnnotation.descriptor.supportStatus)

        val annotationExclusivity = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_annotation_must_be_exclusive =
                            classes()
                                    .that()
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )
        assertTrue(annotationExclusivity.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.AreAnnotatedWith("org.apache.ibatis.annotations.Mapper"),
            annotationExclusivity.descriptor.predicate,
        )
        assertEquals(
            ConditionExpr.BeAnnotatedWith("org.example.SecondaryMapper", required = false),
            annotationExclusivity.descriptor.condition,
        )
        assertEquals(SupportStatus.Supported, annotationExclusivity.descriptor.supportStatus)
    }

    fun testUnevaluatedRuleShowsADeclaringClassSelectorInTheNotationOfALiveRule() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule interface_methods = methods().that().areDeclaredInClassesThat().areInterfaces().should().haveNameStartingWith("get");
                }
            """.trimIndent(),
        )
        assertNull(discovered.liveRule)
        assertEquals(PredicateExpr.Leaf("areDeclaredInClassesThat(areInterfaces)"), discovered.descriptor.predicate)
    }

    fun testHelperBackedCustomConditionsHaveStableMetadataAcrossSubjects() {
        val file = configureJava(testData("archrules/helperBackedCustomConditions.java"))
        val discoveries = ArchRuleSourceFinder.findInFile(file)
            .mapNotNull(ArchRuleParser::discover)
            .associateBy { it.ruleName }
        val expected = mapOf(
            "class_helper_condition" to Triple(SubjectKind.Classes, "customClassCondition()", "class invariant"),
            "method_helper_condition" to Triple(SubjectKind.Methods, "customMethodCondition()", "method invariant"),
            "constructor_helper_condition" to
                Triple(SubjectKind.Constructors, "customConstructorCondition()", "constructor invariant"),
            "field_helper_condition" to Triple(SubjectKind.Fields, "customFieldCondition()", "field invariant"),
        )

        assertEquals(expected.keys, discoveries.keys)
        expected.forEach { (ruleName, metadata) ->
            val discovered = discoveries.getValue(ruleName)
            assertNull(discovered.liveRule)
            assertEquals(metadata.first, discovered.descriptor.subject)
            assertEquals(ConditionExpr.Leaf(metadata.second), discovered.descriptor.condition)
            assertEquals(metadata.third, discovered.descriptor.reason)
            assertEquals(
                SupportStatus.Unsupported(UnsupportedReason.HelperBackedCustomCondition),
                discovered.descriptor.supportStatus,
            )
        }
    }

    /**
     * Only a negative rule whose leaves are all code access leaves is matched access by access, and only a rule whose
     * condition is a single dependency leaf, in the polarity that the leaf takes, is matched dependency by dependency; the
     * parser builds no other one.
     */
    fun testConditionEvidenceSeparatesDeclarationCodeAccessAndDependencyConditions() {
        val codeAccess = parseSingleRule(codeAccessRule()) as ClassConventionRule
        val declaration = parseSingleRule(classConventionRule("areNotEnums()", "beInterfaces()")) as ClassConventionRule
        val dependency = parseSingleRule(packageDependencyBanRule()) as ClassConventionRule

        assertEquals(ConditionEvidence.CODE_ACCESS, codeAccess.conditionEvidence)
        assertEquals(ConditionEvidence.DECLARATION, declaration.conditionEvidence)
        assertEquals(ConditionEvidence.DEPENDENCY, dependency.conditionEvidence)
        assertEquals(ConditionEvidence.DECLARATION, declaration.copy(polarity = RulePolarity.NEGATIVE).conditionEvidence)
        assertNull(codeAccess.copy(polarity = RulePolarity.POSITIVE).conditionEvidence)
        assertNull(codeAccess.copy(condition = ConditionExpr.Or(codeAccess.condition, declaration.condition)).conditionEvidence)
        assertNull(dependency.copy(polarity = RulePolarity.POSITIVE).conditionEvidence)
        DependencyKind.entries.forEach { kind ->
            val only = dependency.copy(condition = ConditionExpr.Dependency(kind, DependencyMode.ONLY, PredicateExpr.AreInterfaces(true)))
            assertNull(only.conditionEvidence)
            assertEquals(ConditionEvidence.DEPENDENCY, only.copy(polarity = RulePolarity.POSITIVE).conditionEvidence)
        }
        // The inspection evaluates the selector of a dependency rule on each class, so any selector is evaluable.
        assertEquals(ConditionEvidence.DEPENDENCY, dependency.copy(predicate = PredicateExpr.All).conditionEvidence)
        assertEquals(
            ConditionEvidence.DEPENDENCY,
            dependency.copy(predicate = PredicateExpr.And(dependency.predicate, PredicateExpr.AreEnums(false))).conditionEvidence,
        )
        assertNull(dependency.copy(condition = ConditionExpr.And(dependency.condition, declaration.condition)).conditionEvidence)
        assertNull(dependency.copy(condition = ConditionExpr.Or(dependency.condition, codeAccess.condition)).conditionEvidence)
        assertNull(dependency.copy(condition = ConditionExpr.Or(dependency.condition, dependency.condition)).conditionEvidence)
    }

    /** Every rule is a class, member, or layer convention; no rule type is left that only one rule shape produces. */
    fun testLiveRulesAreClassMemberOrLayerConventions() {
        assertEquals(
            setOf(ClassConventionRule::class.java, MemberConventionRule::class.java, LayerConventionRule::class.java),
            io.github.archunitlens.sealedLeaves(LiveArchRule::class.java),
        )
    }

    private fun packageDependencyBanRule(): String = exactRule(
        "noClasses().that().resideInAPackage(\"..domain..\").should().dependOnClassesThat().resideInAPackage(\"..adapter..\")",
        "noClasses",
    )

    private fun codeAccessRule(): String = exactRule(
        "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
        "noClasses",
    )
}
