package io.github.archunitlens.inspections

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addTestDataSources

/** Rules that forbid a meta-annotation on classes or methods. */
class MetaAnnotationInspectionTest : ArchRuleInspectionTestCase() {
    fun testClassMetaAnnotationRuleMatchesDirectAndRecursiveAnnotations() {
        addArchitectureRulesFixture("literalClassMetaAnnotation")
        myFixture.addTestDataSources("stubs/proxyAnnotations")

        val cases = listOf(
            "com.example.Proxy" to true,
            "com.example.Transactional" to true,
            "com.example.ComposedTransactional" to true,
            "com.example.DeepComposedTransactional" to true,
            "com.example.CyclicProxyA" to true,
            "com.example.CyclicUnrelatedA" to false,
            "com.example.Unrelated" to false,
            "com.example.missing.Unresolved" to false,
        )
        cases.forEach { (annotation, expectedWarning) ->
            myFixture.configureByText(
                "RemoteGateway.java",
                """
                    package com.example.api;

                    @$annotation
                    interface RemoteGateway {
                    }
                """.trimIndent(),
            )
            assertEquals(
                annotation,
                if (expectedWarning) {
                    listOf(
                        problemMessage(
                            "proxy_annotations_belong_on_concrete_classes",
                            ArchUnitLensBundle.message("inspection.problem.class.forbiddenMetaAnnotation", "com.example.Proxy"),
                        ),
                    )
                } else {
                    emptyList()
                },
                warningDescriptions(ExpectedErrors("an unresolved annotation gets no warning", annotation).takeIf { annotation == "com.example.missing.Unresolved" }),
            )
        }
    }

    fun testClassMetaAnnotationRuleHighlightsOnlyInterfaces() {
        addArchitectureRulesFixture("literalClassMetaAnnotation")
        myFixture.addTestDataSources("stubs/proxyAnnotations")
        configureJavaFixture("RemoteGatewayImpl.java", "javaSources/metaAnnotations/annotatedClass/RemoteGatewayImpl.java")
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testMethodMetaAnnotationRuleMatchesDirectAndRecursiveAnnotations() {
        addArchitectureRulesFixture("literalMethodMetaAnnotation")
        myFixture.addTestDataSources("stubs/proxyAnnotations")

        val cases = listOf(
            "com.example.Proxy" to true,
            "com.example.Transactional" to true,
            "com.example.ComposedTransactional" to true,
            "com.example.DeepComposedTransactional" to true,
            "com.example.CyclicProxyA" to true,
            "com.example.CyclicUnrelatedA" to false,
            "com.example.Unrelated" to false,
            "com.example.missing.Unresolved" to false,
        )
        cases.forEach { (annotation, expectedWarning) ->
            myFixture.configureByText(
                "RemoteGateway.java",
                """
                    package com.example.api;

                    interface RemoteGateway {
                        @$annotation
                        void execute();
                    }
                """.trimIndent(),
            )
            assertEquals(
                annotation,
                if (expectedWarning) {
                    listOf(
                        problemMessage(
                            "interface_methods_must_not_have_proxy_annotations",
                            ArchUnitLensBundle.message("inspection.problem.member.forbiddenMetaAnnotation", "com.example.Proxy"),
                        ),
                    )
                } else {
                    emptyList()
                },
                warningDescriptions(ExpectedErrors("an unresolved annotation gets no warning", annotation).takeIf { annotation == "com.example.missing.Unresolved" }),
            )
        }
    }

    fun testMethodMetaAnnotationRuleHighlightsOnlyInterfaceMethods() {
        addArchitectureRulesFixture("literalMethodMetaAnnotation")
        myFixture.addTestDataSources("stubs/proxyAnnotations")
        configureJavaFixture("RemoteGatewayImpl.java", "javaSources/metaAnnotations/annotatedMethod/RemoteGatewayImpl.java")
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testLiteralMethodMetaAnnotationRuleKeepsAnnotationRangeAndRemovalQuickFix() {
        addArchitectureRulesFixture("literalMethodMetaAnnotation")
        myFixture.addTestDataSources("stubs/proxyAnnotations")
        configureJavaFixture("RemoteGateway.java", "javaSources/metaAnnotations/annotatedMethod/RemoteGateway.java")

        val warning = warningHighlights().single()
        assertEquals("@com.example.Proxy", highlightedText(warning))
        val fixes = myFixture.getAllQuickFixes()
        assertTrue(
            fixes.map { it.text }.toString(),
            fixes.any { it.text.contains(removeAnnotationFixText("Proxy")) },
        )
    }

    fun testCustomMetaAnnotationHelperRemainsUnsupportedWithoutWarning() {
        addArchitectureRulesFixture("unsupportedCustomPredicate")
        myFixture.addTestDataSources("stubs/proxyAnnotations")

        configureJavaFixture("RemoteGateway.java", "javaSources/metaAnnotations/annotatedClass/RemoteGateway.java")

        assertTrue(warningDescriptions().isEmpty())
    }
}
