package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.RealJdkProjectDescriptor
import io.github.archunitlens.testing.addArchUnitArchitecturesDeclaration
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.testData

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

    /**
     * Issue #168: a layer rule applies to the packages whose classes can violate one of its constraints, which the layers and
     * the considered dependencies tell, and its class may be in no layer. An edit of a layer changes them.
     */
    fun testALayerRuleAppliesToThePackagesThatAConstraintConcerns() {
        myFixture.addArchUnitArchitecturesDeclaration()
        val layers = ".layer(\"Web\").definedBy(\"..web..\").layer(\"Data\").definedBy(\"..data..\")"
        val layerRules = myFixture.addFileToProject(
            "src/test/java/com/layers/LayerRules.java",
            """
                package com.layers;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.layers") class LayerRules {
                    @ArchTest static final ArchRule accessed = layeredArchitecture().consideringOnlyDependenciesInLayers()$layers
                            .whereLayer("Web").mayNotBeAccessedByAnyLayer();
                    @ArchTest static final ArchRule accessed_from_anywhere = layeredArchitecture().consideringAllDependencies()$layers
                            .whereLayer("Web").mayNotBeAccessedByAnyLayer();
                    @ArchTest static final ArchRule accesses_nothing = layeredArchitecture().consideringAllDependencies()$layers
                            .whereLayer("Data").mayNotAccessAnyLayer();
                    @ArchTest static final ArchRule no_constraint = layeredArchitecture().consideringAllDependencies()$layers;
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()
        fun rulesIn(packageName: String) = service.rulesForPackage(packageName).filterIsInstance<LayerConventionRule>().mapTo(mutableSetOf()) { it.ruleName }
        val expected = mapOf(
            "com.layers.web" to emptySet(),
            "com.layers.data" to setOf("accessed", "accessed_from_anywhere", "accesses_nothing"),
            "com.layers.util" to setOf("accessed_from_anywhere"),
            "com.elsewhere.data" to emptySet(),
        )
        assertEquals(expected, expected.mapValues { (packageName, _) -> rulesIn(packageName) })

        val document = PsiDocumentManager.getInstance(project).getDocument(layerRules) ?: error("Expected a document for the layer rules")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(document.text.replace("\"..data..\"", "\"..util..\""))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
        assertEquals(setOf("accessed", "accessed_from_anywhere", "accesses_nothing"), rulesIn("com.layers.util"))
        assertEquals(setOf("accessed_from_anywhere"), rulesIn("com.layers.data"))
    }
}
