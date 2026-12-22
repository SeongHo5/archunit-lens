package io.github.archunitlens.inspections

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData

/** Rules that forbid an annotation on a class or next to another one, with the fix that removes it. */
class ClassAnnotationInspectionTest : ArchRuleInspectionTestCase() {
    fun testForbiddenAnnotationHighlightsAndOffersRemoval() {
        addArchitectureRulesFixture("forbiddenServiceAnnotation")
        myFixture.addTestDataSources("stubs/springStereotypes")

        configureJavaFixture("OrderPolicy.java", "javaSources/classAnnotations/service/OrderPolicy.java")

        val warnings = warningDescriptions()
        assertEquals(
            listOf(
                problemMessage(
                    "domain_should_not_be_service",
                    ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "org.springframework.stereotype.Service"),
                ),
            ),
            warnings,
        )
        assertTrue(myFixture.getAllQuickFixes().any { it.text.contains(removeAnnotationFixText("Service")) })
        assertCorrectiveFixAndNavigationAvailable(
            removeAnnotationFixText("Service"),
            goToRuleFixText("domain_should_not_be_service"),
        )
    }

    fun testForbiddenAnnotationQuickFixRemovesOnlyForbiddenAnnotation() {
        addArchitectureRulesFixture("forbiddenServiceAnnotation")
        myFixture.addTestDataSources("stubs/springStereotypes")

        configureJavaFixture("OrderPolicy.java", "javaSources/classAnnotations/removal/OrderPolicy.java")

        val fix = myFixture.getAllQuickFixes().single { it.text.contains(removeAnnotationFixText("Service")) }
        myFixture.launchAction(fix)

        myFixture.checkResult(testData("javaSources/classAnnotations/removal/OrderPolicy.after.java"))
    }

    fun testForbiddenAnnotationIgnoresOutsidePackage() {
        addArchitectureRulesFixture("forbiddenServiceAnnotation")
        myFixture.addTestDataSources("stubs/springStereotypes")

        configureJavaFixture("InfrastructureService.java", "javaSources/classAnnotations/service/InfrastructureService.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testForbiddenAnnotationIgnoresDifferentAnnotationInMatchingPackage() {
        addArchitectureRulesFixture("forbiddenServiceAnnotation")
        myFixture.addTestDataSources("stubs/springStereotypes")

        configureJavaFixture("OrderPolicy.java", "javaSources/classAnnotations/component/OrderPolicy.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testForbiddenAnnotationIgnoresMethodAndFieldAnnotations() {
        myFixture.addJdkStubs("java.lang.String")
        addArchitectureRulesFixture("forbiddenServiceAnnotation")
        myFixture.addTestDataSources("stubs/springStereotypes")

        configureJavaFixture("OrderPolicy.java", "javaSources/classAnnotations/members/OrderPolicy.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testAnnotationExclusivityHighlightsForbiddenAnnotationWithBecauseReason() {
        addArchitectureRulesFixture("annotationExclusivityBecause")
        myFixture.addTestDataSources("stubs/mapperAnnotations")

        configureJavaFixture("IndoorMapper.java", "javaSources/classAnnotations/exclusivity/IndoorMapper.java")

        assertEquals(
            listOf(
                problemMessage(
                    "mapper_annotation_must_be_exclusive",
                    ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "org.example.SecondaryMapper"),
                    ArchUnitLensBundle.message("inspection.problem.reason", "Primary and secondary mapper annotations must be exclusive."),
                ),
            ),
            warningDescriptions(),
        )
        assertTrue(
            myFixture.getAllQuickFixes().first().text.contains(removeAnnotationFixText("SecondaryMapper")),
        )
        assertTrue(
            myFixture.getAllQuickFixes().any {
                it.text.contains(goToRuleFixText("mapper_annotation_must_be_exclusive"))
            },
        )
    }

    fun testAnnotationExclusivityQuickFixRemovesForbiddenAnnotation() {
        addArchitectureRulesFixture("mapperAnnotationExclusivity")
        myFixture.addTestDataSources("stubs/mapperAnnotations")

        configureJavaFixture("IndoorMapper.java", "javaSources/classAnnotations/exclusivity/IndoorMapper.java")

        val fix = myFixture.getAllQuickFixes().single {
            it.text.contains(removeAnnotationFixText("SecondaryMapper"))
        }
        myFixture.checkPreviewAndLaunchAction(fix)

        myFixture.checkResult(testData("javaSources/classAnnotations/exclusivity/IndoorMapper.after.java"))
    }

    fun testAnnotationExclusivityIgnoresClassOutsideAnalyzeScope() {
        addArchitectureRulesFixture("mapperAnnotationExclusivity")
        myFixture.addTestDataSources("stubs/mapperAnnotations")

        configureJavaFixture("OutdoorMapper.java", "javaSources/classAnnotations/exclusivity/OutdoorMapper.java")

        assertTrue(warningDescriptions().isEmpty())
    }
}
