package io.github.archunitlens.rules

import com.intellij.openapi.components.service
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.settings.DEFAULT_EXCLUDED_PATH_FRAGMENTS
import org.jetbrains.jps.model.java.JavaSourceRootType
import org.jetbrains.jps.model.java.JpsJavaExtensionService

class ScanExclusionsTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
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
        val generatedRoot = addSourceContentRoot("build/generated/sources/annotationProcessor/java/test", generated = true)
        try {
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
        } finally {
            PsiTestUtil.removeContentEntry(module, generatedRoot)
        }
    }

    fun testGeneratedSourceRootIsExcludedWithoutMatchingSettingEntry() {
        val generatedRoot = addSourceContentRoot("codegen/test", generated = true)
        try {
            addRules("codegen/test/com/example/CodegenRules.java", "CodegenRules", "codegen_rule")
            addRules("src/test/java/com/example/KeptRules.java", "KeptRules", "kept_rule")

            withExcludedDirectories("") {
                assertEquals(listOf("kept_rule"), discoveredRuleNames())
                assertExcludedCandidates(generatedSourceRoots = 1, excludedDirectories = 0)
            }
        } finally {
            PsiTestUtil.removeContentEntry(module, generatedRoot)
        }
    }

    fun testChangingGeneratedFlagOfSourceRootInvalidatesCachedDiscovery() {
        val root = addSourceContentRoot("codegen/test", generated = false)
        try {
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
        } finally {
            PsiTestUtil.removeContentEntry(module, root)
        }
    }

    fun testSettingExcludesNestedContentRootBelowGeneratedDirectoryInsideProject() {
        val nestedRoot = addSourceContentRoot("modules/generated/app", generated = false)
        try {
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
        } finally {
            PsiTestUtil.removeContentEntry(module, nestedRoot)
        }
    }

    fun testSettingIgnoresGeneratedDirectoryAboveContentRootOutsideProject() {
        val fileSystemRoot = requireNotNull(myFixture.tempDirFixture.getFile("")?.parent) { "Expected temp file system root" }
        val outsideCheckout = VfsTestUtil.createDir(fileSystemRoot, "scan-exclusions-outside")
        val outsideRoot = VfsTestUtil.createDir(outsideCheckout, "generated/app")
        ModuleRootModificationUtil.updateModel(module) { model ->
            model.addContentEntry(outsideRoot).addSourceFolder(outsideRoot, true)
        }
        try {
            IndexingTestUtil.waitUntilIndexesAreReady(project)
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
        } finally {
            PsiTestUtil.removeContentEntry(module, outsideRoot)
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

    private fun addSourceContentRoot(
        relativePath: String,
        generated: Boolean,
    ): VirtualFile {
        val root = myFixture.tempDirFixture.findOrCreateDir(relativePath)
        ModuleRootModificationUtil.updateModel(module) { model ->
            model.addContentEntry(root).addSourceFolder(root, JavaSourceRootType.TEST_SOURCE, testSourceRootProperties(generated))
        }
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        return root
    }

    /** Re-adds the source folder in one model update, as the IDE's "Mark Directory as" actions do. */
    private fun setGenerated(
        root: VirtualFile,
        generated: Boolean,
    ) {
        ModuleRootModificationUtil.updateModel(module) { model ->
            val entry = model.contentEntries.single { it.file == root }
            entry.sourceFolders.filter { it.file == root }.forEach(entry::removeSourceFolder)
            entry.addSourceFolder(root, JavaSourceRootType.TEST_SOURCE, testSourceRootProperties(generated))
        }
        IndexingTestUtil.waitUntilIndexesAreReady(project)
    }

    private fun testSourceRootProperties(generated: Boolean) = JpsJavaExtensionService.getInstance().createSourceRootProperties("", generated)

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
        assertEquals(ArchRuleIndexingStatus.SMART, metrics.indexingStatus)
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
