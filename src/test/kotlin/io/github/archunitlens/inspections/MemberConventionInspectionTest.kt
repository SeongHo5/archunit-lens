package io.github.archunitlens.inspections

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData

/** Rules that require a property of the selected methods and constructors. */
class MemberConventionInspectionTest : ArchRuleInspectionTestCase() {
    fun testMethodAndConstructorDeclarationConventionsHighlightExplicitAndImplicitUtilityDeclarations() {
        myFixture.addTestDataSources("stubs/memberConventions")
        addArchitectureRulesFixture("methodConstructorConventions")
        configureJavaFixture("UtilityClasses.java", "javaSources/memberConventions/utilityClasses/UtilityClasses.java")

        val warnings = warningHighlights()
        assertEquals(3, warnings.size)
        assertEquals(
            listOf("ExplicitUtility", "bad", "ImplicitUtility"),
            warnings.map(::highlightedText),
        )
        assertTrue(warnings[0].description.orEmpty().contains(ArchUnitLensBundle.message("inspection.problem.member.mustBePrivate")))
        assertTrue(warnings[1].description.orEmpty().contains(ArchUnitLensBundle.message("inspection.problem.member.mustBeStatic")))
        assertTrue(warnings[2].description.orEmpty().contains(ArchUnitLensBundle.message("inspection.problem.member.mustBePrivate")))
    }

    fun testControllerMethodConventionUsesDirectAndTransitiveMetaAnnotationsAndRawReturnTypes() {
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addTestDataSources("stubs/memberConventions")
        addArchitectureRulesFixture("methodConstructorConventions")
        configureJavaFixture("OrderController.java", "javaSources/memberConventions/returnTypes/OrderController.java")

        val warnings = warningHighlights()
        assertEquals(5, warnings.size)
        assertEquals(
            listOf("mismatch", "noContent", "status", "array", "sameSimpleName"),
            warnings.map(::highlightedText),
        )
        assertTrue(
            warnings.all {
                it.description.orEmpty().contains(
                    ArchUnitLensBundle.message("inspection.problem.member.rawReturnType", "com.example.ResponseEntity"),
                )
            },
        )
    }

    fun testMemberConventionSkipsUnresolvedRuleTargetsAndCandidateAnnotationOrReturnTypes() {
        myFixture.addTestDataSources("stubs/memberConventions")
        addArchitectureRules(testData("javaSources/memberConventions/unresolvedRuleTarget/ArchitectureRules.java"))
        configureJavaFixture("UnresolvedController.java", "javaSources/memberConventions/unresolvedRuleTarget/UnresolvedController.java")

        assertTrue(warningDescriptions(ExpectedErrors("a member with an unresolved annotation and type gets no warning", "com.example.missing.RequestMapping", "com.example.missing.ResponseEntity")).isEmpty())
    }

    fun testUnresolvedCandidateMetaAnnotationMakesOrPredicateFailClosed() {
        myFixture.addTestDataSources("stubs/memberConventions")
        addArchitectureRules(testData("javaSources/memberConventions/unresolvedCandidate/ArchitectureRules.java"))
        configureJavaFixture("UnresolvedController.java", "javaSources/memberConventions/unresolvedCandidate/UnresolvedController.java")

        // Once the return type resolves the rule warns, because the declaring class alone decides the or() of the selector.
        val unresolved = ExpectedErrors("an unresolved annotation and return type get no warning", "com.example.missing.RequestMapping", "String")
        assertTrue(warningDescriptions(unresolved).isEmpty())
    }

    fun testUnsupportedMemberConventionSiblingProducesNoWarning() {
        myFixture.addTestDataSources("stubs/memberConventions")
        addArchitectureRules(testData("javaSources/memberConventions/dynamicPackage/ArchitectureRules.java"))
        myFixture.configureByText(
            "Utility.java",
            "package com.example.util; class Utility { void notStatic() {} }",
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testConstructorEntryPointArgumentsProduceNoWarningsWhileOrdinaryConstructorRuleStillApplies() {
        addArchitectureRules(testData("javaSources/memberConventions/entryPointArguments/ArchitectureRules.java"))
        myFixture.configureByText(
            "Utility.java",
            "package com.example.util; class Utility { Utility() {} }",
        )

        assertEquals(
            listOf("Utility"),
            warningHighlights().map(::highlightedText),
        )
    }
}
