package io.github.archunitlens.inspections

import com.intellij.psi.JavaPsiFacade
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.addSignatureCodeAccessStubs
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData

/** Which references of a class a package dependency ban reports, and where the warning is. */
class PackageDependencyBanReferenceInspectionTest : ArchRuleInspectionTestCase() {
    fun testPackageDependencyBanHighlightsTheUseOfAForbiddenClassAndNotItsImport() {
        myFixture.addJdkStubs("java.util.List")
        addArchitectureRulesFixture("packageDependencyBan")
        myFixture.addTestDataSources("stubs/dependencyReferences")

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/listImport/OrderService.java")

        val warnings = warningHighlights()
        assertEquals(listOf("OrderJpaRepository"), warnings.map(::highlightedText))
        assertTrue(myFixture.file.text.indexOf("private OrderJpaRepository") < warnings.single().startOffset)
        assertTrue(warnings.single().description.orEmpty().startsWith(problemMessage("domain_should_not_depend_on_infrastructure")))
        assertTrue(
            myFixture.getAllQuickFixes().any {
                it.text.contains(goToRuleFixText("domain_should_not_depend_on_infrastructure"))
            },
        )
    }

    fun testPackageDependencyBanIgnoresSegmentSubstring() {
        addArchitectureRulesFixture("packageDependencyBan")
        myFixture.addTestDataSources("stubs/dependencyReferences")

        configureJavaFixture("DomainService.java", "javaSources/packageDependencyBan/packageSegments/DomainService.java")
        assertTrue(warningDescriptions().any { it.startsWith(problemMessage("domain_should_not_depend_on_infrastructure")) })

        configureJavaFixture("NotDomainService.java", "javaSources/packageDependencyBan/packageSegments/NotDomainService.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testPackageDependencyBanIgnoresAllowedTargets() {
        myFixture.addJdkStubs("java.util.List")
        addArchitectureRulesFixture("packageDependencyBan")
        myFixture.addTestDataSources("stubs/dependencyReferences")
        myFixture.addFileToProject(
            "src/test/java/com/example/domain/shared/Money.java",
            "package com.example.domain.shared; public class Money {}",
        )

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/allowedTargets/ForbiddenAndAllowed.java")
        val controlWarnings = warningDescriptions()
        assertTrue(controlWarnings.any { it.contains("com.example.infrastructure.persistence.OrderJpaRepository") })
        assertFalse(controlWarnings.any { it.contains("com.example.domain.shared.Money") })

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/allowedTargets/OnlyAllowed.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testPackageDependencyBanReportsClassesImportedOnDemandOnlyWhereTheyAreUsed() {
        addArchitectureRulesFixture("packageDependencyBan")
        myFixture.addFileToProject(
            "com/example/infrastructure/persistence/OrderJpaRepository.java",
            "package com.example.infrastructure.persistence; public class OrderJpaRepository {}",
        )
        assertNotNull(JavaPsiFacade.getInstance(project).findPackage("com.example.infrastructure.persistence"))

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/onDemandImport/Used.java")
        assertEquals(listOf("OrderJpaRepository"), warningHighlights().map(::highlightedText))

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/onDemandImport/Unused.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testPackageDependencyBanSupportsResideInAnyPackageSourceAndTarget() {
        addArchitectureRulesFixture("resideInAnyPackageDependencyBan")
        myFixture.addFileToProject(
            "src/test/java/com/example/adapter/http/OrderController.java",
            "package com.example.adapter.http; public class OrderController {}",
        )

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/anyPackage/OrderService.java")

        val warnings = warningDescriptions()
        assertTrue(warnings.any { it.startsWith(problemMessage("application_should_not_depend_on_adapters")) })
        assertTrue(warnings.any { it.contains("com.example.adapter.http.OrderController") })
        assertTrue(warnings.any { it.contains("..adapter..") })
    }

    fun testPackageDependencyBanHighlightsResolvedReferenceKindsWithoutImports() {
        addArchitectureRulesFixture("resideInAnyPackageDependencyBan")
        myFixture.addTestDataSources("stubs/dependencyReferences")

        configureJavaFixture("OrderService.java", "javaSources/dependencyReferences/OrderService.java")

        val warnings = warningDescriptions()
        assertTrue(warnings.any { it.contains("com.example.infrastructure.persistence.BaseRepository") })
        assertTrue(warnings.any { it.contains("com.example.adapter.ExternalPort") })
        assertTrue(warnings.any { it.contains("com.example.infrastructure.persistence.OrderJpaRepository") })
        assertTrue(warnings.any { it.contains("com.example.infrastructure.persistence.OrderDto") })
        assertTrue(warnings.any { it.contains("com.example.adapter.ExternalRequest") })
    }

    fun testPackageDependencyBanReportsEachElementOncePerRequirement() {
        addArchitectureRulesFixture("packageDependencyBan")
        myFixture.addTestDataSources("stubs/dependencyReferences")

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/severalRules/OrderService.java")

        // The field type is a dependency on both OrderJpaRepository and OrderJpaRepository[], reported once.
        val warnings = warningHighlights()
        assertEquals(listOf("OrderJpaRepository"), warnings.map(::highlightedText))
        assertTrue(violationLine(warnings.single().description).orEmpty().contains(dependencyKind("fieldType")))
        assertTrue(violationLine(warnings.single().description).orEmpty().contains("'com.example.infrastructure.persistence.OrderJpaRepository'"))

        addArchitectureRules(testData("javaSources/packageDependencyBan/severalRules/SecondRules.java"), "SecondRules.java")
        // The rules ban the dependency through different packages, so the warnings differ in detail and stay apart.
        val warningsOfTwoRules = warningHighlights()
        assertEquals(listOf("OrderJpaRepository", "OrderJpaRepository"), warningsOfTwoRules.map(::highlightedText))
        assertEquals(
            setOf(listOf("domain_should_not_depend_on_infrastructure"), listOf("order_should_not_depend_on_persistence")),
            warningsOfTwoRules.mapTo(mutableSetOf()) { violatedRuleNames(it.description) },
        )

        addArchitectureRules(testData("javaSources/packageDependencyBan/severalRules/ThirdRules.java"), "ThirdRules.java")
        // A rule that bans the same dependency through the same package shares the warning of the first rule.
        val warningsOfThreeRules = warningHighlights()
        assertOneWarningPerElementAndRequirement(warningsOfThreeRules)
        assertEquals(listOf("OrderJpaRepository", "OrderJpaRepository"), warningsOfThreeRules.map(::highlightedText))
        assertEquals(
            setOf(
                listOf("domain_should_not_depend_on_infrastructure", "order_should_not_depend_on_infrastructure"),
                listOf("order_should_not_depend_on_persistence"),
            ),
            warningsOfThreeRules.mapTo(mutableSetOf()) { violatedRuleNames(it.description) },
        )
    }

    fun testPackageDependencyBanIgnoresUnresolvedReferences() {
        addArchitectureRulesFixture("packageDependencyBan")

        configureJavaFixture("OrderService.java", "javaSources/packageDependencyBan/unresolvedType/OrderService.java")

        assertTrue(warningDescriptions(ExpectedErrors("an unresolved type is no dependency", "MissingInfrastructureType")).isEmpty())
    }

    /** Issue #299: a package dependency ban reads no dependency from a call or field access that does not compile. */
    fun testPackageDependenciesAreReadOnlyFromCodeThatCompiles() {
        myFixture.addSignatureCodeAccessStubs()
        myFixture.addTestDataSources("stubs/partlyInaccessibleTargets")
        addArchitectureRules(testData("javaSources/packageDependencyBan/codeThatCompiles/ArchitectureRules.java"))
        val invalid = myFixture.addFileToProject(
            "src/test/java/com/example/callers/InvalidCalls.java",
            testData("javaSources/packageDependencyBan/codeThatCompiles/InvalidCalls.java"),
        )
        val valid = myFixture.addFileToProject(
            "src/test/java/com/example/callers/ValidCalls.java",
            testData("javaSources/packageDependencyBan/codeThatCompiles/ValidCalls.java"),
        )

        // The superclass is a dependency either way; only the valid super(...) adds a constructor call.
        val badSuper = "static class BadSuper extends org.example.Base { BadSuper() { super(1); } }"
        val invalidCalls = ExpectedErrors(
            "calls and accesses that do not compile are no dependency",
            "super(1)",
            "new org.example.Target()",
            "new org.example.HiddenTarget(\"x\")",
            "new org.example.AbstractTarget()",
            "org.example.Target.call(1)",
            "org.example.Target.hidden()",
            "org.example.Target.instanceMethod()",
            "org.example.Target.secret",
            "org.example.Target.instanceField",
        )
        assertEquals(listOf(badSuper), warnedLines(invalid, invalidCalls))
        val goodSuper = "static class GoodSuper extends org.example.Base { GoodSuper() { super(\"x\"); } }"
        assertEquals(
            listOf(goodSuper, goodSuper, "new org.example.Target(\"x\");", "org.example.Target.call(\"x\");", "org.example.Target.open = 1;"),
            warnedLines(valid),
        )
    }

    private fun dependencyKind(key: String): String = ArchUnitLensBundle.message("inspection.problem.dependency.$key")
}
