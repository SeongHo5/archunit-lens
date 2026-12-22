package io.github.archunitlens.rules

/** Rules that name a member of one class, with or without its parameter types. */
class CodeAccessParserTest : ArchRuleParserTestCase() {
    fun testParsesExactNoClassesCodeAccessRules() {
        val callRule = parseSingleRule(
            exactRule(
                "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.CallMethod("java.lang.Throwable", "printStackTrace", emptyList()),
            callRule.condition,
        )
        assertEquals(PredicateExpr.All, callRule.predicate)
        assertEquals(RulePolarity.NEGATIVE, callRule.polarity)
        assertEquals(ConditionEvidence.CODE_ACCESS, callRule.conditionEvidence)

        val fieldsRule = parseSingleRule(
            exactRule(
                "noClasses().should().accessField(java.lang.System.class, \"out\")" +
                    ".orShould().accessField(java.lang.System.class, \"err\")",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.Or(
                ConditionExpr.AccessField("java.lang.System", "out"),
                ConditionExpr.AccessField("java.lang.System", "err"),
            ),
            fieldsRule.condition,
        )
        assertEquals(ConditionEvidence.CODE_ACCESS, fieldsRule.conditionEvidence)
    }

    /** Issue #160: the `that()` section of a code access rule is parsed by the class selector parser of the convention path. */
    fun testParsesCodeAccessRulesWithClassSelectors() {
        myFixture.addFileToProject("com/example/acc/Base.java", "package com.example.acc; public class Base { public static void sm() {} }")
        myFixture.addFileToProject("com/example/acc/Aggregate.java", "package com.example.acc; public @interface Aggregate {}")
        val callBase = "callMethod(com.example.acc.Base.class, \"sm\")"
        val domain = PredicateExpr.ResideInPackages(listOf("..domain.."))
        val aggregate = PredicateExpr.AreAnnotatedWith("com.example.acc.Aggregate")
        val cases = listOf(
            "noClasses().that().resideInAPackage(\"..domain..\").should().$callBase" to domain,
            "noClasses().that().areAnnotatedWith(com.example.acc.Aggregate.class).should().$callBase" to aggregate,
            "noClasses().that().resideInAPackage(\"..domain..\").and().areAnnotatedWith(com.example.acc.Aggregate.class).should().$callBase" to
                PredicateExpr.And(domain, aggregate),
            "noClasses().that().resideInAPackage(\"..domain..\").or().haveSimpleNameEndingWith(\"Service\").should().$callBase" to
                PredicateExpr.Or(domain, PredicateExpr.HaveSimpleNameEndingWith("Service")),
        )

        cases.forEach { (initializer, expectedPredicate) ->
            val discovered = discoverSingleRule(exactRule(initializer, "noClasses"))
            val rule = discovered.liveRule as? ClassConventionRule ?: error("$initializer: ${discovered.descriptor.supportStatus}")
            assertEquals(initializer, expectedPredicate, rule.predicate)
            assertEquals(initializer, ConditionExpr.CallMethod("com.example.acc.Base", "sm", emptyList()), rule.condition)
            assertEquals(initializer, RulePolarity.NEGATIVE, rule.polarity)
            assertEquals(initializer, ConditionEvidence.CODE_ACCESS, rule.conditionEvidence)
            assertEquals(initializer, SupportStatus.Supported, discovered.descriptor.supportStatus)
            assertEquals(initializer, expectedPredicate, discovered.descriptor.predicate)
        }
    }

    /** A selector takes the arguments that the convention path takes, and an `andShould()` condition keeps it. */
    fun testCodeAccessSelectorAcceptsConstantPackagesWithCombinedConditions() {
        val rule = parseSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                class ArchitectureRules {
                    private static final String[] DOMAIN_PACKAGES = {"..domain..", "..model.."};
                    @ArchTest static final ArchRule rule = noClasses().that().resideInAnyPackage(DOMAIN_PACKAGES)
                            .should().callMethod(java.lang.Throwable.class, "printStackTrace")
                            .andShould().accessField(java.lang.System.class, "out");
                }
            """.trimIndent(),
        ) as ClassConventionRule

        assertEquals(PredicateExpr.ResideInPackages(listOf("..domain..", "..model..")), rule.predicate)
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.CallMethod("java.lang.Throwable", "printStackTrace", emptyList()),
                ConditionExpr.AccessField("java.lang.System", "out"),
            ),
            rule.condition,
        )
        assertEquals(ConditionEvidence.CODE_ACCESS, rule.conditionEvidence)
    }

    /** Any selector leaf that the convention path does not support keeps the whole code access rule metadata-only. */
    fun testCodeAccessRulesWithUnsupportedSelectorsStayMetadataOnly() {
        myFixture.addFileToProject("com/example/acc/Base.java", "package com.example.acc; public class Base { public static void sm() {} }")
        val callBase = "should().callMethod(com.example.acc.Base.class, \"sm\")"
        assertReasons(
            listOf(
                ReasonCase(
                    "unsupported-leaf-mixed-in",
                    "noClasses().that().resideInAPackage(\"..domain..\").and().belongToAnyOf(com.example.acc.Base.class).$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedCall("belongToAnyOf", 4, UnsupportedCallKind.UNKNOWN_METHOD),
                ),
                ReasonCase(
                    "unsupported-leaf-alone",
                    "noClasses().that().doNotBelongToAnyOf(com.example.acc.Base.class).$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedCall("doNotBelongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
                ),
                ReasonCase(
                    "invalid-package-identifier",
                    "noClasses().that().resideInAPackage(\"..domain...\").$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedArgument(
                        "resideInAPackage",
                        0,
                        "invalid package identifier '..domain...': ${PackagePattern.invalidReason("..domain...")}",
                    ),
                ),
                ReasonCase(
                    "unresolved-annotation",
                    "noClasses().that().areAnnotatedWith(com.example.Missing.class).$callBase",
                    "noClasses",
                    UnsupportedReason.UnresolvedSymbol("areAnnotatedWith", "com.example.Missing"),
                ),
                ReasonCase(
                    "dynamic-package",
                    "noClasses().that().resideInAPackage(dynamicPackage).$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "dynamic reference"),
                ),
                ReasonCase(
                    "dangling-operator",
                    "noClasses().that().resideInAPackage(\"..domain..\").and().$callBase",
                    "noClasses",
                    UnsupportedReason.UnsupportedCall("and", 3, UnsupportedCallKind.INCOMPLETE_CHAIN),
                ),
                ReasonCase(
                    "positive-form-with-selector",
                    "classes().that().resideInAPackage(\"..domain..\").$callBase",
                    "classes",
                    UnsupportedReason.UnsupportedCall("callMethod", 4, UnsupportedCallKind.UNSUPPORTED_POLARITY),
                ),
            ),
        )
    }

    /** The descriptor that the Rule Overview shows is the one that the code access rules had before they were class conventions. */
    fun testCodeAccessRuleDescriptorShowsTheConditionTreeWithNegativePolarity() {
        val discovered = discoverSingleRule(
            exactRule(
                "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")" +
                    ".andShould().accessField(java.lang.System.class, \"out\").because(\"use a logger\")",
                "noClasses",
            ),
        )
        val expectedCondition = ConditionExpr.And(
            ConditionExpr.CallMethod("java.lang.Throwable", "printStackTrace", emptyList()),
            ConditionExpr.AccessField("java.lang.System", "out"),
        )
        assertEquals(expectedCondition, (discovered.liveRule as ClassConventionRule).condition)
        assertEquals("use a logger", discovered.liveRule.reason)
        with(discovered.descriptor) {
            assertEquals(SubjectKind.Classes, subject)
            assertEquals(PredicateExpr.All, predicate)
            assertEquals(expectedCondition, condition)
            assertEquals(RulePolarity.NEGATIVE, polarity)
            assertEquals("use a logger", reason)
            assertEquals(SupportStatus.Supported, supportStatus)
        }
    }

    fun testParsesOrderedMethodAndConstructorSignaturesWithMixedBooleanOperators() {
        addSignatureCodeAccessTypeStubs()
        val methodRule = parseSingleRule(
            exactRule(
                "noClasses().should()" +
                    ".callMethod(org.slf4j.Logger.class, \"error\", java.lang.String.class, java.lang.Throwable.class)" +
                    ".orShould().callMethod(org.slf4j.Logger.class, \"warn\", java.lang.String.class, java.lang.Throwable.class)" +
                    ".andShould().callMethod(org.slf4j.Logger.class, \"info\", long.class, java.lang.Object[].class)",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.And(
                ConditionExpr.Or(
                    ConditionExpr.CallMethod(
                        "org.slf4j.Logger",
                        "error",
                        listOf("java.lang.String", "java.lang.Throwable"),
                    ),
                    ConditionExpr.CallMethod(
                        "org.slf4j.Logger",
                        "warn",
                        listOf("java.lang.String", "java.lang.Throwable"),
                    ),
                ),
                ConditionExpr.CallMethod(
                    "org.slf4j.Logger",
                    "info",
                    listOf("long", "java.lang.Object[]"),
                ),
            ),
            methodRule.condition,
        )

        val constructorRule = parseSingleRule(
            exactRule(
                "noClasses().should()" +
                    ".callConstructor(org.springframework.data.domain.PageImpl.class, java.util.List.class)" +
                    ".orShould().callConstructor(org.springframework.data.domain.PageImpl.class, " +
                    "java.util.List.class, org.springframework.data.domain.Pageable.class, long.class)",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.Or(
                ConditionExpr.CallConstructor(
                    "org.springframework.data.domain.PageImpl",
                    listOf("java.util.List"),
                ),
                ConditionExpr.CallConstructor(
                    "org.springframework.data.domain.PageImpl",
                    listOf("java.util.List", "org.springframework.data.domain.Pageable", "long"),
                ),
            ),
            constructorRule.condition,
        )
        val zeroArgumentConstructorRule = parseSingleRule(
            exactRule(
                "noClasses().should().callConstructor(org.springframework.data.domain.PageImpl.class)",
                "noClasses",
            ),
        ) as ClassConventionRule
        assertEquals(
            ConditionExpr.CallConstructor("org.springframework.data.domain.PageImpl", emptyList()),
            zeroArgumentConstructorRule.condition,
        )
    }

    fun testSignatureAwareCodeAccessRequiresCompleteClassLiteralSchemas() {
        addSignatureCodeAccessTypeStubs()
        assertReasons(
            listOf(
                ReasonCase("schema-0", "noClasses().should().callMethod(org.slf4j.Logger.class)", "noClasses", UnsupportedReason.InvalidArity("callMethod", "at least 2", 1)),
                ReasonCase("schema-1", "noClasses().should().callMethod(org.slf4j.Logger.class, dynamicName, java.lang.String.class)", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 1, "dynamic reference")),
                ReasonCase("schema-2", "noClasses().should().callMethod(org.slf4j.Logger.class, \"error\", dynamicType)", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 2, "dynamic reference")),
                ReasonCase("schema-3", "noClasses().should().callMethod(\"org.slf4j.Logger\", \"error\", \"java.lang.String\")", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 0, "string literal")),
                ReasonCase("schema-4", "noClasses().should().callConstructor()", "noClasses", UnsupportedReason.InvalidArity("callConstructor", "at least 1", 0)),
                ReasonCase("schema-5", "noClasses().should().callConstructor(org.springframework.data.domain.PageImpl.class, dynamicType)", "noClasses", UnsupportedReason.UnsupportedArgument("callConstructor", 1, "dynamic reference")),
                ReasonCase("schema-6", "noClasses().should().callConstructor(\"org.springframework.data.domain.PageImpl\", \"java.util.List\")", "noClasses", UnsupportedReason.UnsupportedArgument("callConstructor", 0, "string literal")),
                ReasonCase("schema-7", "noClasses().should().callMethod(long.class, \"valueOf\")", "noClasses", UnsupportedReason.UnsupportedArgument("callMethod", 0, "non-class owner")),
                ReasonCase("schema-8", "noClasses().should().callConstructor(java.lang.Object[].class)", "noClasses", UnsupportedReason.UnsupportedArgument("callConstructor", 0, "non-class owner")),
                ReasonCase("schema-9", "noClasses().should().callMethod(org.slf4j.Logger.class, \"error\", com.example.Missing.class)", "noClasses", UnsupportedReason.UnresolvedSymbol("callMethod", "com.example.Missing")),
                ReasonCase("schema-10", "noClasses().should().callConstructor(com.example.Missing.class, java.util.List.class)", "noClasses", UnsupportedReason.UnresolvedSymbol("callConstructor", "com.example.Missing")),
                ReasonCase("schema-11", "noClasses().should().callMethod(org.slf4j.Logger.class, \"error\").orShould(customCondition())", "noClasses", UnsupportedReason.InvalidArity("orShould", "0", 1)),
                ReasonCase("schema-12", "noClasses().should().callConstructorWhere(customPredicate())", "noClasses", UnsupportedReason.UnsupportedCall("callConstructorWhere", 2, UnsupportedCallKind.UNKNOWN_METHOD)),
            ),
        )
    }
}
