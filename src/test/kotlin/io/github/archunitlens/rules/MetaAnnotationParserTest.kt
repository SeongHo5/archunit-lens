package io.github.archunitlens.rules

/** Meta-annotation conditions of class and member rules. */
class MetaAnnotationParserTest : ArchRuleParserTestCase() {
    fun testParsesLiteralClassAndMethodMetaAnnotationSubsets() {
        myFixture.addFileToProject("com/example/Proxy.java", "package com.example; public @interface Proxy {}")
        val classRule = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule interface_proxy_annotations_are_forbidden =
                            classes()
                                    .that()
                                    .areInterfaces()
                                    .should()
                                    .notBeMetaAnnotatedWith("com.example.Proxy");
                }
            """.trimIndent(),
        )
        assertTrue(classRule.liveRule is ClassConventionRule)
        assertEquals(SubjectKind.Classes, classRule.descriptor.subject)
        assertEquals(PredicateExpr.AreInterfaces(expected = true), classRule.descriptor.predicate)
        assertEquals(
            ConditionExpr.BeMetaAnnotatedWith("com.example.Proxy", required = false),
            classRule.descriptor.condition,
        )

        val methodRule = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule interface_method_proxy_annotations_are_forbidden =
                            methods()
                                    .that()
                                    .areDeclaredInClassesThat()
                                    .areInterfaces()
                                    .should()
                                    .notBeMetaAnnotatedWith("com.example.Proxy");
                }
            """.trimIndent(),
        )
        assertEquals(
            MemberConditionExpr.BeAnnotatedWith("com.example.Proxy", metaAnnotated = true, required = false),
            (methodRule.liveRule as MemberConventionRule).condition,
        )
        assertEquals(SubjectKind.Methods, methodRule.descriptor.subject)
        assertEquals(
            PredicateExpr.Leaf("areDeclaredInClassesThat(areInterfaces)"),
            methodRule.descriptor.predicate,
        )
        assertEquals(
            ConditionExpr.Leaf("notBeMetaAnnotatedWith(com.example.Proxy)"),
            methodRule.descriptor.condition,
        )
    }

    fun testUndottedMetaAnnotationStringLeavesTheMethodMetaShapeUnresolved() {
        myFixture.addFileToProject("com/example/Proxy.java", "package com.example; public @interface Proxy {}")
        val selector = "methods().that().areDeclaredInClassesThat().areInterfaces()"
        val dotted = discoverSingleRule(exactRule("$selector.should().notBeMetaAnnotatedWith(\"com.example.Proxy\")", "methods"))
        assertTrue(dotted.liveRule is MemberConventionRule)

        val undotted = discoverSingleRule(exactRule("$selector.should().notBeMetaAnnotatedWith(\"Proxy\")", "methods"))
        assertNull(undotted.liveRule)
        assertEquals(UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "Proxy"), undotted.unsupportedReason())
    }

    fun testPositiveNotBeMetaAnnotatedWithIsLiveForEveryMemberSubject() {
        myFixture.addFileToProject("com/example/Proxy.java", "package com.example; public @interface Proxy {}")
        val selectors = listOf(
            "methods()",
            "methods().that().areDeclaredInClassesThat().resideInAPackage(\"..service..\")",
            "methods().that().areMetaAnnotatedWith(com.example.Proxy.class)",
        )
        selectors.forEach { selector ->
            val rule = parseSingleRule(exactRule("$selector.should().notBeMetaAnnotatedWith(com.example.Proxy.class)", "methods"))
            assertEquals(
                selector,
                MemberConditionExpr.BeAnnotatedWith("com.example.Proxy", metaAnnotated = true, required = false),
                (rule as MemberConventionRule).condition,
            )
            assertEquals(selector, RulePolarity.POSITIVE, rule.polarity)
        }

        listOf("members", "fields", "codeUnits", "constructors").forEach { entryPoint ->
            val rule = parseSingleRule(exactRule("$entryPoint().should().notBeMetaAnnotatedWith(com.example.Proxy.class)", entryPoint))
            assertEquals(
                entryPoint,
                MemberConditionExpr.BeAnnotatedWith("com.example.Proxy", metaAnnotated = true, required = false),
                (rule as MemberConventionRule).condition,
            )
        }
    }
}
