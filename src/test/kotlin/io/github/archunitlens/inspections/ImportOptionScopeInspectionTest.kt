package io.github.archunitlens.inspections

import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.BuiltInImportOption
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitImportOptionDeclaration
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.markSourceFolder
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withSourceFolders
import io.github.archunitlens.ui.label
import java.nio.file.Path

/**
 * `@AnalyzeClasses(importOptions = ...)` with ArchUnit's built-in options, in a build project laid out as Maven and
 * Gradle do: `src/main/java`, `src/test/java`, `src/integrationTest/java`, and `src/testFixtures/java`. The test classes
 * live in `src/test/java`. `all_rule` runs without options on the same package, so every no-warning assertion has a
 * warning on the same file next to it.
 */
class ImportOptionScopeInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitImportOptionDeclaration()
        STUBS.forEach { (path, file) -> myFixture.addFileToProject(path, Path.of("src/test/testData/executionScope/stubs/$file").toFile().readText()) }
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testDoNotIncludeTestsWarnsInTheProductionRootAndNotInTheTestRoot() {
        withBuildProject { project ->
            project.testClass("AllTest", "all_rule")
            project.testClass("NoTestsTest", "no_tests_rule", "ImportOption.DoNotIncludeTests.class")
            val inMain = project.target(MAIN, "InMain")
            val inTest = project.target(TEST, "InTest")

            assertEquals(setOf("all_rule", "no_tests_rule"), warnedRules(inMain))
            assertEquals(setOf("all_rule"), warnedRules(inTest))
        }
    }

    fun testOnlyIncludeTestsWarnsInTheTestRootAndNotInTheProductionRoot() {
        withBuildProject { project ->
            project.testClass("AllTest", "all_rule")
            project.testClass("OnlyTestsTest", "only_tests_rule", "ImportOption.OnlyIncludeTests.class")
            val inMain = project.target(MAIN, "InMain")
            val inTest = project.target(TEST, "InTest")

            assertEquals(setOf("all_rule"), warnedRules(inMain))
            assertEquals(setOf("all_rule", "only_tests_rule"), warnedRules(inTest))
        }
    }

    /**
     * ArchUnit 1.4.1 does not count `build/classes/java/integrationTest` as a test location, ArchUnit 1.5.0 does, and
     * IntelliJ IDEA's own build writes a test root to `out/test`: neither option proves anything there.
     */
    fun testNonStandardTestSourceSetGetsNoWarningUnderEitherTestOption() {
        withBuildProject { project ->
            project.testClass("AllTest", "all_rule")
            project.testClass("NoTestsTest", "no_tests_rule", "ImportOption.DoNotIncludeTests.class")
            project.testClass("OnlyTestsTest", "only_tests_rule", "ImportOption.OnlyIncludeTests.class")
            val inIntegrationTest = project.target(INTEGRATION_TEST, "InIntegrationTest")

            assertEquals(setOf("all_rule"), warnedRules(inIntegrationTest))
        }
    }

    fun testDoNotIncludeGradleTestFixturesLeavesOutTheTestFixturesSourceSet() {
        withBuildProject { project ->
            project.testClass("AllTest", "all_rule")
            project.testClass("NoFixturesTest", "no_fixtures_rule", "ImportOption.DoNotIncludeGradleTestFixtures.class")
            val inMain = project.target(MAIN, "InMain")
            val inFixtures = project.target(TEST_FIXTURES, "InFixtures")

            assertEquals(setOf("all_rule", "no_fixtures_rule"), warnedRules(inMain))
            assertEquals(setOf("all_rule"), warnedRules(inFixtures))
        }
    }

    fun testDoNotIncludePackageInfosLeavesOutPackageInfoOnly() {
        withBuildProject { project ->
            myFixture.addFileToProject("com/example/marker/Marker.java", "package com.example.marker; public @interface Marker {}")
            project.testClass("AllTest", "all_rule", condition = "notBeInterfaces")
            project.testClass("NoPackageInfoTest", "no_package_info_rule", "ImportOption.DoNotIncludePackageInfos.class", condition = "notBeInterfaces")
            val packageInfo = project.file(MAIN, "com/example/target/package-info.java", "@com.example.marker.Marker\npackage com.example.target;\n")
            val inMain = project.target(MAIN, "InMain", kind = "interface")

            assertEquals(setOf("all_rule"), warnedRules(packageInfo))
            assertEquals(setOf("all_rule", "no_package_info_rule"), warnedRules(inMain))
        }
    }

    /** `DoNotIncludeJars` proves only the output directories of the test class's own build project. */
    fun testCombinedOptionsWarnOnlyWhereEveryOptionIncludesTheFile() {
        withBuildProject { project ->
            project.testClass("AllTest", "all_rule")
            project.testClass(
                "CombinedTest",
                "combined_rule",
                "{ImportOption.DoNotIncludeTests.class, ImportOption.DoNotIncludeJars.class, ImportOption.DoNotIncludeArchives.class}",
            )
            val inMain = project.target(MAIN, "InMain")
            val inTest = project.target(TEST, "InTest")

            assertEquals(setOf("all_rule", "combined_rule"), warnedRules(inMain))
            assertEquals(setOf("all_rule"), warnedRules(inTest))
        }
    }

    fun testUserDefinedImportOptionKeepsTheRuleMetadataOnly() {
        withBuildProject { project ->
            project.file(
                TEST,
                "com/example/arch/OwnOption.java",
                "package com.example.arch; import com.tngtech.archunit.core.importer.ImportOption; public class OwnOption implements ImportOption {}",
            )
            project.testClass("AllTest", "all_rule")
            project.testClass("OwnOptionTest", "own_option_rule", "{ImportOption.DoNotIncludeTests.class, OwnOption.class}")
            val inMain = project.target(MAIN, "InMain")

            assertEquals(setOf("all_rule"), warnedRules(inMain))
            val discovery = project.discoveries().single { it.ruleName == "own_option_rule" }
            assertNull(discovery.liveRule)
            assertEquals(AnalyzeScope.Unknown, discovery.descriptor.scope)
        }
    }

    /**
     * A rule that two test classes run, one with `DoNotIncludeTests` on `com.example.target.a` and one without options
     * on `com.example.target.b`: each path keeps its own options, so the test root of package `a` gets no warning while
     * that of package `b` does.
     */
    fun testEachTestClassAppliesItsOwnImportOptionsToARuleTheyShare() {
        withBuildProject { project ->
            project.file(
                TEST,
                "com/example/arch/SharedRules.java",
                """
                    package com.example.arch;

                    import com.tngtech.archunit.junit.ArchTest;
                    import com.tngtech.archunit.lang.ArchRule;

                    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                    public abstract class SharedRules {
                        @ArchTest
                        static final ArchRule shared_rule = classes().should().beInterfaces();
                    }
                """.trimIndent(),
            )
            project.testClass("NoTestsATest", rule = null, importOptions = "ImportOption.DoNotIncludeTests.class", packageName = "com.example.target.a", superclass = "SharedRules")
            project.testClass("PlainBTest", rule = null, packageName = "com.example.target.b", superclass = "SharedRules")
            val mainA = project.target(MAIN, "InMainA", "com.example.target.a")
            val testA = project.target(TEST, "InTestA", "com.example.target.a")
            val testB = project.target(TEST, "InTestB", "com.example.target.b")

            assertEquals(setOf("shared_rule"), warnedRules(mainA))
            assertEquals(emptySet<String>(), warnedRules(testA))
            assertEquals(setOf("shared_rule"), warnedRules(testB))

            val shared = project.discoveries().single { it.ruleName == "shared_rule" }
            assertNotNull(shared.liveRule)
            // The options differ by path, so the rule's own scope lists the packages only.
            val union = shared.descriptor.scope as AnalyzeScope.Packages
            assertEquals(listOf("com.example.target.a", "com.example.target.b"), union.packageNames.sorted())
            assertEquals(emptySet<BuiltInImportOption>(), union.importOptions)
            val pathScopes = shared.executionPaths.associate { it.runnableClass to it.scope }
            assertEquals(
                AnalyzeScope.Packages(listOf("com.example.target.a"), setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS)),
                pathScopes["com.example.arch.NoTestsATest"],
            )
            assertEquals(AnalyzeScope.Packages(listOf("com.example.target.b")), pathScopes["com.example.arch.PlainBTest"])
        }
    }

    fun testRuleOverviewShowsTheAppliedImportOptions() {
        withBuildProject { project ->
            project.testClass(
                "CombinedTest",
                "combined_rule",
                "{ImportOption.DoNotIncludePackageInfos.class, ImportOption.DoNotIncludeTests.class}",
            )
            val discovery = project.discoveries().single { it.ruleName == "combined_rule" }

            val expected = ArchUnitLensBundle.message(
                "overview.scope.packagesWithImportOptions",
                "com.example.target",
                "DoNotIncludeTests,DoNotIncludePackageInfos",
            )
            assertEquals(expected, discovery.descriptor.scope.label())
            assertTrue(discovery.executionPaths.single().label(), discovery.executionPaths.single().label().contains(expected))
            assertEquals(
                ArchUnitLensBundle.message("overview.scope.packages", "com.example.target"),
                AnalyzeScope.Packages(listOf("com.example.target")).label(),
            )
        }
    }

    /**
     * Changing the option of a test class, or the option class it names, changes the warnings of an open file without
     * an edit of that file: the cached rule and execution graph are not reused with the old options.
     */
    fun testChangedImportOptionChangesTheWarningsOfAnOpenFile() {
        withBuildProject { project ->
            project.testClass("AllTest", "all_rule")
            val testClass = project.testClass("SwitchTest", "switch_rule", "ImportOption.DoNotIncludeTests.class")
            val inMain = project.target(MAIN, "InMain")
            val inTest = project.target(TEST, "InTest")
            assertEquals(setOf("all_rule", "switch_rule"), warnedRules(inMain))
            assertEquals(setOf("all_rule"), warnedRules(inTest))

            replaceText(testClass, "DoNotIncludeTests", "OnlyIncludeTests")
            assertEquals(setOf("all_rule"), warnedRules(inMain))
            assertEquals(setOf("all_rule", "switch_rule"), warnedRules(inTest))

            // The class literal no longer resolves to a built-in option, so the rule becomes metadata-only.
            val importOption = checkNotNull(myFixture.findFileInTempDir("com/tngtech/archunit/core/importer/ImportOption.java"))
            replaceText(importOption, "class OnlyIncludeTests ", "class OnlyIncludeTestsRenamed ")
            assertEquals(setOf("all_rule"), warnedRules(inTest))

            replaceText(importOption, "class OnlyIncludeTestsRenamed ", "class OnlyIncludeTests ")
            assertEquals(setOf("all_rule", "switch_rule"), warnedRules(inTest))
        }
    }

    /**
     * Marking `src/main/java` as a test root puts its classes in `out/test` for IntelliJ IDEA's build, which
     * `DoNotIncludeTests` leaves out, and marking it back restores the warning: neither the file's layout nor the scan
     * snapshot that holds the test classes' layouts is reused after the project roots change.
     */
    fun testRemarkedSourceRootChangesTheWarningsOfAnOpenFile() {
        withBuildProject { project ->
            project.testClass("AllTest", "all_rule")
            project.testClass("NoTestsTest", "no_tests_rule", "ImportOption.DoNotIncludeTests.class")
            val inMain = project.target(MAIN, "InMain")
            val mainRoot = checkNotNull(inMain.parent?.parent?.parent?.parent)
            assertEquals("java", mainRoot.name)
            assertEquals(setOf("all_rule", "no_tests_rule"), warnedRules(inMain))

            module.markSourceFolder(mainRoot, ContentRootKind.TEST_SOURCE)
            assertEquals(setOf("all_rule"), warnedRules(inMain))

            module.markSourceFolder(mainRoot, ContentRootKind.PRODUCTION_SOURCE)
            assertEquals(setOf("all_rule", "no_tests_rule"), warnedRules(inMain))
        }
    }

    private fun replaceText(
        file: VirtualFile,
        old: String,
        new: String,
    ) {
        WriteAction.run<RuntimeException> {
            val text = VfsUtil.loadText(file)
            check(old in text) { "$old is not in ${file.path}" }
            VfsUtil.saveText(file, text.replace(old, new))
        }
        PsiDocumentManager.getInstance(myFixture.project).commitAllDocuments()
    }

    private fun withBuildProject(action: (BuildProject) -> Unit) {
        myFixture.withSourceFolders(
            module,
            "import-options-app",
            mapOf(
                MAIN to ContentRootKind.PRODUCTION_SOURCE,
                TEST to ContentRootKind.TEST_SOURCE,
                INTEGRATION_TEST to ContentRootKind.TEST_SOURCE,
                TEST_FIXTURES to ContentRootKind.PRODUCTION_SOURCE,
            ),
        ) { root -> action(BuildProject(root)) }
    }

    private inner class BuildProject(private val root: VirtualFile) {
        fun file(
            sourceFolder: String,
            relativePath: String,
            text: String,
        ): VirtualFile = VfsTestUtil.createFile(checkNotNull(root.findFileByRelativePath(sourceFolder)), relativePath, text)

        fun target(
            sourceFolder: String,
            simpleName: String,
            packageName: String = "com.example.target",
            kind: String = "class",
        ): VirtualFile = file(sourceFolder, "${packageName.replace('.', '/')}/$simpleName.java", "package $packageName; public $kind $simpleName {}")

        /** A test class in `src/test/java` that runs [rule], `classes().should().<condition>()`, with [importOptions] when given. */
        fun testClass(
            simpleName: String,
            rule: String?,
            importOptions: String? = null,
            packageName: String = "com.example.target",
            condition: String = "beInterfaces",
            superclass: String? = null,
        ): VirtualFile {
            val options = importOptions?.let { ", importOptions = $it" }.orEmpty()
            val body = rule?.let { "@ArchTest\n    static final ArchRule $it = classes().should().$condition();" }.orEmpty()
            return file(
                TEST,
                "com/example/arch/$simpleName.java",
                """
                    package com.example.arch;

                    import com.tngtech.archunit.core.importer.ImportOption;
                    import com.tngtech.archunit.junit.AnalyzeClasses;
                    import com.tngtech.archunit.junit.ArchTest;
                    import com.tngtech.archunit.lang.ArchRule;

                    import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                    @AnalyzeClasses(packages = "$packageName"$options)
                    public class $simpleName${superclass?.let { " extends $it" }.orEmpty()} {
                        $body
                    }
                """.trimIndent(),
            )
        }

        fun discoveries() = myFixture.project.service<ArchRuleProjectService>().discoveries()
    }

    private fun warnedRules(file: VirtualFile): Set<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting().archUnitLensWarningsByRule().map { it.first }.toSet()
    }

    private companion object {
        const val MAIN = "src/main/java"
        const val TEST = "src/test/java"
        const val INTEGRATION_TEST = "src/integrationTest/java"
        const val TEST_FIXTURES = "src/testFixtures/java"

        val STUBS = listOf(
            "com/tngtech/archunit/junit/AnalyzeClasses.java" to "AnalyzeClasses.java",
            "com/tngtech/archunit/junit/ArchTest.java" to "ArchTest.java",
            "java/lang/annotation/Retention.java" to "Retention.java",
            "java/lang/annotation/RetentionPolicy.java" to "RetentionPolicy.java",
        )
    }
}
