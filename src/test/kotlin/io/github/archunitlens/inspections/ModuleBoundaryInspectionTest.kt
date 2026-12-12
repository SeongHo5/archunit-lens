package io.github.archunitlens.inspections

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.components.service
import com.intellij.openapi.roots.DependencyScope
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ExecutionPath
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withModuleDependency
import io.github.archunitlens.ui.hasSeveralModules
import io.github.archunitlens.ui.label
import org.jetbrains.jps.model.java.JavaSourceRootType
import java.nio.file.Path

/**
 * Rules in a project of several modules whose classes share a root package. ArchUnit imports only the classes on the
 * test runtime classpath of the module the test class runs in. Every no-warning assertion has a warning on a class of
 * the same package on the classpath in the same fixture.
 */
class ModuleBoundaryInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = MultiModuleProjectDescriptor

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        ARCHUNIT_STUBS.forEach { (path, source) -> project.addModuleFile(FixtureModule.ARCHUNIT, path, Path.of(source).toFile().readText()) }
        myFixture.enableInspections(ArchUnitLensInspection())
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

    /**
     * Module a depends on c and not on b, so the test class of a imports `com.example.target.InA` and `InC` but never
     * `InB`, although all three are in the package scope.
     */
    fun testRuleOfModuleAWarnsOnlyOnTheTestRuntimeClasspathOfModuleA() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))

        assertEquals(listOf(RULE), warnedRules(inA))
        assertEquals(listOf(RULE), warnedRules(inC))
        assertEquals(emptyList<String>(), warnedRules(inB))
    }

    fun testRuleOfATestSourceSetModuleWarnsInTheMainSourceSetModule() {
        project.addModuleFile(FixtureModule.APP_TEST, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inMain = project.addModuleFile(FixtureModule.APP_MAIN, "com/example/target/InMain.java", target("InMain"))
        val outside = project.addModuleFile(FixtureModule.APP_MAIN, "com/example/other/Outside.java", target("Outside", "com.example.other"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))

        assertEquals(listOf(RULE), warnedRules(inMain))
        assertEquals(emptyList<String>(), warnedRules(outside))
        assertEquals(emptyList<String>(), warnedRules(inB))
    }

    /** A dependency added or removed while the project is open changes the warnings without an edit of any file. */
    fun testAddingAndRemovingADependencyChangesTheWarningsOfAnOpenFile() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        assertEquals(emptyList<String>(), warnedRules(inB))

        project.withModuleDependency(FixtureModule.A, FixtureModule.B) {
            assertEquals(listOf(RULE), warnedRules(inB))
        }
        assertEquals(emptyList<String>(), warnedRules(inB))
    }

    /**
     * A source root that moves from module b to module c, which a depends on, changes the warnings of its open file
     * without an edit. In this IDE-built fixture a test root of c is on the classpath of a too, as the default order
     * enumeration includes the tests of module dependencies, so marking a root as test does not change it here; Gradle
     * and Maven imports leave the tests of dependencies out through their own handlers.
     */
    fun testSourceRootMovedToAnotherModuleChangesTheWarningsOfAnOpenFile() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))
        val extraRoot = WriteAction.compute<VirtualFile, RuntimeException> {
            FixtureModule.B.root(project, test = false).parent.createChildDirectory(this, "extra_src")
        }
        try {
            moveSourceRoot(extraRoot, from = null, to = FixtureModule.B)
            val moved = VfsTestUtil.createFile(extraRoot, "com/example/target/Moved.java", target("Moved"))
            assertEquals(listOf(RULE), warnedRules(inC))
            assertEquals(emptyList<String>(), warnedRules(moved))

            moveSourceRoot(extraRoot, from = FixtureModule.B, to = FixtureModule.C)
            assertEquals(listOf(RULE), warnedRules(moved))
            moveSourceRoot(extraRoot, from = FixtureModule.C, to = FixtureModule.B)
            assertEquals(emptyList<String>(), warnedRules(moved))
        } finally {
            moveSourceRoot(extraRoot, from = FixtureModule.B, to = null)
            WriteAction.run<RuntimeException> { extraRoot.delete(this) }
        }
    }

    /**
     * The test JVM loads runtime-only dependencies and the dependencies of dependencies, exported or not, so both are
     * on the classpath; a compile classpath would leave them out.
     */
    fun testRuntimeAndTransitiveDependenciesAreOnTheClasspath() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))

        project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.RUNTIME) {
            assertEquals(listOf(RULE), warnedRules(inB))
        }
        project.withModuleDependency(FixtureModule.C, FixtureModule.B) {
            assertEquals(listOf(RULE), warnedRules(inB))
        }
        assertEquals(emptyList<String>(), warnedRules(inB))
    }

    /**
     * `areAssignableFrom(Sub)` selects `Base` only when ArchUnit imports `Sub` in the same run. Two test classes run the
     * shared rule, one with the package of `Base` and one with the package of `Sub`, so no run imports both.
     */
    fun testAssignableFromNeedsOnePathThatImportsBothClasses() {
        project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/rules/SharedRules.java", SHARED_RULES)
        val base = project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/base/Base.java", "package com.example.base; public class Base {}")
        project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/sub/Sub.java", "package com.example.sub; public class Sub extends com.example.base.Base {}")
        project.addModuleFile(FixtureModule.A, "com/example/arch/SubTest.java", sharedRulesRunner("SubTest", "\"com.example.sub\""), test = true)
        val baseRunner = project.addModuleFile(
            FixtureModule.APP_TEST,
            "com/example/arch/BaseTest.java",
            sharedRulesRunner("BaseTest", "\"com.example.base\""),
            test = true,
        )

        assertEquals(emptyList<String>(), warnedRules(base))

        WriteAction.run<RuntimeException> {
            VfsUtil.saveText(baseRunner, sharedRulesRunner("BaseTest", "{\"com.example.base\", \"com.example.sub\"}"))
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        assertEquals(listOf(SHARED_RULE), warnedRules(base))
    }

    /**
     * Two modules each declare `com.example.arch.ArchitectureTest.dup_rule`; a class on both classpaths violates both.
     * The warning names each with its module, so its two "Go to ArchUnit rule" fixes stay two entries.
     */
    fun testRulesOfEqualIdsInTwoModulesAreToldApartByModule() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.shared", "dup_rule"), test = true)
        project.addModuleFile(FixtureModule.APP_TEST, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.shared", "dup_rule"), test = true)
        val shared = project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/shared/Shared.java", target("Shared", "com.example.shared"))

        myFixture.configureFromExistingVirtualFile(shared)
        val warning = myFixture.doHighlighting().archUnitLensWarnings().single()
        assertEquals(listOf("ArchitectureTest.dup_rule [a]", "ArchitectureTest.dup_rule [app.test]"), violatedRuleLabels(warning.description))
        val fixNames = myFixture.getAllQuickFixes().map { it.text }.filter { it.contains("dup_rule") }
        assertEquals(2, fixNames.distinct().size)
    }

    /**
     * The Rule Overview's "current file only" list asks the same question as the inspection, and in a project of
     * several modules each "Run by" line names the module whose classpath it imports.
     */
    fun testOverviewListsForTheCurrentFileWhatTheInspectionChecksAndNamesTheModule() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))
        val service = project.service<ArchRuleProjectService>()
        IndexingTestUtil.waitUntilIndexesAreReady(project)

        val (forB, forC) = ReadAction.compute<Pair<List<String>, List<String>>, RuntimeException> {
            service.discoverySnapshot(inB, "com.example.target").discoveries.map { it.ruleName } to
                service.discoverySnapshot(inC, "com.example.target").discoveries.map { it.ruleName }
        }
        assertEquals(emptyList<String>(), forB)
        assertEquals(listOf(RULE), forC)
        val path = ReadAction.compute<ExecutionPath, RuntimeException> { service.discoveries().single { it.ruleName == RULE }.executionPaths.single() }
        assertEquals("a", path.module)
        assertTrue(project.hasSeveralModules())
        assertEquals(
            ArchUnitLensBundle.message("overview.executionPath", "com.example.arch.ArchitectureTest", ArchUnitLensBundle.message("overview.executionPath.declared"), path.scope.label()) +
                ", " + ArchUnitLensBundle.message("overview.module", "a"),
            path.label(showModule = true),
        )
    }

    private fun moveSourceRoot(
        root: VirtualFile,
        from: FixtureModule?,
        to: FixtureModule?,
    ) {
        from?.let { owner ->
            ModuleRootModificationUtil.updateModel(owner.module(project)) { model ->
                model.contentEntries.filter { it.file == root }.forEach(model::removeContentEntry)
            }
        }
        to?.let { owner ->
            ModuleRootModificationUtil.updateModel(owner.module(project)) { model ->
                model.addContentEntry(root).addSourceFolder(root, JavaSourceRootType.SOURCE)
            }
        }
        IndexingTestUtil.waitUntilIndexesAreReady(project)
    }

    private fun warnedRules(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting().archUnitLensWarningsByRule().map { it.first }
    }

    private companion object {
        const val RULE = "must_be_interfaces"

        fun ruleClass(
            scope: String,
            ruleName: String = RULE,
        ) = """
            package com.example.arch;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @AnalyzeClasses(packages = "$scope")
            public class ArchitectureTest {
                @ArchTest
                static final ArchRule $ruleName = classes().should().beInterfaces();
            }
        """.trimIndent()

        const val SHARED_RULE = "supertypes_of_Sub_are_interfaces"

        val SHARED_RULES = """
            package com.example.rules;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            public class SharedRules {
                @ArchTest
                static final ArchRule $SHARED_RULE = classes().that().areAssignableFrom("com.example.sub.Sub").should().beInterfaces();
            }
        """.trimIndent()

        fun sharedRulesRunner(
            name: String,
            packages: String,
        ) = """
            package com.example.arch;

            import com.tngtech.archunit.junit.AnalyzeClasses;

            @AnalyzeClasses(packages = $packages)
            public class $name extends com.example.rules.SharedRules {}
        """.trimIndent()

        fun target(
            name: String,
            packageName: String = "com.example.target",
        ) = "package $packageName; public class $name {}"

        val ARCHUNIT_STUBS = listOf(
            "com/tngtech/archunit/lang/ArchRule.java" to "src/test/testData/archunitEntryPoints/lang/ArchRule.java",
            "com/tngtech/archunit/lang/syntax/ArchRuleDefinition.java" to "src/test/testData/archunitEntryPoints/lang/syntax/ArchRuleDefinition.java",
            "com/tngtech/archunit/lang/syntax/elements/GivenClasses.java" to "src/test/testData/archunitEntryPoints/lang/syntax/elements/GivenClasses.java",
            "com/tngtech/archunit/junit/AnalyzeClasses.java" to "src/test/testData/executionScope/stubs/AnalyzeClasses.java",
            "com/tngtech/archunit/junit/ArchTest.java" to "src/test/testData/executionScope/stubs/ArchTest.java",
            "java/lang/annotation/Retention.java" to "src/test/testData/executionScope/stubs/Retention.java",
            "java/lang/annotation/RetentionPolicy.java" to "src/test/testData/executionScope/stubs/RetentionPolicy.java",
        )
    }
}
