package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path

/**
 * Pins which rules `rulesForPackage` and `discoveriesForPackage` return for a package: the suffix, forbidden
 * annotation, and dependency shapes are restricted by their source package selector, every other live rule applies to
 * every package, and a metadata-only rule is restricted by its analysis scope only.
 */
class RulePackageApplicabilityTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        listOf("Entity", "Aggregate", "Internal").forEach { name ->
            myFixture.addFileToProject(
                "src/test/java/com/example/applicability/$name.java",
                "package com.example.applicability; public @interface $name {}",
            )
        }
        myFixture.addFileToProject(
            "src/test/java/com/example/applicability/BaseRepository.java",
            "package com.example.applicability; public interface BaseRepository {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/applicability/Util.java",
            "package com.example.applicability; public class Util { public static void reset() {} }",
        )
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/rulePackageApplicability.java"))
    }

    fun testSourcePackageSelectorsRestrictOnlyTheSuffixForbiddenAnnotationAndDependencyShapes() {
        val service = project.service<ArchRuleProjectService>()
        assertEquals(
            setOf("unsupported_package_selector"),
            service.discoveries().filter { it.liveRule == null }.mapTo(mutableSetOf()) { it.ruleName },
        )

        val everyPackage = setOf(
            "exact_annotation_exclusivity",
            "exact_interface_naming",
            "exact_class_meta_annotation",
            "exact_method_meta_annotation",
            "exact_code_access",
            "convention_package_selector",
            "convention_without_package_selector",
        )
        val expectedLiveRules = mapOf(
            "com.example.svc" to everyPackage + "exact_suffix",
            "com.example.svc.impl" to everyPackage + "exact_suffix",
            "com.example.domain" to everyPackage + setOf("exact_forbidden_annotation", "exact_dependency_ban"),
            "com.example.app" to everyPackage + "exact_dependency_ban",
            "com.example.other" to everyPackage,
            "" to everyPackage,
        )
        val actualLiveRules = expectedLiveRules.keys.associateWith { packageName ->
            service.rulesForPackage(packageName).mapTo(mutableSetOf()) { it.ruleName }
        }
        val actualDiscoveries = expectedLiveRules.keys.associateWith { packageName ->
            service.discoveriesForPackage(packageName).mapTo(mutableSetOf()) { it.ruleName }
        }

        assertEquals(expectedLiveRules, actualLiveRules)
        assertEquals(expectedLiveRules.mapValues { (_, rules) -> rules + "unsupported_package_selector" }, actualDiscoveries)
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
