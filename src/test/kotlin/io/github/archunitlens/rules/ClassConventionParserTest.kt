package io.github.archunitlens.rules

import com.intellij.openapi.components.service

/** Class rules with the predicates and conditions of the class subject. */
class ClassConventionParserTest : ArchRuleParserTestCase() {
    fun testParsesClassNameSuffixRule() {
        val rule = parseSingleRule(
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

        rule as ClassConventionRule
        assertEquals("controller_classes_should_end_with_controller", rule.ruleName)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..controller..")), rule.predicate)
        assertEquals(ConditionExpr.HaveSimpleNameEndingWith("Controller", required = true), rule.condition)
        assertEquals(RulePolarity.POSITIVE, rule.polarity)
    }

    fun testParsesForbiddenAnnotationRuleWithQualifiedImport() {
        val rule = parseSingleRule(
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

        assertTrue(rule is ClassConventionRule)
        rule as ClassConventionRule
        assertEquals("domain_should_not_be_service", rule.ruleName)
        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..")), rule.predicate)
        assertEquals(ConditionExpr.BeAnnotatedWith("org.springframework.stereotype.Service", required = true), rule.condition)
        assertEquals(RulePolarity.NEGATIVE, rule.polarity)
    }

    fun testUnqualifiedForbiddenAnnotationWithoutImportIsUnsupported() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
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

        assertNull(ArchRuleParser.discover(source)?.liveRule)
    }

    fun testParsesAnnotationExclusivityRuleWithStringArguments() {
        val rule = parseSingleRule(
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

        rule as ClassConventionRule
        assertEquals("mapper_annotation_must_be_exclusive", rule.ruleName)
        assertEquals(PredicateExpr.AreAnnotatedWith("org.apache.ibatis.annotations.Mapper"), rule.predicate)
        assertEquals(ConditionExpr.BeAnnotatedWith("org.example.SecondaryMapper", required = false), rule.condition)
        assertEquals(RulePolarity.POSITIVE, rule.polarity)
    }

    /** An undotted String can name only an annotation in the default package, which is not resolved from a String. */
    fun testUndottedAnnotationStringLeavesTheExclusivityShapeUnresolved() {
        val dotted = discoverSingleRule(classConventionRule("areAnnotatedWith(\"com.example.Mapper\")", "notBeAnnotatedWith(\"com.example.Secondary\")"))
        assertTrue(dotted.liveRule is ClassConventionRule)

        val undotted = discoverSingleRule(classConventionRule("areAnnotatedWith(\"com.example.Mapper\")", "notBeAnnotatedWith(\"Secondary\")"))
        assertNull(undotted.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("notBeAnnotatedWith", "Secondary"), undotted.unsupportedReason())

        val undottedSelector = discoverSingleRule(classConventionRule("areAnnotatedWith(\"Mapper\")", "notBeAnnotatedWith(\"com.example.Secondary\")"))
        assertEquals(null to UnsupportedReason.UnresolvedSymbol("areAnnotatedWith", "Mapper"), undottedSelector.liveRule to undottedSelector.unsupportedReason())
    }

    fun testParsesQueryMapperInterfaceNamingSubset() {
        val discovered = discoverSingleRule(
            """
                package com.example.rules;

                import com.example.QueryMapper;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule query_mappers_should_be_interfaces =
                            classes()
                                    .that()
                                    .haveSimpleNameEndingWith("QueryMapper")
                                    .should()
                                    .beInterfaces()
                                    .andShould()
                                    .beAssignableTo(QueryMapper.class);
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.HaveSimpleNameEndingWith("QueryMapper"), discovered.descriptor.predicate)
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.BeInterfaces(required = true),
                ConditionExpr.BeAssignableTo("com.example.QueryMapper", required = true),
            ),
            discovered.descriptor.condition,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testUndottedAssignableStringLeavesTheInterfaceNamingShapeUnresolved() {
        myFixture.addFileToProject("Target.java", "public interface Target {}")
        val literal = parseSingleRule(
            classConventionRule("haveSimpleNameEndingWith(\"Port\")", "beInterfaces().andShould().beAssignableTo(Target.class)"),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.And(ConditionExpr.BeInterfaces(required = true), ConditionExpr.BeAssignableTo("Target", required = true)),
            literal.condition,
        )

        val undotted = discoverSingleRule(
            classConventionRule("haveSimpleNameEndingWith(\"Port\")", "beInterfaces().andShould().beAssignableTo(\"Target\")"),
        )
        assertNull(undotted.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("beAssignableTo", "Target"), undotted.unsupportedReason())
    }

    fun testSupportsClassConventionWithResideInAnyPackage() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule services_should_have_suffix =
                            classes()
                                    .that()
                                    .resideInAnyPackage("..service..", "..application..")
                                    .should()
                                    .haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )

        val discovered = ArchRuleParser.discover(source) ?: error("Expected supported rule")
        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.ResideInPackages(listOf("..service..", "..application..")),
            discovered.descriptor.predicate,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testParsesEveryStaticClassPredicateLeaf() {
        val cases = listOf(
            "areAnnotatedWith(\"com.example.Required\")" to PredicateExpr.AreAnnotatedWith("com.example.Required"),
            "areNotAnnotatedWith(\"com.example.Forbidden\")" to PredicateExpr.AreNotAnnotatedWith("com.example.Forbidden"),
            "resideInAPackage(\"..service..\")" to PredicateExpr.ResideInPackages(listOf("..service..")),
            "resideInAnyPackage(\"..service..\", \"..api..\")" to
                PredicateExpr.ResideInPackages(listOf("..service..", "..api..")),
            "haveSimpleNameEndingWith(\"Service\")" to PredicateExpr.HaveSimpleNameEndingWith("Service"),
            "haveSimpleNameNotEndingWith(\"Impl\")" to PredicateExpr.HaveSimpleNameNotEndingWith("Impl"),
            "areInterfaces()" to PredicateExpr.AreInterfaces(expected = true),
            "areNotInterfaces()" to PredicateExpr.AreInterfaces(expected = false),
            "areEnums()" to PredicateExpr.AreEnums(expected = true),
            "areNotEnums()" to PredicateExpr.AreEnums(expected = false),
        )

        cases.forEach { (predicate, expected) ->
            val discovered = discoverSingleRule(classConventionRule(predicate, "beEnums()"))
            assertTrue("$predicate should be supported", discovered.liveRule is ClassConventionRule)
            assertEquals(expected, discovered.descriptor.predicate)
        }
    }

    fun testParsesEveryStaticClassConditionLeafAndLeftAssociativeAndShould() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Base.java",
            "package com.example; public class Base {}",
        )
        val cases = listOf(
            "beAnnotatedWith(\"com.example.Required\")" to ConditionExpr.BeAnnotatedWith("com.example.Required", true),
            "notBeAnnotatedWith(\"com.example.Forbidden\")" to ConditionExpr.BeAnnotatedWith("com.example.Forbidden", false),
            "resideInAPackage(\"..service..\")" to ConditionExpr.ResideInPackages(listOf("..service..")),
            "resideInAnyPackage(\"..service..\", \"..api..\")" to
                ConditionExpr.ResideInPackages(listOf("..service..", "..api..")),
            "haveSimpleNameEndingWith(\"Service\")" to ConditionExpr.HaveSimpleNameEndingWith("Service", true),
            "haveSimpleNameNotEndingWith(\"Impl\")" to ConditionExpr.HaveSimpleNameEndingWith("Impl", false),
            "beInterfaces()" to ConditionExpr.BeInterfaces(required = true),
            "notBeInterfaces()" to ConditionExpr.BeInterfaces(required = false),
            "beEnums()" to ConditionExpr.BeEnums(required = true),
            "notBeEnums()" to ConditionExpr.BeEnums(required = false),
            "beAssignableTo(\"com.example.Base\")" to ConditionExpr.BeAssignableTo("com.example.Base", required = true),
        )

        cases.forEach { (condition, expected) ->
            val discovered = discoverSingleRule(classConventionRule("areEnums()", condition))
            assertTrue("$condition should be supported", discovered.liveRule is ClassConventionRule)
            assertEquals(expected, discovered.descriptor.condition)
        }

        val composite = discoverSingleRule(
            classConventionRule(
                "areNotEnums()",
                "beInterfaces().andShould().haveSimpleNameEndingWith(\"Mapper\").andShould().beAnnotatedWith(\"com.example.Mapper\")",
            ),
        )
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.And(
                    ConditionExpr.BeInterfaces(required = true),
                    ConditionExpr.HaveSimpleNameEndingWith("Mapper", required = true),
                ),
                ConditionExpr.BeAnnotatedWith("com.example.Mapper", required = true),
            ),
            composite.descriptor.condition,
        )
    }

    /**
     * `noClasses()` takes every condition that `classes()` takes, alone and joined from left to right as ArchUnit joins them
     * (#159): the rule keeps the condition as written, with the negative polarity.
     */
    fun testNoClassesReadsTheConditionsOfClassesWithTheNegativePolarity() {
        val annotated = ConditionExpr.BeAnnotatedWith("com.example.Service", required = true)
        val interfaces = ConditionExpr.BeInterfaces(required = true)
        val service = ConditionExpr.HaveSimpleNameEndingWith("Service", required = true)
        val annotatedCall = "beAnnotatedWith(com.example.Service.class)"
        listOf(
            annotatedCall to annotated,
            "beAnnotatedWith(\"com.example.Service\")" to annotated,
            "notBeAnnotatedWith(com.example.Service.class)" to annotated.copy(required = false),
            "beMetaAnnotatedWith(com.example.Service.class)" to ConditionExpr.BeMetaAnnotatedWith("com.example.Service", required = true),
            "beAssignableTo(com.example.QueryMapper.class)" to ConditionExpr.BeAssignableTo("com.example.QueryMapper", required = true),
            "implement(com.example.QueryMapper.class)" to ConditionExpr.Implement("com.example.QueryMapper", required = true),
            "resideInAPackage(\"..domain..\")" to ConditionExpr.ResideInPackages(listOf("..domain..")),
            "$annotatedCall.andShould().beInterfaces()" to ConditionExpr.And(annotated, interfaces),
            "$annotatedCall.orShould().beInterfaces()" to ConditionExpr.Or(annotated, interfaces),
            "$annotatedCall.andShould().beInterfaces().orShould().haveSimpleNameEndingWith(\"Service\")" to
                ConditionExpr.Or(ConditionExpr.And(annotated, interfaces), service),
            "$annotatedCall.orShould().beInterfaces().andShould().haveSimpleNameEndingWith(\"Service\")" to
                ConditionExpr.And(ConditionExpr.Or(annotated, interfaces), service),
        ).forEach { (call, condition) ->
            listOf("classes" to RulePolarity.POSITIVE, "noClasses" to RulePolarity.NEGATIVE).forEach { (entryPoint, polarity) ->
                listOf("$entryPoint()", "$entryPoint().that().areNotEnums()").forEach { selector ->
                    val chain = "$selector.should().$call"
                    val rule = parseSingleRule(exactRule(chain, entryPoint)) as ClassConventionRule
                    assertEquals(chain, condition, rule.condition)
                    assertEquals(chain, polarity, rule.polarity)
                }
            }
        }
    }

    fun testDiscoversLeftAssociativeBooleanPredicateDescriptor() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule boolean_predicate_rule =
                            classes()
                                    .that()
                                    .haveSimpleNameEndingWith("Adapter")
                                    .and()
                                    .areInterfaces()
                                    .or()
                                    .areAnnotatedWith("com.example.Marker")
                                    .should()
                                    .beInterfaces();
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.Or(
                PredicateExpr.And(
                    PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
                    PredicateExpr.AreInterfaces(expected = true),
                ),
                PredicateExpr.AreAnnotatedWith("com.example.Marker"),
            ),
            discovered.descriptor.predicate,
        )
        assertEquals(ConditionExpr.BeInterfaces(required = true), discovered.descriptor.condition)
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testBooleanPredicateDoesNotPartiallyMatchLiveAnnotationRule() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_or_adapter_should_not_be_secondary =
                            classes()
                                    .that()
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .or()
                                    .haveSimpleNameEndingWith("Adapter")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )

        assertTrue(discovered.liveRule is ClassConventionRule)
        assertEquals(
            PredicateExpr.Or(
                PredicateExpr.AreAnnotatedWith("org.apache.ibatis.annotations.Mapper"),
                PredicateExpr.HaveSimpleNameEndingWith("Adapter"),
            ),
            discovered.descriptor.predicate,
        )
        assertEquals(SupportStatus.Supported, discovered.descriptor.supportStatus)
    }

    fun testConsecutiveClassPredicatesStayMetadataOnly() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_in_persistence_should_not_be_secondary =
                            classes()
                                    .that()
                                    .resideInAPackage("..persistence..")
                                    .areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should()
                                    .notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedCall("areAnnotatedWith", 3, UnsupportedCallKind.UNSUPPORTED_COMBINATION), discovered.unsupportedReason())
    }

    fun testClassPredicatesRequireExplicitThatSelector() {
        val allClasses = discoverSingleRule(exactRule("classes().should().beEnums()", "classes"))
        assertTrue(allClasses.liveRule is ClassConventionRule)
        assertEquals(PredicateExpr.All, allClasses.descriptor.predicate)

        val explicitSelector = discoverSingleRule(classConventionRule("areNotEnums()", "beEnums()"))
        assertTrue(explicitSelector.liveRule is ClassConventionRule)

        val selectorless = discoverSingleRule(
            exactRule("classes().areNotEnums().should().beEnums()", "classes"),
        )
        assertNull(selectorless.liveRule)
        assertEquals(UnsupportedReason.UnsupportedCall("areNotEnums", 1, UnsupportedCallKind.UNSUPPORTED_AT_POSITION), selectorless.unsupportedReason())
    }

    fun testDanglingClassPredicateTokensStayMetadataOnly() {
        val malformedRules = mapOf(
            "classes().that().should().beEnums()" to UnsupportedReason.UnsupportedCall("that", 1, UnsupportedCallKind.INCOMPLETE_CHAIN),
            "classes().that().resideInAPackage(\"..service..\").and().should().beEnums()" to
                UnsupportedReason.UnsupportedCall("and", 3, UnsupportedCallKind.INCOMPLETE_CHAIN),
            "classes().that().resideInAPackage(\"..service..\").or().should().beEnums()" to
                UnsupportedReason.UnsupportedCall("or", 3, UnsupportedCallKind.INCOMPLETE_CHAIN),
        )

        malformedRules.forEach { (initializer, reason) ->
            val discovered = discoverSingleRule(exactRule(initializer, "classes"))
            assertNull(discovered.liveRule)
            assertEquals(initializer, reason, discovered.unsupportedReason())
        }
    }

    fun testClassLiteralsOfDefaultPackageAnnotationsKeepClassConventionsLive() {
        listOf("DefaultMarker", "DefaultTransient").forEach { name ->
            myFixture.addFileToProject("$name.java", "public @interface $name {}")
        }

        val annotationRule = parseSingleRule(
            classConventionRule("areAnnotatedWith(DefaultMarker.class)", "beAnnotatedWith(DefaultTransient.class)"),
        ) as ClassConventionRule
        assertEquals(PredicateExpr.AreAnnotatedWith("DefaultMarker"), annotationRule.predicate)
        assertEquals(ConditionExpr.BeAnnotatedWith("DefaultTransient", required = true), annotationRule.condition)
        val metaAnnotationRule = parseSingleRule(
            classConventionRule("areNotInterfaces()", "notBeMetaAnnotatedWith(DefaultMarker.class)"),
        ) as ClassConventionRule
        assertEquals(ConditionExpr.BeMetaAnnotatedWith("DefaultMarker", required = false), metaAnnotationRule.condition)

        val unresolved = discoverSingleRule(classConventionRule("areInterfaces()", "notBeAnnotatedWith(MissingMarker.class)"))
        assertNull(unresolved.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("notBeAnnotatedWith", "MissingMarker"), unresolved.unsupportedReason())
    }

    fun testUnsupportedClassSiblingMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            classConventionRule(
                "areEnums()",
                "beInterfaces().andShould().beAnnotatedWith(annotationType())",
            ),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedArgument("beAnnotatedWith", 0, "helper call"), discovered.unsupportedReason())
    }

    fun testUnresolvedClassLiteralMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            classConventionRule(
                "areNotEnums()",
                "beAnnotatedWith(com.example.Missing.class)",
            ),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "com.example.Missing"), discovered.unsupportedReason())
    }

    fun testUnresolvedAssignableTargetMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            classConventionRule(
                "areNotEnums()",
                "beAssignableTo(\"com.example.Missing\")",
            ),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.Missing"), discovered.unsupportedReason())
    }

    fun testDynamicClassPredicateArgumentMakesWholeFallbackMetadataOnly() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    static String dynamicPackage = "..service..";
                    @ArchTest static final ArchRule dynamic_predicate = classes().that()
                            .resideInAnyPackage("..api..", dynamicPackage)
                            .should().beEnums();
                }
            """.trimIndent(),
        )

        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument"), discovered.unsupportedReason())
    }

    fun testCustomPredicateHelperIsUnsupportedForFirstSlice() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule proxy_annotation_rule =
                            classes()
                                    .that()
                                    .areInterfaces()
                                    .should()
                                    .notBeMetaAnnotatedWith(proxyAnnotations());
                }
            """.trimIndent(),
        )

        assertNull(ArchRuleParser.discover(source)?.liveRule)
        val discovered = ArchRuleParser.discover(source) ?: error("Expected unsupported rule metadata")
        assertNull(discovered.liveRule)
        assertEquals(UnsupportedReason.UnsupportedArgument("notBeMetaAnnotatedWith", 0, "helper call"), discovered.unsupportedReason())
    }

    fun testMalformedRuleDoesNotParse() {
        val source = findSingleSource(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule malformed = noClasses();
                }
            """.trimIndent(),
        )

        assertNull(ArchRuleParser.discover(source)?.liveRule)
    }
}
