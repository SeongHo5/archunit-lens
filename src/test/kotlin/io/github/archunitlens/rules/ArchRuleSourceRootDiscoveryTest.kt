package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.markContentRoot
import io.github.archunitlens.testing.withContentRoot
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewFilter
import io.github.archunitlens.ui.RuleOverviewItem

/**
 * Rule discovery considers only Java files under Java source roots. The light fixture's own source root keeps the
 * positive control `kept_rule` in every test, so an empty result can never mean that discovery found nothing at all.
 */
class ArchRuleSourceRootDiscoveryTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("src/test/java/com/example/KeptRules.java", ruleSource("KeptRules", "kept_rule"))
    }

    fun testRuleFileInContentRootThatIsNotSourceRootIsNotDiscovered() {
        myFixture.withContentRoot(module, "template-content", ContentRootKind.CONTENT) { root ->
            addOutsideRules(root)

            assertEquals(listOf("kept_rule"), discoveredRuleNames())
            assertEquals(1, metrics().ignoredOutsideSourceRootFiles)
            assertEquals(0, metrics().excludedCandidateFiles)
        }
    }

    fun testChangingSourceRootMarkingReflectsInDiscoveryWithoutEditingTheRuleFile() {
        myFixture.withContentRoot(module, "template-content", ContentRootKind.CONTENT) { root ->
            addOutsideRules(root)
            assertEquals(listOf("kept_rule"), discoveredRuleNames())
            assertEquals(1, metrics().ignoredOutsideSourceRootFiles)

            module.markContentRoot(root, ContentRootKind.PRODUCTION_SOURCE)
            assertEquals(listOf("kept_rule", "outside_rule"), discoveredRuleNames())
            assertEquals(0, metrics().ignoredOutsideSourceRootFiles)

            module.markContentRoot(root, ContentRootKind.CONTENT)
            assertEquals(listOf("kept_rule"), discoveredRuleNames())
            assertEquals(1, metrics().ignoredOutsideSourceRootFiles)
        }
    }

    fun testRuleFileInResourceRootIsNotDiscovered() {
        myFixture.withContentRoot(module, "template-resources", ContentRootKind.PRODUCTION_RESOURCE) { root ->
            addOutsideRules(root)

            assertEquals(listOf("kept_rule"), discoveredRuleNames())
            assertEquals(1, metrics().ignoredOutsideSourceRootFiles)
        }
    }

    fun testRuleFilesInProductionAndTestSourceRootsAreDiscovered() {
        myFixture.withContentRoot(module, "extra-main", ContentRootKind.PRODUCTION_SOURCE) { main ->
            myFixture.withContentRoot(module, "extra-test", ContentRootKind.TEST_SOURCE) { test ->
                VfsTestUtil.createFile(main, "com/example/MainRules.java", ruleSource("MainRules", "main_rule"))
                VfsTestUtil.createFile(test, "com/example/TestRules.java", ruleSource("TestRules", "test_rule"))

                assertEquals(listOf("kept_rule", "main_rule", "test_rule"), discoveredRuleNames())
                assertEquals(0, metrics().ignoredOutsideSourceRootFiles)
            }
        }
    }

    fun testPackageLookupsFollowSourceRootMarking() {
        myFixture.withContentRoot(module, "template-content", ContentRootKind.CONTENT) { root ->
            addOutsideRules(root)
            val service = project.service<ArchRuleProjectService>()
            val packageName = "com.example.controller"
            assertEquals(listOf("kept_rule"), service.discoveriesForPackage(packageName).map { it.ruleName })
            assertEquals(listOf("kept_rule"), service.rulesForPackage(packageName).map { it.ruleName })

            module.markContentRoot(root, ContentRootKind.PRODUCTION_SOURCE)
            assertEquals(
                listOf("kept_rule", "outside_rule"),
                service.discoveriesForPackage(packageName).map { it.ruleName }.sorted(),
            )
            assertEquals(
                listOf("kept_rule", "outside_rule"),
                service.rulesForPackage(packageName).map { it.ruleName }.sorted(),
            )

            module.markContentRoot(root, ContentRootKind.CONTENT)
            assertEquals(listOf("kept_rule"), service.discoveriesForPackage(packageName).map { it.ruleName })
            assertEquals(listOf("kept_rule"), service.rulesForPackage(packageName).map { it.ruleName })
        }
    }

    fun testOverviewShowsIgnoredCountOnlyWhileCandidatesAreIgnored() {
        val service = project.service<ArchRuleProjectService>()
        val prefix = ArchUnitLensBundle.message("overview.scan.outsideSourceRoot", "").substringBefore(':')
        val scanPrefix = ArchUnitLensBundle.message("overview.scan", "", "", "", "", "", "", "", "", "", "", "").substringBefore(':')
        fun render(showDiagnostics: Boolean = true): List<String> = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().map { RuleOverviewItem(it, "KeptRules.java") },
            metrics = service.scanMetrics(),
            filter = RuleOverviewFilter(showDiagnostics = showDiagnostics),
        ).lines()

        assertFalse(render().any { it.startsWith(prefix) })
        myFixture.withContentRoot(module, "template-content", ContentRootKind.CONTENT) { root ->
            addOutsideRules(root)
            val ignoredLine = ArchUnitLensBundle.message("overview.scan.outsideSourceRoot", 1)

            val output = render()
            assertEquals(1, output.count { it == ignoredLine })
            val scanLine = output.indexOfFirst { it.startsWith(scanPrefix) }
            assertEquals(scanLine + 1, output.indexOf(ignoredLine))
            assertFalse(render(showDiagnostics = false).any { it.startsWith(prefix) })

            module.markContentRoot(root, ContentRootKind.PRODUCTION_SOURCE)
            assertFalse(render().any { it.startsWith(prefix) })
        }
    }

    private fun addOutsideRules(root: VirtualFile) {
        VfsTestUtil.createFile(root, "com/example/OutsideRules.java", ruleSource("OutsideRules", "outside_rule"))
    }

    private fun discoveredRuleNames(): List<String> = project.service<ArchRuleProjectService>()
        .discoveries()
        .map { it.ruleName }
        .sorted()

    private fun metrics(): ArchRuleScanMetrics = project.service<ArchRuleProjectService>().scanMetrics()

    private fun ruleSource(
        className: String,
        ruleName: String,
    ): String =
        """
        package com.example;

        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

        @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class $className {
            @ArchTest
            static final ArchRule $ruleName = classes().that().resideInAPackage("..controller..")
                .should().haveSimpleNameEndingWith("Controller");
        }
        """.trimIndent()
}
