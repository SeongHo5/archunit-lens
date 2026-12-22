package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.openapi.roots.ModifiableRootModel
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.settings.ArchUnitLensProjectSettings
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.DEFAULT_EXCLUDED_PATH_FRAGMENTS
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import org.jetbrains.jps.model.java.JavaSourceRootType
import org.jetbrains.jps.model.java.JpsJavaExtensionService

class ScanExclusionsTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
    }

    fun testSingleSegmentMatchesWholeDirectoryNamesOnly() {
        val exclusions = ScanExclusions.parse(DEFAULT_EXCLUDED_PATH_FRAGMENTS)

        assertTrue(exclusions.excludes(listOf("build", "generated", "com")))
        assertTrue(exclusions.excludes(listOf("src", "generated")))
        assertFalse(exclusions.excludes(listOf("com", "example", "regenerated")))
        assertFalse(exclusions.excludes(listOf("generated-sources-demo", "src")))
        assertFalse(exclusions.excludes(listOf("mygenerated")))
        assertFalse(exclusions.excludes(emptyList()))
    }

    fun testMultiSegmentEntryMatchesConsecutiveDirectories() {
        val exclusions = ScanExclusions.parse(" build/generated , ")

        assertTrue(exclusions.excludes(listOf("module", "build", "generated", "x")))
        assertFalse(exclusions.excludes(listOf("build", "x", "generated")))
        assertFalse(exclusions.excludes(listOf("generated")))
    }

    fun testDefaultSettingKeepsPartialSegmentMatchesAndExcludesWholeGeneratedDirectories() {
        addRules("src/test/java/com/example/regenerated/KeptRules.java", "KeptRules", "kept_rule")
        addRules("src/test/java/build/generated/BuildRules.java", "BuildRules", "build_generated_rule")
        addRules("src/test/java/com/example/generated/PackageRules.java", "PackageRules", "package_generated_rule")

        withExcludedDirectories(DEFAULT_EXCLUDED_PATH_FRAGMENTS) {
            assertEquals(listOf("kept_rule"), discoveredRuleNames())
            assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 2)
        }
    }

    /**
     * Gradle imports source roots below the build directory as content roots of their own, so only the directories
     * between the project directory and that root reveal `build/generated`.
     */
    fun testDefaultSettingExcludesGeneratedTestSourceRootRegisteredAsSeparateContentRoot() {
        withSourceContentRoot("build/generated/sources/annotationProcessor/java/test", generated = true) {
            addRules(
                "build/generated/sources/annotationProcessor/java/test/com/example/GeneratedRules.java",
                "GeneratedRules",
                "generated_rule",
            )
            addRules("src/test/java/com/example/KeptRules.java", "KeptRules", "kept_rule")

            withExcludedDirectories(DEFAULT_EXCLUDED_PATH_FRAGMENTS) {
                assertEquals(listOf("kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 1, excludedDirectories = 0)
            }
        }
    }

    /**
     * Gradle excludes the build directory from the project's content root and registers a source directory below it as
     * a content root of its own, so `build/generated` is only visible when the walk to the topmost content root passes
     * through the excluded directory.
     */
    fun testDefaultSettingExcludesNonGeneratedSourceRootBelowExcludedBuildDirectory() {
        val projectRoot = requireNotNull(myFixture.tempDirFixture.getFile("")) { "Expected fixture content root" }
        val buildDirectory = myFixture.tempDirFixture.findOrCreateDir("build")
        val openApiRoot = myFixture.tempDirFixture.findOrCreateDir("build/generated/openapi/src/main/java")
        withModuleRoots(
            change = { model ->
                model.contentEntries.single { it.file == projectRoot }.addExcludeFolder(buildDirectory)
                model.addContentEntry(openApiRoot).addSourceFolder(openApiRoot, JavaSourceRootType.SOURCE, sourceRootProperties(false))
            },
            revert = { model ->
                model.removeContentEntries(openApiRoot)
                val projectEntry = model.contentEntries.single { it.file == projectRoot }
                projectEntry.excludeFolders.filter { it.file == buildDirectory }.forEach(projectEntry::removeExcludeFolder)
            },
        ) {
            addRules("build/generated/openapi/src/main/java/com/example/OpenApiRules.java", "OpenApiRules", "openapi_rule")
            addRules("src/test/java/com/example/KeptRules.java", "KeptRules", "kept_rule")

            withExcludedDirectories(DEFAULT_EXCLUDED_PATH_FRAGMENTS) {
                assertEquals(listOf("kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 1)
            }
            withExcludedDirectories("") {
                assertEquals(listOf("kept_rule", "openapi_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)
            }
        }
    }

    fun testGeneratedSourceRootIsExcludedWithoutMatchingSettingEntry() {
        withSourceContentRoot("codegen/test", generated = true) {
            addRules("codegen/test/com/example/CodegenRules.java", "CodegenRules", "codegen_rule")
            addRules("src/test/java/com/example/KeptRules.java", "KeptRules", "kept_rule")

            withExcludedDirectories("") {
                assertEquals(listOf("kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 1, excludedDirectories = 0)
            }
        }
    }

    fun testChangingGeneratedFlagOfSourceRootInvalidatesCachedDiscovery() {
        withSourceContentRoot("codegen/test", generated = false) { root ->
            addRules("codegen/test/com/example/CodegenRules.java", "CodegenRules", "codegen_rule")
            addRules("src/test/java/com/example/KeptRules.java", "KeptRules", "kept_rule")

            withExcludedDirectories("") {
                assertEquals(listOf("codegen_rule", "kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)
                setGenerated(root, generated = true)
                assertEquals(listOf("kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 1, excludedDirectories = 0)
                setGenerated(root, generated = false)
                assertEquals(listOf("codegen_rule", "kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)
            }
        }
    }

    fun testSettingExcludesNestedContentRootBelowGeneratedDirectoryInsideProject() {
        withSourceContentRoot("modules/generated/app", generated = false) {
            addRules("modules/generated/app/com/example/NestedRules.java", "NestedRules", "nested_rule")
            addRules("src/test/java/com/example/KeptRules.java", "KeptRules", "kept_rule")

            withExcludedDirectories(DEFAULT_EXCLUDED_PATH_FRAGMENTS) {
                assertEquals(listOf("kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 1)
            }
            withExcludedDirectories("") {
                assertEquals(listOf("kept_rule", "nested_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)
            }
        }
    }

    fun testSettingIgnoresGeneratedDirectoryAboveContentRootOutsideProject() {
        val fileSystemRoot = requireNotNull(myFixture.tempDirFixture.getFile("")?.parent) { "Expected temp file system root" }
        val outsideCheckout = VfsTestUtil.createDir(fileSystemRoot, "scan-exclusions-outside")
        try {
            val outsideRoot = VfsTestUtil.createDir(outsideCheckout, "generated/app")
            withModuleRoots(
                change = { model -> model.addContentEntry(outsideRoot).addSourceFolder(outsideRoot, true) },
                revert = { model -> model.removeContentEntries(outsideRoot) },
            ) {
                VfsTestUtil.createFile(outsideRoot, "com/example/OutsideRules.java", ruleSource("OutsideRules", "outside_rule"))
                VfsTestUtil.createFile(
                    outsideRoot,
                    "com/generated/OutsideGeneratedRules.java",
                    ruleSource("OutsideGeneratedRules", "outside_generated_rule"),
                )

                withExcludedDirectories(DEFAULT_EXCLUDED_PATH_FRAGMENTS) {
                    assertEquals(listOf("outside_rule"), discoveredRuleNames())
                    assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 1)
                }
            }
        } finally {
            VfsTestUtil.deleteFile(outsideCheckout)
        }
    }

    fun testChangingSettingInvalidatesCachedDiscovery() {
        addRules("src/test/java/com/example/regenerated/Rules.java", "Rules", "regenerated_rule")
        withExcludedDirectories(DEFAULT_EXCLUDED_PATH_FRAGMENTS) {
            val service = project.service<ArchRuleProjectService>()
            val state = service<ArchUnitLensSettings>().state
            assertEquals(1, service.discoveries().size)
            assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)
            state.excludedPathFragments = "regenerated"
            assertTrue(service.discoveries().isEmpty())
            assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 1)
            state.excludedPathFragments = "generated"
            assertEquals(1, service.discoveries().size)
            assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)
        }
    }

    fun testChangingProjectSettingInvalidatesCachedDiscovery() {
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
        addRules("src/test/java/com/example/regenerated/Rules.java", "Rules", "regenerated_rule")
        val service = project.service<ArchRuleProjectService>()
        val projectSettings = project.service<ArchUnitLensProjectSettings>()
        assertEquals(1, service.discoveries().size)

        projectSettings.update { it.excludedPathFragments = "regenerated" }
        assertEquals("Project exclusions are not used yet", 1, service.discoveries().size)
        assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)

        projectSettings.update { it.useProjectSettings = true }
        assertTrue(service.discoveries().isEmpty())
        assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 1)

        projectSettings.update { it.excludedPathFragments = "generated" }
        assertEquals(1, service.discoveries().size)
        assertExcludedCandidates(generatedSourceRoots = 0, excludedDirectories = 0)

        // The application exclusions no longer reach a project that uses its own.
        withExcludedDirectories("regenerated") {
            assertEquals(1, service.discoveries().size)
        }
    }

    /** Registers [relativePath] as a test source root that is also a content root of its own, as build-tool imports do. */
    private fun withSourceContentRoot(
        relativePath: String,
        generated: Boolean,
        action: (VirtualFile) -> Unit,
    ) {
        val root = myFixture.tempDirFixture.findOrCreateDir(relativePath)
        withModuleRoots(
            change = { model ->
                model.addContentEntry(root).addSourceFolder(root, JavaSourceRootType.TEST_SOURCE, sourceRootProperties(generated))
            },
            revert = { model -> model.removeContentEntries(root) },
        ) {
            action(root)
        }
    }

    /**
     * Applies [change] to the module roots, runs [action], and always applies [revert]. The revert is guarded from right
     * after the change, so a failure while indexing or asserting cannot leak roots into later tests of the shared light
     * project.
     */
    private fun withModuleRoots(
        change: (ModifiableRootModel) -> Unit,
        revert: (ModifiableRootModel) -> Unit,
        action: () -> Unit,
    ) {
        ModuleRootModificationUtil.updateModel(module) { change(it) }
        try {
            IndexingTestUtil.waitUntilIndexesAreReady(project)
            action()
        } finally {
            ModuleRootModificationUtil.updateModel(module) { revert(it) }
        }
    }

    private fun ModifiableRootModel.removeContentEntries(root: VirtualFile) {
        contentEntries.filter { it.file == root }.forEach { removeContentEntry(it) }
    }

    /** Re-adds the source folder in one model update, as the IDE's "Mark Directory as" actions do. */
    private fun setGenerated(
        root: VirtualFile,
        generated: Boolean,
    ) {
        ModuleRootModificationUtil.updateModel(module) { model ->
            val entry = model.contentEntries.single { it.file == root }
            entry.sourceFolders.filter { it.file == root }.forEach(entry::removeSourceFolder)
            entry.addSourceFolder(root, JavaSourceRootType.TEST_SOURCE, sourceRootProperties(generated))
        }
        IndexingTestUtil.waitUntilIndexesAreReady(project)
    }

    private fun sourceRootProperties(generated: Boolean) = JpsJavaExtensionService.getInstance().createSourceRootProperties("", generated)

    private fun withExcludedDirectories(
        value: String,
        action: () -> Unit,
    ) {
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        state.excludedPathFragments = value
        try {
            action()
        } finally {
            state.excludedPathFragments = original
        }
    }

    private fun discoveredRuleNames(): List<String> = project.service<ArchRuleProjectService>()
        .discoveries()
        .map { it.ruleName }
        .sorted()

    private fun assertExcludedCandidates(
        generatedSourceRoots: Int,
        excludedDirectories: Int,
    ) {
        val metrics = project.service<ArchRuleProjectService>().scanMetrics()
        assertEquals(generatedSourceRoots, metrics.excludedGeneratedSourceFiles)
        assertEquals(excludedDirectories, metrics.excludedDirectoryFiles)
        assertEquals(generatedSourceRoots + excludedDirectories, metrics.excludedCandidateFiles)
    }

    private fun addRules(
        path: String,
        className: String,
        ruleName: String,
    ) {
        myFixture.addFileToProject(path, ruleSource(className, ruleName))
    }

    private fun ruleSource(
        className: String,
        ruleName: String,
    ): String =
        """
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;
        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

        class $className {
            @ArchTest
            static final ArchRule $ruleName = classes().that().resideInAPackage("..controller..")
                .should().haveSimpleNameEndingWith("Controller");
        }
        """.trimIndent()
}
