package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.testData

/** Class rules with the predicates and conditions of the class subject, and the rules that stay metadata-only. */
class ClassConventionInspectionTest : ArchRuleInspectionTestCase() {
    fun testClassConventionReportsIndependentAndShouldViolations() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Mapper.java",
            "package com.example; public @interface Mapper {}",
        )
        addArchitectureRulesFixture("classConventionMapper")
        configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")

        val highlights = warningHighlights()
        val warnings = highlights.mapNotNull { it.description }
        assertEquals(3, warnings.size)
        assertTrue(highlights.all { highlightedText(it) == "BrokenAdapter" })
        assertTrue(warnings[0].contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")))
        assertTrue(warnings[1].contains(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Mapper")))
        assertTrue(warnings[2].contains(ArchUnitLensBundle.message("inspection.problem.class.missingAnnotation", "com.example.Mapper")))
    }

    fun testClassConventionWithADefaultPackageAnnotationClassLiteralIsLive() {
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("realLibrary/junit/AnalyzeClasses.java"))
        myFixture.addFileToProject("DefaultMarker.java", "public @interface DefaultMarker {}")
        myFixture.addFileToProject(
            "DefaultPackageRules.java",
            testData("javaSources/classConventionRules/defaultPackageAnnotation/DefaultPackageRules.java"),
        )

        assertSingleClassWarning(
            ClassConditionCase(
                "@DefaultMarker class Order {}",
                "Order",
                ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "DefaultMarker"),
                expectedText = "@DefaultMarker",
            ),
        )
        assertNoClassWarning("class PlainOrder {}")
    }

    fun testEveryClassConditionReportsOnlyViolatingDeclarationRange() {
        listOf("@interface Required", "@interface Forbidden", "class Base").forEach { declaration ->
            val name = declaration.substringAfter(' ')
            myFixture.addFileToProject("src/test/java/com/example/$name.java", "package com.example; public $declaration {}")
        }
        addArchitectureRulesFixture("classConventionConditionMatrix")

        listOf("package com.example.case3.required; class GoodCase3 {}", "package com.example.case4.api; class GoodCase4 {}").forEach(::assertNoClassWarning)
        listOf(
            ClassConditionCase(
                "package com.example.case1; @com.example.Required class GoodCase1 {} class BadCase1 {}",
                "BadCase1",
                ArchUnitLensBundle.message("inspection.problem.class.missingAnnotation", "com.example.Required"),
            ),
            ClassConditionCase(
                "package com.example.case2; class GoodCase2 {} @com.example.Forbidden class BadCase2 {}",
                "BadCase2",
                ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "com.example.Forbidden"),
                expectedText = "@com.example.Forbidden",
            ),
            ClassConditionCase(
                "package com.example.case3; class BadCase3 {}",
                "BadCase3",
                ArchUnitLensBundle.message("inspection.problem.class.outsidePackages", "..required.."),
            ),
            ClassConditionCase(
                "package com.example.case4; class BadCase4 {}",
                "BadCase4",
                ArchUnitLensBundle.message("inspection.problem.class.outsidePackages", "..required.., ..api.."),
            ),
            ClassConditionCase(
                "package com.example.case5; class GoodService {} class BadCase5 {}",
                "BadCase5",
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Service"),
            ),
            ClassConditionCase(
                "package com.example.case6; class GoodCase6 {} class BadCase6Impl {}",
                "BadCase6Impl",
                ArchUnitLensBundle.message("inspection.problem.class.forbiddenSuffix", "Impl"),
            ),
            ClassConditionCase(
                "package com.example.case7; interface GoodCase7 {} class BadCase7 {}",
                "BadCase7",
                ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface"),
            ),
            ClassConditionCase(
                "package com.example.case8; class GoodCase8 {} interface BadCase8 {}",
                "BadCase8",
                ArchUnitLensBundle.message("inspection.problem.class.mustNotBeInterface"),
            ),
            ClassConditionCase(
                "package com.example.case9; enum GoodCase9 { VALUE } class BadCase9 {}",
                "BadCase9",
                ArchUnitLensBundle.message("inspection.problem.class.mustBeEnum"),
            ),
            ClassConditionCase(
                "package com.example.case10; class GoodCase10 {} enum BadCase10 { VALUE }",
                "BadCase10",
                ArchUnitLensBundle.message("inspection.problem.class.mustNotBeEnum"),
            ),
            ClassConditionCase(
                "package com.example.case11; class GoodCase11 extends com.example.Base {} class BadCase11 {}",
                "BadCase11",
                ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.Base"),
            ),
        ).forEach(::assertSingleClassWarning)
    }

    fun testSpringMapStructAndMyBatisClassConventions() {
        addArchitectureRulesFixture("classConventionExamples")

        configureJavaFixture("BrokenEndpoint.java", "javaSources/classConventions/BrokenEndpoint.java")
        val springWarnings = warningDescriptions()
        assertEquals(2, springWarnings.size)
        assertTrue(springWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Controller")) })
        assertTrue(
            springWarnings.any {
                it.contains(
                    ArchUnitLensBundle.message(
                        "inspection.problem.class.missingAnnotation",
                        "org.springframework.stereotype.Controller",
                    ),
                )
            },
        )

        configureJavaFixture("OrderConverter.java", "javaSources/classConventions/OrderConverter.java")
        val mapStructWarnings = warningDescriptions()
        assertEquals(2, mapStructWarnings.size)
        assertTrue(mapStructWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")) })
        assertTrue(
            mapStructWarnings.any {
                it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingAnnotation", "org.mapstruct.Mapper"))
            },
        )

        configureJavaFixture("BrokenRepository.java", "javaSources/classConventions/BrokenRepository.java")
        val myBatisWarnings = warningDescriptions()
        assertEquals(3, myBatisWarnings.size)
        assertTrue(myBatisWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")) })
        assertTrue(myBatisWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Mapper")) })
        assertTrue(
            myBatisWarnings.any {
                it.contains(
                    ArchUnitLensBundle.message(
                        "inspection.problem.class.missingAnnotation",
                        "org.apache.ibatis.annotations.Mapper",
                    ),
                )
            },
        )
    }

    fun testClassConventionPreservesAnalyzeScopeAndBecause() {
        addArchitectureRulesFixture("classConventionScopeBecause")

        configureJavaFixture("OrderServiceImpl.java", "javaSources/classConventions/OrderServiceImpl.java")
        val warning = warningDescriptions().single()
        assertTrue(warning.contains(ArchUnitLensBundle.message("inspection.problem.class.forbiddenSuffix", "Impl")))
        assertTrue(warning.contains(ArchUnitLensBundle.message("inspection.problem.reason", "Implementations stay behind ports.")))

        myFixture.configureByText(
            "OutsideServiceImpl.java",
            "package com.example.outside; class OutsideServiceImpl {}",
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testUnsupportedClassConditionSiblingProducesNoWarning() {
        addArchitectureRulesFixture("classConventionUnsupportedSibling")
        configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testUnresolvedAssignableClassConditionProducesNoWarning() {
        addArchitectureRules(testData("javaSources/classConventionRules/unresolvedAssignableTarget/ArchitectureRules.java"))
        myFixture.configureByText("Candidate.java", "package com.example; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testUnresolvedClassLiteralsInExactHandlersProduceNoWarning() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Custom.java",
            testData("javaSources/classConventionRules/unresolvedClassLiterals/Custom.java"),
        )
        addArchitectureRulesFixture("exactUnresolvedClassLiterals")
        configureJavaFixture("BrokenMapper.java", "javaSources/classConventionRules/unresolvedClassLiterals/BrokenMapper.java")

        assertTrue(warningDescriptions(ExpectedErrors("classes with unresolved annotations get no warning", "com.example.missing.Required", "com.example.missing.Forbidden")).isEmpty())
    }

    fun testClassConventionPredicateExclusionProducesNoWarning() {
        addArchitectureRules(testData("javaSources/classConventionRules/predicateExclusion/ArchitectureRules.java"))
        myFixture.configureByText("Outside.java", "package com.example.web; class Outside {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testDynamicClassPredicateArgumentProducesNoWarning() {
        addArchitectureRules(testData("javaSources/classConventionRules/dynamicPredicate/ArchitectureRules.java"))
        myFixture.configureByText("Candidate.java", "package com.example.api; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testInvalidClassPackageIdentifiersProduceNoWarning() {
        addArchitectureRules(testData("javaSources/classConventionRules/invalidPackageIdentifiers/ArchitectureRules.java"))

        myFixture.configureByText("Candidate.java", "package com.service; class Candidate {}")
        val candidateWarnings = warningDescriptions()
        assertEquals(candidateWarnings.toString(), 1, candidateWarnings.size)
        assertTrue(candidateWarnings.single().startsWith(problemMessage("valid_wildcard_control")))
        myFixture.configureByText("Outside.java", "package com.other; class Outside {}")
        val outsideWarnings = warningDescriptions()
        assertEquals(outsideWarnings.toString(), 1, outsideWarnings.size)
        assertTrue(outsideWarnings.single().startsWith(problemMessage("valid_wildcard_control")))
    }

    fun testMalformedClassPredicateGrammarProducesNoWarning() {
        addArchitectureRules(testData("javaSources/classConventionRules/malformedPredicate/ArchitectureRules.java"))
        myFixture.configureByText("Candidate.java", "package com.example.service; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testSelectorlessClassPredicateProducesNoWarning() {
        addArchitectureRules(testData("javaSources/classConventionRules/selectorlessPredicate/ArchitectureRules.java"))
        myFixture.configureByText("Candidate.java", "package com.example; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testClassFactsHighlightRecordsAndResolvedMetaModifiersWithBoundedPackageList() {
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.addFileToProject(
            "src/test/java/com/example/Transactional.java",
            "package com.example; public @interface Transactional {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ComposedTransactional.java",
            "package com.example; @com.example.Transactional public @interface ComposedTransactional {}",
        )
        addArchitectureRules(testData("javaSources/classConventionRules/recordsAndModifiers/ArchitectureRules.java"))
        assertEquals(2, project.service<ArchRuleProjectService>().discoveries().size)
        assertTrue(project.service<ArchRuleProjectService>().discoveries().all { it.liveRule != null })

        myFixture.configureByText(
            "BrokenUtility.java",
            "package com.example.util; @com.example.ComposedTransactional class BrokenUtility {}",
        )
        val brokenWarnings = warningDescriptions()
        assertEquals(2, brokenWarnings.size)
        assertTrue(brokenWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeRecord")) })
        assertTrue(
            brokenWarnings.any {
                it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingModifier", "FINAL"))
            },
        )

        myFixture.configureByText(
            "UtilityRecord.java",
            "package com.example.util; @com.example.ComposedTransactional record UtilityRecord() {}",
        )
        val recordWarnings = warningDescriptions()
        assertEquals(1, recordWarnings.size)
        assertTrue(
            recordWarnings.single().contains(ArchUnitLensBundle.message("inspection.problem.class.forbiddenModifier", "FINAL")),
        )
    }

    fun testUnsafeStaticClassFactsProduceNoWarnings() {
        myFixture.addFileToProject(
            "src/test/java/com/example/JavaModifier.java",
            "package com.example; public enum JavaModifier { FINAL }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Packages.java",
            "package com.example; public class Packages { public static final String[] VALUES = {\"..util..\"}; }",
        )
        addArchitectureRules(testData("javaSources/classConventionRules/unsafeStaticFacts/ArchitectureRules.java"))

        myFixture.configureByText("Candidate.java", "package com.example.util; public final class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testHelperBackedCustomConditionRemainsMetadataOnlyWithoutWarning() {
        myFixture.addJdkStubs("java.lang.Object")
        addArchitectureRulesFixture("helperBackedCustomConditions")

        configureJavaFixture("BrokenMapper.java", "javaSources/classConventionRules/customConditions/BrokenMapper.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    private fun assertSingleClassWarning(case: ClassConditionCase) {
        myFixture.configureByText("${case.violatingClass}.java", case.code)
        val warnings = warningHighlights()
        assertEquals("${case.violatingClass}: ${warnings.mapNotNull { it.description }}", 1, warnings.size)
        val warning = warnings.single()
        assertTrue(case.violatingClass, violationLines(warning.description).any { it.contains(case.expectedDetail) })
        assertEquals(case.expectedText, highlightedText(warning))
    }

    private fun assertNoClassWarning(code: String) {
        myFixture.configureByText("Compliant.java", code)
        assertTrue(warningHighlights().isEmpty())
    }

    /** [expectedText] is the reported range, the class name unless the warning is on another element such as an annotation. */
    private class ClassConditionCase(
        val code: String,
        val violatingClass: String,
        val expectedDetail: String,
        val expectedText: String = violatingClass,
    )
}
