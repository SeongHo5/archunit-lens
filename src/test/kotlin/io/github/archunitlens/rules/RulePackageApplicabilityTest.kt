package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import java.nio.file.Path

/**
 * Pins which rules `rulesForPackage` and `discoveriesForPackage` return for a package: the suffix, forbidden
 * annotation, and dependency shapes are restricted by their source package selector, a class convention rule by the
 * package leaves of its selector (each conjunct of `and()`, both sides of `or()`), a rule of `theClass(...)` or
 * `noClass(...)` by the package of its class, every other live rule applies to every package, and a metadata-only rule
 * is restricted by its analysis scope only.
 */
class RulePackageApplicabilityTest : BasePlatformTestCase() {
    private lateinit var rulesFile: PsiFile

    /** Without a JDK, `theClass(Class)` and `theClass(String)` are ambiguous, since neither parameter type resolves. */
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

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
        myFixture.addFileToProject("src/test/java/com/example/svc/Order.java", "package com.example.svc; public class Order {}")
        myFixture.addFileToProject("src/test/java/Order.java", "public class Order {}")
        rulesFile = myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", testData("archrules/rulePackageApplicability.java"))
    }

    fun testSourcePackageSelectorsRestrictTheRulesTheySelectFor() {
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
            "code_access_annotation_selector",
            "convention_without_package_selector",
            "convention_or_without_package_selector",
            "convention_outside_package_selector",
            "convention_not_full_name",
        )
        val inSvc = setOf("exact_suffix", "convention_package_selector", "convention_package_selectors_or")
        val expectedLiveRules = mapOf(
            "com.example.svc" to everyPackage + inSvc + "single_class",
            "com.example.svc.impl" to everyPackage + inSvc + "convention_package_selectors_and",
            "com.example.domain" to everyPackage + setOf("exact_forbidden_annotation", "exact_dependency_ban", "code_access_package_selector"),
            "com.example.app" to everyPackage + setOf("exact_dependency_ban", "convention_package_selectors_or"),
            "com.example.applicability" to everyPackage + "single_class_by_literal",
            "com.example.other" to everyPackage,
            "" to everyPackage + "single_class_of_the_default_package",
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

    /** The package lookup of a class convention rule follows an edit of its selector instead of reusing the old result. */
    fun testEditedSelectorChangesThePackagesOfAClassConventionRule() {
        val service = project.service<ArchRuleProjectService>()
        assertFalse(service.rulesForPackage("com.example.other").any { it.ruleName == "convention_package_selector" })

        val document = PsiDocumentManager.getInstance(project).getDocument(rulesFile) ?: error("Expected a document for the rule file")
        val selector = "convention_package_selector = classes().that().resideInAPackage(\"..svc..\")"
        val offset = document.text.indexOf(selector)
        assertTrue(offset >= 0)
        WriteCommandAction.runWriteCommandAction(project) {
            document.replaceString(offset, offset + selector.length, selector.replace("..svc..", "..other.."))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        assertTrue(service.rulesForPackage("com.example.other").any { it.ruleName == "convention_package_selector" })
        assertFalse(service.rulesForPackage("com.example.svc").any { it.ruleName == "convention_package_selector" })
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}
