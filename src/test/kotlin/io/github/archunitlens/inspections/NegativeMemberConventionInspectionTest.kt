package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.psi.PsiJavaFile
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData

/** `noFields()` and `noMethods()` rules. */
class NegativeMemberConventionInspectionTest : ArchRuleInspectionTestCase() {
    fun testNegativeFieldAndMethodRulesReportOnlySelectedForbiddenDeclarations() {
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addTestDataSources("stubs/negativeMembers")
        addArchitectureRules(testData("javaSources/negativeMemberConventions/selection/ArchitectureRules.java"))
        configureJavaFixture("Query.java", "javaSources/negativeMemberConventions/selection/Query.java")

        assertEquals(
            2,
            project.service<ArchRuleProjectService>().rulesForPackage("com.example").filterIsInstance<MemberConventionRule>().size,
        )
        val candidate = (myFixture.file as PsiJavaFile).classes.first()
        val rules = project.service<ArchRuleProjectService>().rulesForPackage("com.example")
            .filterIsInstance<MemberConventionRule>()
        assertTrue(rules.any { MemberSubjectEvaluator.matches(it, candidate.fields.first(), "com.example") })
        assertTrue(
            "rules=$rules class=${candidate.qualifiedName} implements=${candidate.implementsListTypes.toList()} method=${candidate.methods.first().name}",
            rules.any { MemberSubjectEvaluator.matches(it, candidate.methods.first(), "com.example") },
        )
        // The annotation rule reports on the annotation that it forbids; the name rule on the method name.
        assertEquals(listOf("@com.example.Value", "setName"), warningHighlights().map(::highlightedText))
    }

    fun testNegativeRootNegatesEntireConditionTreeExactlyOnce() {
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addTestDataSources("stubs/negativeMembers")
        addArchitectureRules(testData("javaSources/negativeMemberConventions/joinedConditions/ArchitectureRules.java"))
        configureJavaFixture("Candidate.java", "javaSources/negativeMemberConventions/joinedConditions/Candidate.java")

        assertEquals(
            listOf("plain", "exposed", "utility"),
            warningHighlights().map(::highlightedText),
        )
    }

    fun testForbiddenMemberModifierWarningNamesTheDslMethod() {
        myFixture.addJdkStubs("java.lang.String")
        addArchitectureRules(testData("javaSources/negativeMemberConventions/modifiers/ArchitectureRules.java"))
        configureJavaFixture("Candidate.java", "javaSources/negativeMemberConventions/modifiers/Candidate.java")

        assertEquals(
            listOf(
                problemMessage(
                    "no_non_final_fields",
                    ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", "notBeFinal"),
                ),
                problemMessage(
                    "no_package_private_methods",
                    ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", "bePackagePrivate"),
                ),
            ),
            warningDescriptions(),
        )
    }

    fun testNegativeMemberRuleWithUnresolvedTargetIsMetadataOnlyAndProducesNoWarning() {
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addTestDataSources("stubs/negativeMembers")
        addArchitectureRules(testData("javaSources/negativeMemberConventions/unresolvedTarget/ArchitectureRules.java"))
        myFixture.configureByText(
            "Candidate.java",
            "package com.example; class Candidate { @com.example.Value String field; }",
        )

        val discovery = project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "unresolved" }
        assertNull(discovery.liveRule)
        assertTrue((discovery.descriptor.supportStatus as SupportStatus.Unsupported).reason is UnsupportedReason.UnresolvedSymbol)
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testHelperBackedNegativeMemberRuleIsMetadataOnlyAsWholeRuleAndProducesNoWarning() {
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addTestDataSources("stubs/negativeMembers")
        addArchitectureRules(testData("javaSources/negativeMemberConventions/customCondition/ArchitectureRules.java"))
        myFixture.configureByText(
            "Candidate.java",
            "package com.example; class Candidate { @com.example.Value String field; }",
        )

        val discovery = project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "helper_backed" }
        assertNull(discovery.liveRule)
        assertEquals(
            UnsupportedReason.HelperBackedCustomCondition,
            (discovery.descriptor.supportStatus as SupportStatus.Unsupported).reason,
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testNegativeMemberRuleWithEmptySelectionProducesNoGlobalWarning() {
        myFixture.addTestDataSources("stubs/negativeMembers")
        addArchitectureRules(testData("javaSources/negativeMemberConventions/emptySelection/ArchitectureRules.java"))
        myFixture.configureByText(
            "NotSelected.java",
            "package com.example; class NotSelected { public void setIgnored() {} }",
        )

        assertTrue(project.service<ArchRuleProjectService>().rulesForPackage("com.example").any { it is MemberConventionRule })
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testNegativeBeanFieldInjectionRuleSupportsDeclaringAndMemberMetaAnnotations() {
        myFixture.addJdkStubs("java.lang.Object")
        myFixture.addTestDataSources("stubs/negativeMembers")
        addArchitectureRules(testData("javaSources/negativeMemberConventions/fieldInjection/ArchitectureRules.java"))
        configureJavaFixture("Bean.java", "javaSources/negativeMemberConventions/fieldInjection/Bean.java")

        assertEquals(listOf("@com.example.Inject"), warningHighlights().map(::highlightedText))
    }
}
