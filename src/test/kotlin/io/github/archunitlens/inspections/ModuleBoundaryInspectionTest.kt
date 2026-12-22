package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.components.service
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.ModuleListener
import com.intellij.openapi.roots.DependencyScope
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.roots.ProjectRootModificationTracker
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiModificationTracker
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.Function
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ArchUnitLensModuleListener
import io.github.archunitlens.rules.ExecutionPath
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.rules.findClassesByBinaryName
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addArchUnitStubs
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.renameModules
import io.github.archunitlens.testing.testData
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withExternalSystem
import io.github.archunitlens.testing.withModuleDependency
import io.github.archunitlens.ui.hasSeveralModules
import io.github.archunitlens.ui.label
import org.jetbrains.jps.model.java.JavaSourceRootType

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
        project.addArchUnitStubs()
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

    /** An annotated `package-info` is a class ArchUnit imports like any other, so it follows the same classpath. */
    fun testPackageInfoWarnsOnlyOnTheTestRuntimeClasspath() {
        project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/marker/Marker.java", "package com.example.marker; public @interface Marker {}")
        project.addModuleFile(
            FixtureModule.A,
            "com/example/arch/ArchitectureTest.java",
            ruleClass("com.example.target", condition = "notBeInterfaces()"),
            test = true,
        )
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/package-info.java", PACKAGE_INFO)
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/package-info.java", PACKAGE_INFO)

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
        val warning = myFixture.checkedHighlighting().archUnitLensWarnings().single()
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

    /** The classpath goes from the test class's module to its dependencies, never to the modules that depend on it. */
    fun testFileOfAModuleThatDependsOnTheTestClassModuleGetsNoWarning() {
        project.addModuleFile(FixtureModule.C, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))

        assertEquals(listOf(RULE), warnedRules(inC))
        assertEquals(emptyList<String>(), warnedRules(inA))
    }

    fun testTestScopeDependencyIsOnTheTestRuntimeClasspath() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        assertEquals(emptyList<String>(), warnedRules(inB))

        project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.TEST) {
            assertEquals(listOf(RULE), warnedRules(inB))
        }
    }

    /**
     * The Gradle import gives `compileOnly project(...)` and `testCompileOnly project(...)` the `PROVIDED` scope, and the
     * test task does not load that dependency, so ArchUnit does not import its classes
     * ([#332](https://github.com/SeongHo5/archunit-lens/issues/332)). The dependency on c and the runtime dependency on
     * b, in the same Gradle module, are on the classpath.
     */
    fun testGradleCompileOnlyDependencyGetsNoWarning() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))

        project.withExternalSystem(FixtureModule.A, GRADLE) {
            assertEquals(emptyList<String>(), warnedRules(inB))
            project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.PROVIDED) {
                assertEquals(emptyList<String>(), warnedRules(inB))
                assertEquals(listOf(RULE), warnedRules(inC))
            }
            project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.RUNTIME) {
                assertEquals(listOf(RULE), warnedRules(inB))
            }
        }
    }

    /**
     * A dependency that is not Gradle's keeps the platform's scope: the IDE's own test runner puts a `PROVIDED`
     * dependency on the test classpath, and so does Maven's `provided` scope.
     */
    fun testProvidedScopeDependencyOfAModuleThatIsNotFromGradleWarns() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        assertEquals(emptyList<String>(), warnedRules(inB))

        project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.PROVIDED) {
            assertEquals(listOf(RULE), warnedRules(inB))
            project.withExternalSystem(FixtureModule.A, MAVEN) {
                assertEquals(listOf(RULE), warnedRules(inB))
            }
        }
    }

    /**
     * The mark of the Gradle import is what the classpath reads, so a mark that appears or disappears while the project
     * is open changes the warnings of an open file without an edit of any file.
     */
    fun testGradleMarkOfTheModuleChangesTheWarningsOfAnOpenFile() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))

        project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.PROVIDED) {
            assertEquals(listOf(RULE), warnedRules(inB))
            project.withExternalSystem(FixtureModule.A, GRADLE) {
                assertEquals(emptyList<String>(), warnedRules(inB))
            }
            assertEquals(listOf(RULE), warnedRules(inB))
        }
    }

    /**
     * The reproduction of [#333](https://github.com/SeongHo5/archunit-lens/issues/333): `Base` lies in a module that
     * does not see module b, and `Sub extends Base` lies in b. The test class of a scans both packages, so with a
     * depending on b ArchUnit imports `Sub` and selects `Base`; without that dependency `Sub` is on no classpath of the
     * rule, and the rule, which names it, does not resolve in a either.
     */
    fun testAssignableFromFindsTheSubclassOnTheClasspathOfThePath() {
        val base = addAssignableFromFixture()
        assertEquals(emptyList<String>(), warnedRules(base))

        project.withModuleDependency(FixtureModule.A, FixtureModule.B) {
            assertEquals(listOf(SHARED_RULE), warnedRules(base))
        }
        assertEquals(emptyList<String>(), warnedRules(base))
    }

    /**
     * `Sub` resolves where the rule is declared, but the Gradle test task of a does not load a `compileOnly` dependency,
     * so the path does not import `Sub` and ArchUnit does not select `Base`. A compile dependency in the same fixture
     * puts `Sub` on the classpath.
     */
    fun testAssignableFromWithTheSubclassOffTheClasspathOfThePathGivesNoWarning() {
        val base = addAssignableFromFixture()

        project.withExternalSystem(FixtureModule.A, GRADLE) {
            project.withModuleDependency(FixtureModule.A, FixtureModule.B, DependencyScope.PROVIDED) {
                assertTrue("the rule resolves Sub and is live", liveRuleNames().contains(SHARED_RULE))
                assertEquals(emptyList<String>(), warnedRules(base))
            }
            project.withModuleDependency(FixtureModule.A, FixtureModule.B) {
                assertEquals(listOf(SHARED_RULE), warnedRules(base))
            }
        }
    }

    /**
     * Two test classes of a run the shared rule, one with the package of `Base` and one with the package of `Sub`, which
     * lies in module b. No run imports both, so `Base` is not selected, until one test class scans both packages.
     */
    fun testAssignableFromAcrossModulesNeedsOnePathThatImportsBothClasses() {
        val base = addBaseAndSub()
        project.addModuleFile(FixtureModule.A, "com/example/rules/SharedRules.java", SHARED_RULES, test = true)
        project.addModuleFile(FixtureModule.A, "com/example/arch/SubTest.java", sharedRulesRunner("SubTest", "\"com.example.sub\""), test = true)
        val baseRunner = project.addModuleFile(FixtureModule.A, "com/example/arch/BaseTest.java", sharedRulesRunner("BaseTest", "\"com.example.base\""), test = true)

        project.withModuleDependency(FixtureModule.A, FixtureModule.B) {
            assertEquals(emptyList<String>(), warnedRules(base))

            WriteAction.run<RuntimeException> {
                VfsUtil.saveText(baseRunner, sharedRulesRunner("BaseTest", "{\"com.example.base\", \"com.example.sub\"}"))
            }
            PsiDocumentManager.getInstance(project).commitAllDocuments()
            assertEquals(listOf(SHARED_RULE), warnedRules(base))
        }
    }

    /**
     * Module c, which a depends on, declares a second `com.example.sub.Sub` that does not extend `Base`. Which of the two
     * the test JVM loads depends on the classpath order, so `Base` gets no warning until the second class is gone.
     */
    fun testAssignableFromWithTwoClassesOfTheNameOnTheClasspathOfThePathGivesNoWarning() {
        val base = addAssignableFromFixture()

        project.withModuleDependency(FixtureModule.A, FixtureModule.B) {
            assertEquals(listOf(SHARED_RULE), warnedRules(base))

            val namesake = project.addModuleFile(FixtureModule.C, "com/example/sub/Sub.java", "package com.example.sub; public class Sub {}")
            assertEquals(emptyList<String>(), warnedRules(base))

            WriteAction.run<RuntimeException> { namesake.delete(this) }
            assertEquals(listOf(SHARED_RULE), warnedRules(base))
        }
    }

    /**
     * Every class of the file asks for `Sub`, which the module of the file does not see; one inspection pass looks the
     * classes of that name up in the project once.
     */
    fun testOneInspectionPassLooksUpTheSubclassOfAnotherModuleOnce() {
        val base = addAssignableFromFixture(baseText = testData("javaSources/moduleBoundary/Base.java"))

        project.withModuleDependency(FixtureModule.A, FixtureModule.B) {
            assertTrue(liveRuleNames().contains(SHARED_RULE))
            val file = PsiManager.getInstance(project).findFile(base) as PsiJavaFile
            var lookups = 0
            val session = ClassHierarchySession(
                projectClassesLookup = { project, binaryName ->
                    lookups++
                    findClassesByBinaryName(project, binaryName, GlobalSearchScope.allScope(project))
                },
            )
            val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
            val visitor = ArchUnitLensInspection().buildVisitor(holder, session) as JavaElementVisitor
            file.classes.forEach(visitor::visitClass)

            assertEquals("only Base is assignable from Sub", 1, holder.resultCount)
            assertEquals("one lookup per named type", 1, lookups)
        }
    }

    /** `Base` in the module that holds the ArchUnit stubs, which depends on no other, and `Sub extends Base` in module b. */
    private fun addBaseAndSub(baseText: String = "package com.example.base; public class Base {}"): VirtualFile {
        val base = project.addModuleFile(FixtureModule.ARCHUNIT, "com/example/base/Base.java", baseText)
        project.addModuleFile(FixtureModule.B, "com/example/sub/Sub.java", "package com.example.sub; public class Sub extends com.example.base.Base {}")
        return base
    }

    /** [addBaseAndSub], and a test class of module a that declares the rule and scans both packages. */
    private fun addAssignableFromFixture(baseText: String = "package com.example.base; public class Base {}"): VirtualFile {
        val base = addBaseAndSub(baseText)
        project.addModuleFile(FixtureModule.A, "com/example/arch/BothTest.java", ASSIGNABLE_FROM_TEST, test = true)
        return base
    }

    private fun liveRuleNames(): List<String> {
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        return ReadAction.compute<List<String>, RuntimeException> {
            project.service<ArchRuleProjectService>().discoveries().filter { it.liveRule != null }.map { it.ruleName }
        }
    }

    /** A renamed module keeps its paths: the warning of an open file stays without an edit of any file. */
    fun testRenamingTheModuleOfTheTestClassKeepsTheWarnings() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        assertEquals(listOf(RULE), warnedRules(inA))

        val moduleA = FixtureModule.A.module(project)
        try {
            project.renameModules(moduleA to "a_renamed")
            assertEquals(listOf(RULE), warnedRules(inA))
            assertEquals(emptyList<String>(), warnedRules(inB))
        } finally {
            project.renameModules(moduleA to FixtureModule.A.moduleName)
        }
    }

    /** Modules a and c exchange their names; no file changes its verdict. */
    fun testSwappingModuleNamesChangesNoVerdict() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))
        fun verdicts() = listOf(inA, inB, inC).map(::warnedRules)
        val before = verdicts()
        assertEquals(listOf(listOf(RULE), emptyList(), listOf(RULE)), before)

        val moduleA = FixtureModule.A.module(project)
        val moduleC = FixtureModule.C.module(project)
        try {
            project.renameModules(moduleA to "swap", moduleC to FixtureModule.A.moduleName, moduleA to FixtureModule.C.moduleName)
            assertEquals(before, verdicts())
        } finally {
            project.renameModules(moduleA to "swap", moduleC to FixtureModule.C.moduleName, moduleA to FixtureModule.A.moduleName)
        }
    }

    /**
     * Module b takes the old name of the renamed module a. b is still not on the classpath of a, so its file gets no
     * warning while the files of a and of c, which a depends on, keep theirs. IntelliJ IDEA 2026.3 keeps the cached
     * module scope of a across the rename, which then held b's file under the old name
     * ([#336](https://github.com/SeongHo5/archunit-lens/issues/336)).
     */
    fun testModuleThatTakesTheOldNameOfTheTestClassModuleGetsNoWarning() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))
        assertEquals(emptyList<String>(), warnedRules(inB))

        val moduleA = FixtureModule.A.module(project)
        val moduleB = FixtureModule.B.module(project)
        try {
            project.renameModules(moduleA to "a_renamed", moduleB to FixtureModule.A.moduleName)
            assertEquals(emptyList<String>(), warnedRules(inB))
            assertEquals(listOf(RULE), warnedRules(inA))
            assertEquals(listOf(RULE), warnedRules(inC))
        } finally {
            project.renameModules(moduleB to FixtureModule.B.moduleName, moduleA to FixtureModule.A.moduleName)
        }
    }

    /**
     * The scan is collected before the rename, and the first file lookup comes after it: no answer about the module
     * classpath is cached under the old name, so the lookup must not resolve a name that the rename freed.
     */
    fun testFirstLookupAfterRenamingTheModuleOfTheTestClassKeepsTheWarning() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        assertEquals(listOf(FixtureModule.A.moduleName), pathModulesWithoutFileLookup())

        val moduleA = FixtureModule.A.module(project)
        try {
            project.renameModules(moduleA to "a_renamed")
            assertEquals(listOf(RULE), warnedRules(inA))
            assertEquals(emptyList<String>(), warnedRules(inB))
        } finally {
            project.renameModules(moduleA to FixtureModule.A.moduleName)
        }
    }

    /**
     * The scan is collected before the renames, and the first file lookup is of the module that took the freed name:
     * the lookup must not give that module the classpath of the test class's module.
     */
    fun testFirstLookupAfterAnotherModuleTakesTheOldNameGetsNoWarning() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))
        assertEquals(listOf(FixtureModule.A.moduleName), pathModulesWithoutFileLookup())

        val moduleA = FixtureModule.A.module(project)
        val moduleB = FixtureModule.B.module(project)
        try {
            project.renameModules(moduleA to "a_renamed", moduleB to FixtureModule.A.moduleName)
            assertEquals(emptyList<String>(), warnedRules(inB))
            assertEquals(listOf(RULE), warnedRules(inA))
            assertEquals(listOf(RULE), warnedRules(inC))
        } finally {
            project.renameModules(moduleB to FixtureModule.B.moduleName, moduleA to FixtureModule.A.moduleName)
        }
    }

    /**
     * The scan stores module names, so a module that is renamed, added, or removed drops it even when the platform leaves
     * the PSI modification count and the project root count where they were. The events are published without a change
     * of the project model, which holds both counts still, and the scan that follows is a new one. Without an event the
     * scan is reused.
     */
    fun testModuleListenerEventsDropTheScanWithoutAPsiOrRootsChange() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        var scan = collectedScan()
        assertSame("The scan is reused while nothing changed", scan, collectedScan())
        val psiCount = PsiModificationTracker.getInstance(project).modificationCount
        val rootsCount = ProjectRootModificationTracker.getInstance(project).modificationCount

        val publisher = project.messageBus.syncPublisher(ModuleListener.TOPIC)
        fun assertEventDropsTheScan(
            event: String,
            publish: () -> Unit,
        ) {
            publish()
            val next = collectedScan()
            assertNotSame("$event must drop the scan", scan, next)
            assertSame("$event drops the scan once", next, collectedScan())
            scan = next
        }
        assertEventDropsTheScan("modulesRenamed") { publisher.modulesRenamed(project, emptyList(), Function<Module, String> { it.name }) }
        assertEventDropsTheScan("modulesAdded") { publisher.modulesAdded(project, emptyList()) }
        // Published to the listener alone: a removal event for a module that stays would mislead the other listeners.
        assertEventDropsTheScan("moduleRemoved") { ArchUnitLensModuleListener().moduleRemoved(project, FixtureModule.B.module(project)) }

        assertEquals("The events do not touch the PSI modification count", psiCount, PsiModificationTracker.getInstance(project).modificationCount)
        assertEquals("The events do not touch the root modification count", rootsCount, ProjectRootModificationTracker.getInstance(project).modificationCount)
    }

    /** Collects the scan if it is stale and returns its metrics, which are a new object for each collection. */
    private fun collectedScan(): ArchRuleScanMetrics {
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        return ReadAction.compute<ArchRuleScanMetrics, RuntimeException> {
            val service = project.service<ArchRuleProjectService>()
            service.discoveries()
            service.scanMetrics()
        }
    }

    /** Collects the scan through the full rule list, which looks up no file, and returns the module of each path. */
    private fun pathModulesWithoutFileLookup(): List<String?> {
        IndexingTestUtil.waitUntilIndexesAreReady(project)
        return ReadAction.compute<List<String?>, RuntimeException> {
            project.service<ArchRuleProjectService>().discoveries().flatMap { discovery -> discovery.executionPaths.map { it.module } }
        }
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
        return myFixture.checkedHighlighting().archUnitLensWarningsByRule().map { it.first }
    }

    private companion object {
        const val RULE = "must_be_interfaces"
        const val GRADLE = "GRADLE"
        const val MAVEN = "Maven"

        fun ruleClass(
            scope: String,
            ruleName: String = RULE,
            condition: String = "beInterfaces()",
        ) = """
            package com.example.arch;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @AnalyzeClasses(packages = "$scope")
            public class ArchitectureTest {
                @ArchTest
                static final ArchRule $ruleName = classes().should().$condition;
            }
        """.trimIndent()

        const val PACKAGE_INFO = "@com.example.marker.Marker\npackage com.example.target;\n"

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

        val ASSIGNABLE_FROM_TEST = """
            package com.example.arch;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @AnalyzeClasses(packages = {"com.example.base", "com.example.sub"})
            public class BothTest {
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
    }
}
