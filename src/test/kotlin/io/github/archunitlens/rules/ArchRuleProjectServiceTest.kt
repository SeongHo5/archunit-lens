package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.testData

/** The rules that the service finds for a package of the project. */
class ArchRuleProjectServiceTest : ArchRuleProjectServiceTestCase() {
    fun testRulesForPackageFiltersByAnalyzeScopeAndPackagePatternAndCachesLookups() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @AnalyzeClasses(packages = "com.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controllers_should_end_with_controller =
                            classes().that().resideInAPackage("..controller..")
                                    .should().haveSimpleNameEndingWith("Controller");

                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val controllerRules = service.rulesForPackage("com.example.controller")
        assertEquals(listOf("controllers_should_end_with_controller"), controllerRules.map { it.ruleName })
        assertEquals(1, service.scanMetrics().packageLookupCacheMisses)
        assertEquals(1, service.scanMetrics().packageLookupCacheEntries)

        val cachedControllerRules = service.rulesForPackage("com.example.controller")
        assertEquals(controllerRules, cachedControllerRules)
        assertEquals(1, service.scanMetrics().packageLookupCacheHits)

        val domainRules = service.rulesForPackage("com.example.domain")
        assertEquals(listOf("domain_should_not_depend_on_infrastructure"), domainRules.map { it.ruleName })
        assertEquals(2, service.scanMetrics().packageLookupCacheEntries)
        assertEquals(2, service.scanMetrics().packageLookupCacheMisses)

        assertTrue(service.rulesForPackage("com.other.controller").isEmpty())
    }

    fun testAnalyzeClassesScopesPreservePackageLookupBoundaries() {
        myFixture.addJdkStubs("java.lang.String")
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        val service = project.service<ArchRuleProjectService>()
        val ruleFile = addArchitectureRules("ArchitectureRules.java", testData("archrules/analyzeScopeLiteral.java"))
        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile) ?: error("Expected rule document")
        val cases = mapOf(
            "analyzeScopeLiteral" to "com.allowed",
            "analyzeScopeConstant" to "com.allowed",
            "analyzeScopeBare" to "com.rules",
            "analyzeScopeEmpty" to "com.rules",
            "analyzeScopePackagesOf" to "com.allowed.domain",
        )
        cases.forEach { (fixture, packageName) ->
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(testData("archrules/$fixture.java"))
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }
            assertEquals(fixture, 1, service.rulesForPackage(packageName).size)
            assertEquals(fixture, 1, service.rulesForPackage("$packageName.child").size)
            assertTrue(fixture, service.rulesForPackage("${packageName}Other").isEmpty())
            assertTrue(fixture, service.rulesForPackage("com.outside").isEmpty())
        }
    }

    fun testAnalyzeClassesUnknownScopeRetainsDiscoveryWithoutPackageWarnings() {
        addArchitectureRules("ArchitectureRules.java", testData("archrules/analyzeScopeUnknownPackages.java"))
        val service = project.service<ArchRuleProjectService>()
        val discovery = service.discoveries().single()
        assertNull(discovery.liveRule)
        assertEquals(AnalyzeScope.Unknown, discovery.descriptor.scope)
        assertTrue(service.rulesForPackage("com.allowed").isEmpty())
        assertTrue(service.rulesForPackage("com.outside").isEmpty())
        assertTrue(service.discoveriesForPackage("com.allowed").isEmpty())
    }

    fun testDiscoveriesForPackageRetainsUnsupportedMetadataByAnalyzeScope() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = "com.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule custom_proxy_helper_is_unsupported =
                            classes().that().areInterfaces()
                                    .should().notBeMetaAnnotatedWith(proxyAnnotations());
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val inScopeDiscoveries = service.discoveriesForPackage("com.example.api")
        assertEquals(listOf("custom_proxy_helper_is_unsupported"), inScopeDiscoveries.map { it.ruleName })
        assertTrue(inScopeDiscoveries.single().liveRule == null)

        assertTrue(service.discoveriesForPackage("com.other.api").isEmpty())
    }

    fun testHelperBackedCustomConditionsStayMetadataOnlyInPackageLookup() {
        addArchitectureRules(
            "HelperBackedCustomConditions.java",
            testData("archrules/helperBackedCustomConditions.java"),
        )

        val service = project.service<ArchRuleProjectService>()
        val discoveries = service.discoveriesForPackage("com.example.mapper")

        assertEquals(
            setOf(
                "class_helper_condition",
                "method_helper_condition",
                "constructor_helper_condition",
                "field_helper_condition",
            ),
            discoveries.map { it.ruleName }.toSet(),
        )
        assertTrue(discoveries.all { it.liveRule == null })
        assertTrue(
            discoveries.all {
                it.descriptor.supportStatus ==
                    SupportStatus.Unsupported(UnsupportedReason.HelperBackedCustomCondition)
            },
        )
        assertTrue(service.rulesForPackage("com.example.mapper").isEmpty())
        assertTrue(service.discoveriesForPackage("com.other.mapper").isEmpty())
    }

    fun testSettingsExcludeGeneratedRuleSourcesFromDiscovery() {
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = "generated-test"
            myFixture.addFileToProject(
                "generated-test/java/com/example/GeneratedArchitectureRules.java",
                classSuffixRule("Controller", className = "GeneratedArchitectureRules"),
            )

            assertTrue(project.service<ArchRuleProjectService>().discoveries().isEmpty())
        } finally {
            state.excludedPathFragments = original
        }
    }

    fun testSignatureCodeAccessRuleUsesAnalyzeClassesPackageScope() {
        myFixture.addFileToProject(
            "src/test/java/java/lang/Throwable.java",
            "package java.lang; public class Throwable { public void printStackTrace() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/java/util/List.java",
            "package java.util; public interface List<E> {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/springframework/data/domain/PageImpl.java",
            "package org.springframework.data.domain; public class PageImpl<T> { public PageImpl(java.util.List<T> items) {} }",
        )
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @AnalyzeClasses(packages = "com.example.app")
                class ArchitectureRules {
                    @ArchTest static final ArchRule no_print_stack_trace = noClasses()
                            .should().callMethod(java.lang.Throwable.class, "printStackTrace")
                            .orShould().callConstructor(org.springframework.data.domain.PageImpl.class, java.util.List.class);
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()

        val rule = service.rulesForPackage("com.example.app").single().asCodeAccessRule
        assertTrue(rule?.condition is ConditionExpr.Or)
        assertTrue(service.rulesForPackage("com.example.other").isEmpty())
    }
}
