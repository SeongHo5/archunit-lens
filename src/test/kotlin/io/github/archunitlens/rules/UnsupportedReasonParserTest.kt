package io.github.archunitlens.rules

import io.github.archunitlens.testing.testData

/** The reason that a rule outside the supported scope is listed with. */
class UnsupportedReasonParserTest : ArchRuleParserTestCase() {
    fun testUnsupportedReasonsNameTheActualCauseByValue() {
        myFixture.addFileToProject(
            "com/example/acc/Base.java",
            "package com.example.acc; public class Base { public void sm() {} }",
        )
        val cases = listOf(
            ReasonCase(
                "unsupported-selector-with-resolved-owner",
                "noClasses().that().belongToAnyOf(com.example.acc.Base.class).should().callMethod(com.example.acc.Base.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnsupportedCall("belongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            ReasonCase(
                "positive-form-with-resolved-owner",
                "classes().should().callMethod(com.example.acc.Base.class, \"sm\")",
                "classes",
                UnsupportedReason.UnsupportedCall("callMethod", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
            ),
            ReasonCase(
                "unresolved-owner-control",
                "noClasses().should().callMethod(com.example.Missing.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("callMethod", "com.example.Missing"),
            ),
            ReasonCase(
                "selector-with-unresolved-owner-control",
                "noClasses().that().resideInAPackage(\"..domain..\").should().callMethod(com.example.Missing.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("callMethod", "com.example.Missing"),
            ),
            // belongToAnyOf() has no row, so the call itself blocks the rule and its argument is never read.
            ReasonCase(
                "unresolved-literal-in-a-call-without-a-row",
                "noClasses().that().belongToAnyOf(com.example.Missing.class).should()" +
                    ".callMethod(com.example.acc.Base.class, \"sm\")",
                "noClasses",
                UnsupportedReason.UnsupportedCall("belongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            ReasonCase(
                "dependency-condition-after-code-access-condition",
                "noClasses().should().callMethod(com.example.acc.Base.class, \"sm\")" +
                    ".orShould().dependOnClassesThat().belongToAnyOf(com.example.Missing.class)",
                "noClasses",
                UnsupportedReason.UnsupportedCall("dependOnClassesThat", 4, UnsupportedCallKind.UNSUPPORTED_AT_POSITION),
            ),
            ReasonCase(
                "positive-form-jdk-owner",
                "classes().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")",
                "classes",
                UnsupportedReason.UnsupportedCall("callMethod", 2, UnsupportedCallKind.UNSUPPORTED_POLARITY),
            ),
            ReasonCase(
                "unsupported-selector-field-access",
                "noClasses().that().doNotBelongToAnyOf(java.lang.System.class).should().accessField(java.lang.System.class, \"out\")",
                "noClasses",
                UnsupportedReason.UnsupportedCall("doNotBelongToAnyOf", 2, UnsupportedCallKind.UNKNOWN_METHOD),
            ),
            ReasonCase(
                "foreign-sibling-condition",
                "noClasses().should().accessField(java.lang.System.class, \"out\").orShould().bePublic()",
                "noClasses",
                UnsupportedReason.UnsupportedCall("bePublic", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION),
            ),
            ReasonCase(
                "lambda-sibling-condition",
                "noClasses().should().accessField(java.lang.System.class, \"out\").orShould((item, events) -> {})",
                "noClasses",
                UnsupportedReason.InvalidArity("orShould", "0", 1),
            ),
            ReasonCase(
                "unresolved-parameter-type",
                "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\", String.class)",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("callMethod", "String"),
            ),
            ReasonCase(
                "unresolved-field-owner",
                "noClasses().should().accessField(com.example.Missing.class, \"out\")",
                "noClasses",
                UnsupportedReason.UnresolvedSymbol("accessField", "com.example.Missing"),
            ),
            ReasonCase("methods-subject", "methods().should().beInterfaces()", "methods", UnsupportedReason.UnsupportedCall("beInterfaces", 2, UnsupportedCallKind.UNSUPPORTED_AT_POSITION)),
            ReasonCase(
                "constructors-subject",
                "constructors().should().beFinal()",
                "constructors",
                UnsupportedReason.UnsupportedCall("beFinal", 2, UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT),
            ),
        )

        assertReasons(cases)
    }

    /** The type-bearing shapes that exact handlers once owned stay metadata-only with the unresolved class literal. */
    fun testUnresolvedClassLiteralsKeepEveryTypeBearingFormerExactHandlerShapeMetadataOnly() {
        val file = configureJava(testData("archrules/exactUnresolvedClassLiterals.java"))
        val expectedCases = mapOf(
            "unresolved_forbidden_annotation" to UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "com.example.missing.Forbidden"),
            "unresolved_annotation_exclusivity" to UnsupportedReason.UnresolvedSymbol("areAnnotatedWith", "com.example.missing.Required"),
            "unresolved_interface_assignability" to UnsupportedReason.UnresolvedSymbol("beAssignableTo", "com.example.missing.Base"),
            "unresolved_class_meta_annotation" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
            "unresolved_method_meta_annotation" to UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", "com.example.missing.Proxy"),
        )

        val sources = ArchRuleSourceFinder.findInFile(file).associateBy { it.ruleName }
        assertEquals(expectedCases.keys, sources.keys)
        expectedCases.forEach { (ruleName, expectedReason) ->
            val source = sources.getValue(ruleName) as ArchRuleSource
            val discovered = ArchRuleParser.discover(source) ?: error("Expected discovered rule")
            assertNull(discovered.liveRule)
            assertEquals(expectedReason, (discovered.descriptor.supportStatus as SupportStatus.Unsupported).reason)
        }
    }

    fun testMixedLiteralAndDynamicExactArgumentsStayMetadataOnly() {
        val discovered = discoverSingleRule(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                class ArchitectureRules {
                    static String dynamicPackage = "..adapter..";
                    @ArchTest static final ArchRule rule = noClasses().that()
                            .resideInAnyPackage("..domain..", dynamicPackage)
                            .should().dependOnClassesThat().resideInAPackage("..adapter..");
                }
            """.trimIndent(),
        )

        assertNull(discovered.liveRule)
        // The selector of a dependency rule is read as that of any class rule, which takes literals or one constant array.
        assertEquals(UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument"), discovered.unsupportedReason())
    }
}
