package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.openapi.roots.DependencyScope
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addArchUnitStubs
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withExternalSystem
import io.github.archunitlens.testing.withModuleDependency
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import java.nio.file.Path

/**
 * A constraint of a layer rule on who may access a layer is checked on the classes of the layer that the test imports
 * (#168). Where the project model does not tell whether the build of the test imports a class of another module, the verdict
 * is withheld; a class of the module of the test, and one that every build imports, warn in the same file.
 */
class LayerRuleModuleBoundaryInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = MultiModuleProjectDescriptor

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        project.addArchUnitStubs()
        listOf("library/Architectures.java", "core/importer/ImportOption.java").forEach { path ->
            project.addModuleFile(FixtureModule.ARCHUNIT, "com/tngtech/archunit/$path", Path.of("src/test/testData/archunitEntryPoints/$path").toFile().readText())
        }
        myFixture.enableInspections(ArchUnitLensInspection())
        listOf(FixtureModule.A to "InA", FixtureModule.B to "InB", FixtureModule.C to "InC").forEach { (module, name) ->
            project.addModuleFile(module, "com/example/data/$name.java", "package com.example.data; public class $name {}")
        }
    }

    override fun tearDown() {
        try {
            project.cleanMultiModuleFiles()
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    /** Maven and Gradle can put the classes of another module on the class path as a JAR, which `DoNotIncludeJars` leaves out. */
    fun testTargetThatMayComeFromAJarIsWithheld() {
        addTestClass("AllTest", "all_rule")
        addTestClass("NoJarsTest", "no_jars_rule", ", importOptions = com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeJars.class")
        openPage("InA", "InC")

        assertEquals(setOf("all_rule" to "InA", "all_rule" to "InC", "no_jars_rule" to "InA"), warnings())
        assertEquals(setOf("no_jars_rule" to "InC"), withheld(myFixture.file))
    }

    /**
     * The Gradle import gives `compileOnly`, which the test does not load, and `providedCompile` of a WAR, which it does, the
     * same scope. A dependency of a module that is not from Gradle is loaded.
     */
    fun testTargetOfAProvidedGradleDependencyIsWithheld() {
        addTestClass("AllTest", "all_rule")
        openPage("InB", "InC")

        project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.PROVIDED) {
            assertEquals(setOf("all_rule" to "InB", "all_rule" to "InC"), warnings())
            assertEquals(emptySet<Pair<String, String>>(), withheld(myFixture.file))
            project.withExternalSystem(FixtureModule.A, "GRADLE") {
                assertEquals(setOf("all_rule" to "InC"), warnings())
                assertEquals(setOf("all_rule" to "InB"), withheld(myFixture.file))
            }
        }
    }

    /**
     * A test class imports the classes of its own packages: of two that run one rule, the one that imports the origin does
     * not import the target, so ArchUnit checks the dependency in neither run. A third one imports both.
     */
    fun testTargetThatOnlyAnotherTestClassImportsIsNotChecked() {
        addRule("abstract class SplitRules", "split_rule")
        addRule("abstract class JoinedRules", "joined_rule")
        addSubclass("WebTest", "SplitRules", "com.example.web")
        addSubclass("DataTest", "SplitRules", "com.example.data")
        addSubclass("BothTest", "JoinedRules", "com.example")
        openPage("InA")

        assertEquals(setOf("joined_rule" to "InA"), warnings())
        assertEquals(emptySet<Pair<String, String>>(), withheld(myFixture.file))
    }

    /**
     * Two test classes that import all packages with different import options: the scope of the rule keeps neither option, and
     * the Rule Overview still lists the class that a test does not import. A test class without an option leaves none out.
     */
    fun testTheOverviewListsTheClassesThatImportOptionsLeaveOut() {
        val option = "importOptions = com.tngtech.archunit.core.importer.ImportOption"
        addRule("abstract class SplitRules", "split_rule")
        addRule("abstract class PlainRules", "plain_rule")
        addSubclass("NoJarsTest", "SplitRules", "", ", $option.DoNotIncludeJars.class")
        addSubclass("NoTestsTest", "SplitRules", "", ", $option.DoNotIncludeTests.class")
        addSubclass("PlainTest", "PlainRules", "")
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.id.name }
        val unimported = ArchUnitLensBundle.message("blindSpot.unimportedOrigin")
        fun isListed(rule: String): Boolean = unimported in
            ArchUnitLensRuleOverviewFormatter.render(listOf(RuleOverviewItem(discoveries.getValue(rule), "Rules.java")), ArchRuleScanMetrics())

        assertEquals(AnalyzeScope.Packages(listOf("")), discoveries.getValue("split_rule").liveRule?.analyzeScope)
        assertEquals(AnalyzeScope.Packages(listOf("")), discoveries.getValue("plain_rule").liveRule?.analyzeScope)
        assertTrue(isListed("split_rule"))
        assertFalse(isListed("plain_rule"))
    }

    private fun addSubclass(
        name: String,
        superclass: String,
        packageName: String,
        importOptions: String = "",
    ) {
        project.addModuleFile(
            FixtureModule.A,
            "com/example/arch/$name.java",
            "package com.example.arch; @com.tngtech.archunit.junit.AnalyzeClasses(packages = \"$packageName\"$importOptions) public class $name extends $superclass {}",
            test = true,
        )
    }

    private fun addTestClass(
        name: String,
        rule: String,
        importOptions: String = "",
    ) = addRule("@com.tngtech.archunit.junit.AnalyzeClasses(packages = \"com.example\"$importOptions) class $name", rule)

    /** Adds the class that [header] declares, with the rule [rule] about the layers Web and Data. */
    private fun addRule(
        header: String,
        rule: String,
    ) {
        project.addModuleFile(
            FixtureModule.A,
            "com/example/arch/${header.substringAfterLast(' ')}.java",
            """
            package com.example.arch;
            import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
            $header {
                @com.tngtech.archunit.junit.ArchTest
                static final com.tngtech.archunit.lang.ArchRule $rule = layeredArchitecture().consideringOnlyDependenciesInLayers()
                    .layer("Web").definedBy("..web..").layer("Data").definedBy("..data..")
                    .whereLayer("Data").mayNotBeAccessedByAnyLayer();
            }
            """.trimIndent(),
            test = true,
        )
    }

    /** Opens a class of module a in the layer Web that has a method for each of the classes [targets] of the layer Data. */
    private fun openPage(vararg targets: String) {
        val methods = targets.joinToString(" ") { "com.example.data.$it get$it();" }
        myFixture.configureFromExistingVirtualFile(
            project.addModuleFile(FixtureModule.A, "com/example/web/Page.java", "package com.example.web; public interface Page { $methods }"),
        )
    }

    private fun warnings(): Set<Pair<String, String>> = myFixture.checkedHighlighting().archUnitLensWarningsByRule()
        .mapTo(HashSet()) { (rule, info) -> rule to info.text.substringAfterLast('.') }
}
