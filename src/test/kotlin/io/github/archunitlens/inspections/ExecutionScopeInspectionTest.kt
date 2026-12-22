package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.icons.AllIcons
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.text.HtmlChunk
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.CompiledClass
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addCompiledLibrary
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withContentRoot
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import io.github.archunitlens.ui.ShowRuleInOverviewNavigationHandler
import io.github.archunitlens.ui.label
import java.nio.file.Path

/**
 * Warnings follow the test classes that run a rule, as ArchUnit 1.4.1's JUnit 5 engine does. Each fixture mirrors
 * a case of `docs/issue-172-execution-scope-evidence.md`, and each expected package set is the set of packages the
 * engine imported for that rule there: `ev.target.a`, `ev.target.b`, both, or none. `ev.target.c` is imported by
 * no case, so a warning there means a scope was widened.
 */
class ExecutionScopeInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        STUBS.forEach { (path, file) -> myFixture.addFileToProject(path, testData("stubs/$file")) }
        myFixture.addFileToProject("ev/support/Dep.java", "package ev.support; public class Dep {}")
        myFixture.addFileToProject("ev/other/Other.java", "package ev.other; public class Other {}")
        TARGET_PACKAGES.forEach { packageName ->
            val simpleName = packageName.substringAfterLast('.').uppercase() + "1"
            myFixture.addFileToProject(
                "${packageName.replace('.', '/')}/$simpleName.java",
                "package $packageName; import ev.support.Dep; import ev.other.Other; public class $simpleName { Dep dep; Other other; }",
            )
        }
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testMetaAnnotatedTestClassRunsItsRulesWithTheMetaAnnotationScope() {
        addCase("C02MetaTests")

        assertWarnedPackages("c02a_meta_rule", "ev.target.a")
        assertWarnedPackages("c02b_meta_meta_rule", "ev.target.a")
        // A meta-annotation that is not retained at runtime is not seen: the class does not run, and neither does
        // ArchUnit run the rule, so it is not evaluated.
        assertWarnedPackages("c02c_class_retention_rule")
        // The first @AnalyzeClasses in depth-first declaration order wins.
        assertWarnedPackages("c02f_rule", "ev.target.b")
        assertWarnedPackages("c02g_rule", "ev.target.b")
    }

    fun testRuleInSuperclassRunsWithTheScopesOfEveryTestClassThatInheritsIt() {
        addCase("C03InheritanceTests")

        assertWarnedPackages("c03_base_static", "ev.target.a", "ev.target.b")
        assertWarnedPackages("c06a_own_rule", "ev.target.a")
    }

    fun testShadowedRuleRunsOnlyWhereItIsNotHidden() {
        addCase("C03InheritanceTests")

        // The base field runs only through C03bSubViaMidTest; C03aSubTest runs its own field of the same name.
        assertEquals(setOf("ev.target.a"), warnedPackages("c03_shadowed", MUST_BE_INTERFACE))
        assertEquals(setOf("ev.target.b"), warnedPackages("c03_shadowed", MUST_BE_ENUM))
    }

    fun testIncludedRuleClassRunsWithTheScopeOfEveryIncludingTestClass() {
        addCase("C04InclusionTests")

        assertWarnedPackages("c04_outer_lib_rule", "ev.target.b")
        assertWarnedPackages("c04_lib_static", "ev.target.a", "ev.target.b")
    }

    fun testRuleDeclaredByOneTestClassAndIncludedByAnotherRunsWithBothScopes() {
        addCase("C04InclusionTests")

        assertWarnedPackages("c04a_annotated_lib_rule", "ev.target.a", "ev.target.b")
    }

    fun testArchIgnoreOnASuperclassDoesNotSkipTheRulesASubclassRuns() {
        addCase("C05IgnoreTests")

        assertWarnedPackages("c05_rule_in_ignored_base", "ev.target.a")
    }

    fun testRuleReachedOnlyThroughAnIgnoredInclusionIsLeftOut() {
        addCase("C05IgnoreTests")

        assertWarnedPackages("c05_control_rule", "ev.target.a")
        assertWarnedPackages("c05_nested_lib_rule")
    }

    fun testIgnoredMemberIsLeftOut() {
        addCase("C05IgnoreTests")

        assertWarnedPackages("c05_ignored_rule_in_lib")
        assertWarnedPackages("c05_ignored_rule_in_base")
        assertWarnedPackages("c05_meta_ignored_rule")
        // Positive controls: the members next to them run.
        assertWarnedPackages("c05_plain_lib_rule", "ev.target.a")
        assertWarnedPackages("c05_control_rule", "ev.target.a")
    }

    fun testIncludedClassWithArchIgnoreDirectlyOrAsAMetaAnnotationIsSkipped() {
        addCase("C05IgnoreTests")

        assertWarnedPackages("c05_rule_in_ignored_lib")
        assertWarnedPackages("c05_rule_in_meta_ignored_lib")
        assertWarnedPackages("c05_plain_lib_rule", "ev.target.a")
    }

    fun testIgnoredTestClassRunsNoRule() {
        addCase("C05IgnoreTests")

        assertWarnedPackages("c05b_rule_in_ignored_runnable")
        assertWarnedPackages("c05_control_rule", "ev.target.a")
    }

    fun testRuleSkippedOnOnePathKeepsTheScopeOfThePathThatRunsIt() {
        addCase("C05IgnoreTests")

        assertWarnedPackages("c05_partly_ignored_rule", "ev.target.a")
        assertWarnedPackages("c05d_control_rule", "ev.target.b")
    }

    fun testEmptyPackagesResolveToThePackageOfEachTestClassThatRunsTheRule() {
        addCase("C09EmptyPackagesRules")
        addCase("C09aEmptyPackagesTest", "ev/target/a")
        addCase("C09bEmptyPackagesTest", "ev/target/b")

        assertWarnedPackages("c09_inherited_rule", "ev.target.a", "ev.target.b")
        assertWarnedPackages("c09_included_rule", "ev.target.a", "ev.target.b")
    }

    fun testArchIgnoreOnAnInterfaceSkipsTheTestClassThatImplementsIt() {
        addCase("C08ClassIgnoreTests")

        assertWarnedPackages("c08a_own_rule")
        assertWarnedPackages("c08b_own_rule")
        assertWarnedPackages("c08e_own_rule")
        // Positive control: the interface of a superclass is not searched, so this class runs.
        assertWarnedPackages("c08c_own_rule", "ev.target.a")
        // Skipped through C08a and C08b, still run through C08c.
        assertWarnedPackages("c08_rule_in_ignored_interface", "ev.target.a")
    }

    fun testInheritedAnnotationThatCarriesArchIgnoreSkipsTheSubclass() {
        addCase("C08ClassIgnoreTests")

        assertWarnedPackages("c08d_own_rule")
        assertWarnedPackages("c08d_rule_in_inherited_skip_base")
        assertWarnedPackages("c08c_own_rule", "ev.target.a")
    }

    fun testIncludedClassIsSkippedThroughItsInterfaceOrAnInheritedAnnotation() {
        addCase("C08ClassIgnoreTests")

        assertWarnedPackages("c08f_lib_rule")
        assertWarnedPackages("c08g_lib_rule")
        assertWarnedPackages("c08f_control_rule", "ev.target.b")
    }

    fun testJunit4RunnerClassSkippedThroughAnInterfaceOrAnInheritedAnnotationIsLeftOut() {
        addCase("D03Junit4ClassIgnoreTests")

        // The JUnit 4 runner reads only an @ArchIgnore written on the class and runs these rules; the plugin applies the
        // JUnit 5 lookup to both runners, which can only leave rules out.
        assertWarnedPackages("d03a_own_rule")
        assertWarnedPackages("d03d_own_rule")
        assertWarnedPackages("d03f_lib_rule")
        assertWarnedPackages("d03g_lib_rule")
        // Positive controls: runner classes that nothing skips.
        assertWarnedPackages("d03_control_rule", "ev.target.a")
        assertWarnedPackages("d03f_control_rule", "ev.target.b")
    }

    fun testUnknownScopeAddsNoPackageToTheUnion() {
        addCase("C06UnionTests")

        assertWarnedPackages("c06_union_with_unknown", "ev.target.a")
    }

    fun testJunit4RunnerDoesNotRunInterfaceRules() {
        addCase("C06UnionTests")

        assertWarnedPackages("d_interface_rule", "ev.target.a")
    }

    fun testInclusionCycleProvesNoScopeForTheRulesInsideIt() {
        addCase("C07InclusionCycleTest")

        assertWarnedPackages("c07_control", "ev.target.a")
        assertWarnedPackages("c07_rule_in_cycle_a")
    }

    fun testRuleClassThatNothingIncludesOrExtendsGetsNoWarning() {
        addCase("C10NoPathTests")

        assertWarnedPackages("c10_unreferenced_rule")
        assertWarnedPackages("c10_unreferenced_suffix")
        assertWarnedPackages("c10_unreferenced_dependency")
        assertNoPathControlsWarnOnlyInTheirScope()
    }

    fun testAbstractRuleClassWithoutSubclassGetsNoWarning() {
        addCase("C10NoPathTests")

        assertWarnedPackages("c10_abstract_base_rule")
        assertNoPathControlsWarnOnlyInTheirScope()
    }

    fun testRuleClassIncludedOnlyByAClassWithoutPathGetsNoWarning() {
        addCase("C10NoPathTests")

        assertWarnedPackages("c10_included_rule")
        assertNoPathControlsWarnOnlyInTheirScope()
    }

    fun testInclusionCycleWithoutAnnotatedClassGetsNoWarning() {
        addCase("C10NoPathTests")

        assertWarnedPackages("c10_cycle_rule")
        assertNoPathControlsWarnOnlyInTheirScope()
    }

    fun testRulesWithoutExecutionPathAreShownAsExecutionPathUnconfirmedInTheOverview() {
        addCase("C10NoPathTests")

        val overview = renderOverview()
        NO_PATH_RULES.forEach { ruleName ->
            val section = overviewSection(overview, ruleName)
            assertTrue(section, section.contains(ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.unconfirmed"))))
            assertTrue(section, section.contains(ArchUnitLensBundle.message("overview.hint", ArchUnitLensBundle.message("overview.hint.unconfirmed"))))
            assertTrue(section, section.contains(ArchUnitLensBundle.message("overview.executionPath.none")))
            assertFalse(section, section.contains(ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.supported"))))
        }
        assertTrue(overview, overview.contains(ArchUnitLensBundle.message("overview.group.unconfirmed")))
        // The ArchTests fields of the classes that nothing runs are unconfirmed too.
        val unconfirmed = project.service<ArchRuleProjectService>().discoveries().filter { it.executionPathUnconfirmed }.map { it.ruleName }
        assertEquals((NO_PATH_RULES + listOf("back", "library", "next")).sorted(), unconfirmed.sorted())
        assertTrue(overview, overview.contains(ArchUnitLensBundle.message("overview.scan.unconfirmed", unconfirmed.size)))
        assertEquals(unconfirmed.size, project.service<ArchRuleProjectService>().scanMetrics().unconfirmedRules)
        // Positive control: the rule of the annotated class is live and listed with its path.
        val control = overviewSection(overview, "c10_control_rule")
        assertFalse(control, control.contains(ArchUnitLensBundle.message("overview.executionPath.none")))
        assertTrue(control, control.contains(ArchUnitLensBundle.message("overview.status", ArchUnitLensBundle.message("overview.status.supported"))))
    }

    fun testGutterShowsTheUnconfirmedStatusNeverEvaluated() {
        addCase("C10NoPathTests")
        myFixture.configureFromTempProjectFile("ev/tests/C10NoPathTests.java")
        myFixture.checkedHighlighting(ExpectedErrors("the entry-point stubs declare no that()", "classes().that()", "noClasses().that()"))
        val markers = DocumentMarkupModel.forDocument(myFixture.editor.document, project, true).allHighlighters
            .mapNotNull { (it.gutterIconRenderer as? LineMarkerInfo.LineMarkerGutterIconRenderer<*>)?.lineMarkerInfo }
            .filter { it.navigationHandler is ShowRuleInOverviewNavigationHandler }
            .associateBy { it.element!!.text }

        NO_PATH_RULES.forEach { ruleName ->
            val marker = markers.getValue(ruleName)
            assertSame(ruleName, AllIcons.General.InspectionsPause, marker.icon)
            val tooltip = marker.lineMarkerTooltip.orEmpty()
            assertTrue(tooltip, tooltip.contains(HtmlChunk.text(ArchUnitLensBundle.message("ruleFile.marker.unconfirmed")).toString()))
            assertFalse(tooltip, tooltip.contains(HtmlChunk.text(ArchUnitLensBundle.message("ruleFile.marker.live")).toString()))
        }
        assertSame(AllIcons.General.InspectionsOK, markers.getValue("c10_control_rule").icon)
    }

    private fun assertNoPathControlsWarnOnlyInTheirScope() {
        assertWarnedPackages("c10_control_rule", "ev.target.a")
        assertWarnedPackages("c10_control_suffix", "ev.target.a")
        assertWarnedPackages("c10_control_dependency", "ev.target.a")
    }

    private fun renderOverview(): String {
        val service = project.service<ArchRuleProjectService>()
        return ArchUnitLensRuleOverviewFormatter.render(
            discoveries = service.discoveries().map { RuleOverviewItem(it, sourceFileName = null) },
            metrics = service.scanMetrics(),
        )
    }

    private fun overviewSection(
        overview: String,
        ruleName: String,
    ): String {
        // Rows show the rule as Class.member.
        assertTrue(ruleName, overview.contains(".$ruleName\n"))
        return overview.substringAfter(".$ruleName\n").substringBefore("\n\n")
    }

    fun testTestClassesWithTheSameBinaryNameKeepTheScopeTheyDeclare() {
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addFileToProject("ev/dup/ArchitectureTest.java", duplicatedTestClass("ev.target.a"))
        // Positive control: alone, the class runs its rule with its own scope.
        assertWarnedPackages("dup_rule", "ev.target.a")

        myFixture.withContentRoot(module, "second-module-src", ContentRootKind.PRODUCTION_SOURCE) { root ->
            VfsTestUtil.createFile(root, "ev/dup/ArchitectureTest.java", duplicatedTestClass("ev.target.b"))
            // Each declaration keeps its own scope; neither takes the execution path of the other.
            assertWarnedPackages("dup_rule", "ev.target.a", "ev.target.b")
        }
    }

    /**
     * Two files declare one binary name with a rule of one name but different conditions and scopes. Each declaration
     * keeps the paths of its own class, so each rule warns only in its own packages, and the fix of each warning opens
     * the file of the rule that reported it.
     */
    fun testSameNameRuleClassesInTwoFilesEachWarnOnlyInTheirOwnPackages() {
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addFileToProject("ev/dup/ArchitectureTest.java", duplicatedTestClass("ev.target.a", "beInterfaces"))
        // Positive control: alone, the class runs its rule with its own scope.
        assertWarnedPackages("dup_rule", "ev.target.a")

        myFixture.withContentRoot(module, "second-module-src", ContentRootKind.PRODUCTION_SOURCE) { root ->
            VfsTestUtil.createFile(root, "ev/dup/ArchitectureTest.java", duplicatedTestClass("ev.target.b", "beEnums"))
            val interfaceMessage = ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")
            val enumMessage = ArchUnitLensBundle.message("inspection.problem.class.mustBeEnum")
            assertEquals(setOf("ev.target.a"), warnedPackages("dup_rule", interfaceMessage))
            assertEquals(setOf("ev.target.b"), warnedPackages("dup_rule", enumMessage))
            assertEquals(
                "each declaration has its own paths",
                setOf("first:ev.target.a", "second-module-src:ev.target.b"),
                project.service<ArchRuleProjectService>().discoveries().filter { it.ruleName == "dup_rule" }.map { discovery ->
                    val file = discovery.descriptor.sourcePointer.virtualFile.path
                    val origin = if ("second-module-src" in file) "second-module-src" else "first"
                    "$origin:" + discovery.executionPaths.joinToString { (it.scope as AnalyzeScope.Packages).packageNames.joinToString() }
                }.toSet(),
            )
            assertGoToRuleOpens("ev.target.a", inSecondRoot = false)
            assertGoToRuleOpens("ev.target.b", inSecondRoot = true)
        }
    }

    /** Of two same-name declarations, the one that no test class runs is unconfirmed while the other is live. */
    fun testSameNameRuleClassThatNothingRunsIsUnconfirmedWhileTheOtherIsLive() {
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addFileToProject("ev/dup/ArchitectureTest.java", sameNameRuleClass(scope = null, condition = "beInterfaces"))

        myFixture.withContentRoot(module, "second-module-src", ContentRootKind.PRODUCTION_SOURCE) { root ->
            VfsTestUtil.createFile(root, "ev/dup/ArchitectureTest.java", sameNameRuleClass(scope = "ev.target.b", condition = "beEnums"))
            assertEquals(emptySet<String>(), warnedPackages("dup_rule", ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")))
            // Positive control: the declaration that a test class runs warns in its scope.
            assertEquals(setOf("ev.target.b"), warnedPackages("dup_rule", ArchUnitLensBundle.message("inspection.problem.class.mustBeEnum")))
            assertEquals(
                setOf("first:unconfirmed", "second-module-src:live"),
                dupRuleStates(),
            )
        }
    }

    /** Of two same-name declarations, an ignored path of one leaves the other, which has no path, unconfirmed. */
    fun testSameNameRuleClassWithoutPathStaysUnconfirmedWhenTheOtherIsIgnored() {
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addFileToProject("ev/dup/ArchitectureTest.java", sameNameRuleClass(scope = "ev.target.a", condition = "beInterfaces", ignored = true))
        // Positive control: the not ignored rule of the ignored declaration's class still runs.
        assertWarnedPackages("dup_control_rule", "ev.target.a")

        myFixture.withContentRoot(module, "second-module-src", ContentRootKind.PRODUCTION_SOURCE) { root ->
            VfsTestUtil.createFile(root, "ev/dup/ArchitectureTest.java", sameNameRuleClass(scope = null, condition = "beEnums"))
            assertWarnedPackages("dup_rule")
            // Positive control: the first declaration's other rule still warns in its own scope only.
            assertWarnedPackages("dup_control_rule", "ev.target.a")
            assertEquals(setOf("second-module-src:unconfirmed"), dupRuleStates())
        }
    }

    /** The state of each discovered `dup_rule`, prefixed with the root of its file. */
    private fun dupRuleStates(): Set<String> = project.service<ArchRuleProjectService>().discoveries()
        .filter { it.ruleName == "dup_rule" }
        .map { discovery ->
            val origin = if ("second-module-src" in discovery.descriptor.sourcePointer.virtualFile.path) "second-module-src" else "first"
            val state = when {
                discovery.executionPathUnconfirmed -> "unconfirmed".also { assertNull(discovery.liveRule) }
                discovery.liveRule != null -> "live"
                else -> "metadata"
            }
            "$origin:$state"
        }.toSet()

    private fun sameNameRuleClass(
        scope: String?,
        condition: String,
        ignored: Boolean = false,
    ): String = """
        package ev.dup;

        import com.tngtech.archunit.junit.ArchIgnore;
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;

        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

        ${scope?.let { "@com.tngtech.archunit.junit.AnalyzeClasses(packages = \"$it\")" }.orEmpty()}
        public class ArchitectureTest {
            ${if (ignored) "@ArchIgnore" else ""}
            @ArchTest
            static final ArchRule dup_rule = classes().should().$condition();

            @ArchTest
            static final ArchRule dup_control_rule = classes().should().beInterfaces();
        }
    """.trimIndent()

    fun testRuleInheritedByTestClassesWithTheSameBinaryNameRunsWithTheScopeOfEach() {
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addFileToProject("ev/base/SharedBaseRules.java", SHARED_BASE_RULES)
        myFixture.addFileToProject("ev/dup/ArchitectureTest.java", testClassExtending("ev.dup", "ArchitectureTest", "ev.target.a"))
        myFixture.addFileToProject("ev/tests/UniqueTest.java", testClassExtending("ev.tests", "UniqueTest", "ev.target.a"))
        assertWarnedPackages("shared_base_rule", "ev.target.a")

        myFixture.withContentRoot(module, "second-module-src", ContentRootKind.PRODUCTION_SOURCE) { root ->
            VfsTestUtil.createFile(root, "ev/dup/ArchitectureTest.java", testClassExtending("ev.dup", "ArchitectureTest", "ev.target.b"))
            // Each of the two classes runs the inherited rule with its own scope; ev.target.c stays unwarned.
            assertWarnedPackages("shared_base_rule", "ev.target.a", "ev.target.b")
        }
    }

    fun testMemberOfACompiledSuperclassHidesTheSameNameMemberOfAnInterface() {
        module.addCompiledLibrary(
            testRootDisposable,
            "hiding-library",
            listOf(
                CompiledClass("ev/lib/CompiledBase", archTestRuleFields = listOf("hidden_rule")),
                CompiledClass("ev/lib/CompiledMid", superName = "ev/lib/CompiledBase"),
            ),
        )
        myFixture.addFileToProject("ev/tests/HidingRules.java", HIDING_RULES)

        // ArchUnit collects CompiledBase.hidden_rule before HidingRules.hidden_rule through HidingTest, so only
        // InterfaceOnlyTest runs the interface member.
        assertWarnedPackages("hidden_rule", "ev.target.b")
        // Positive control: the other member of the interface runs through both test classes.
        assertWarnedPackages("visible_rule", "ev.target.a", "ev.target.b")
    }

    fun testGutterShowsTheStatusAndScopeOfTheRuleOverviewForIgnoredCycleAndEmptyPackageRules() {
        addCase("C07InclusionCycleTest")
        addCase("C08ClassIgnoreTests")
        addCase("C09EmptyPackagesRules")
        addCase("C09aEmptyPackagesTest", "ev/target/a")
        addCase("C09bEmptyPackagesTest", "ev/target/b")
        val ruleFiles = listOf("ev/tests/C07InclusionCycleTest.java", "ev/tests/C08ClassIgnoreTests.java", "ev/tests/C09EmptyPackagesRules.java")

        // The gutter of each file, highlighted first, before anything else reads the scan.
        val markers = ruleFiles.associateWith { path ->
            myFixture.configureFromTempProjectFile(path)
            myFixture.checkedHighlighting()
            DocumentMarkupModel.forDocument(myFixture.editor.document, project, true).allHighlighters
                .mapNotNull { (it.gutterIconRenderer as? LineMarkerInfo.LineMarkerGutterIconRenderer<*>)?.lineMarkerInfo }
                .filter { it.navigationHandler is ShowRuleInOverviewNavigationHandler }
                .associateBy { it.element!!.text }
        }

        val overview = project.service<ArchRuleProjectService>().discoveries()
        ruleFiles.forEach { path ->
            val listed = overview.filter { it.descriptor.sourcePointer.virtualFile?.path?.endsWith(path) == true }.associateBy { it.ruleName }
            val shown = markers.getValue(path)
            assertEquals(path, listed.keys, shown.keys)
            listed.forEach { (ruleName, discovery) ->
                val marker = shown.getValue(ruleName)
                val expectedIcon = if (discovery.liveRule != null) AllIcons.General.InspectionsOK else AllIcons.General.InspectionsPause
                assertSame(ruleName, expectedIcon, marker.icon)
                val scope = HtmlChunk.text(ArchUnitLensBundle.message("overview.scope", discovery.descriptor.scope.label())).toString()
                assertTrue("$ruleName: ${marker.lineMarkerTooltip}", marker.lineMarkerTooltip.orEmpty().contains(scope))
            }
        }
        // The cases where the rule file alone gives another answer: an ignored class, a cycle, and empty packages.
        assertFalse(markers.getValue(ruleFiles[1]).containsKey("c08a_own_rule"))
        assertSame(AllIcons.General.InspectionsPause, markers.getValue(ruleFiles[0]).getValue("c07_rule_in_cycle_a").icon)
        assertSame(AllIcons.General.InspectionsOK, markers.getValue(ruleFiles[0]).getValue("c07_control").icon)
        val c09Scope = overview.single { it.ruleName == "c09_inherited_rule" }.descriptor.scope as AnalyzeScope.Packages
        assertEquals(setOf("ev.target.a", "ev.target.b"), c09Scope.packageNames.toSet())
    }

    private fun testClassExtending(
        packageName: String,
        simpleName: String,
        scope: String,
    ): String = """
        package $packageName;

        import com.tngtech.archunit.junit.AnalyzeClasses;

        @AnalyzeClasses(packages = "$scope")
        public class $simpleName extends ev.base.SharedBaseRules {
        }
    """.trimIndent()

    /** Opens the class of [packageName], applies the "Go to ArchUnit rule" fix of `dup_rule`, and checks the file it opens. */
    private fun assertGoToRuleOpens(
        packageName: String,
        inSecondRoot: Boolean,
    ) {
        val simpleName = packageName.substringAfterLast('.').uppercase() + "1"
        myFixture.configureFromTempProjectFile("${packageName.replace('.', '/')}/$simpleName.java")
        myFixture.checkedHighlighting()
        val fix = myFixture.getAllQuickFixes().single {
            it.text == ArchUnitLensBundle.message("quickfix.goto.name", "ArchitectureTest.dup_rule")
        }
        myFixture.launchAction(fix)
        UIUtil.dispatchAllInvocationEvents()
        val opened = FileEditorManager.getInstance(project).selectedEditor?.file
        assertEquals("ArchitectureTest.java", opened?.name)
        assertEquals(packageName, inSecondRoot, "second-module-src" in opened!!.path)
    }

    private fun duplicatedTestClass(
        packageName: String,
        condition: String = "beInterfaces",
    ): String = """
        package ev.dup;

        import com.tngtech.archunit.junit.AnalyzeClasses;
        import com.tngtech.archunit.junit.ArchTest;
        import com.tngtech.archunit.lang.ArchRule;

        import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

        @AnalyzeClasses(packages = "$packageName")
        public class ArchitectureTest {
            @ArchTest
            static final ArchRule dup_rule = classes().should().$condition();
        }
    """.trimIndent()

    private fun addCase(
        name: String,
        directory: String = "ev/tests",
    ) {
        myFixture.addFileToProject("$directory/$name.java", testData("cases/$name.java"))
    }

    private fun assertWarnedPackages(
        ruleName: String,
        vararg expected: String,
    ) {
        assertEquals(ruleName, expected.toSet(), warnedPackages(ruleName))
    }

    /** The target packages whose class gets a warning from [ruleName], optionally only warnings that mention [detail]. */
    private fun warnedPackages(
        ruleName: String,
        detail: String? = null,
    ): Set<String> = TARGET_PACKAGES.filter { packageName ->
        val simpleName = packageName.substringAfterLast('.').uppercase() + "1"
        myFixture.configureFromTempProjectFile("${packageName.replace('.', '/')}/$simpleName.java")
        myFixture.checkedHighlighting().archUnitLensWarningsByRule().any { (rule, warning) ->
            rule == ruleName && (detail == null || warning.description.orEmpty().contains(detail))
        }
    }.toSet()

    private fun testData(path: String): String = Path.of("src/test/testData/executionScope/$path").toFile().readText()

    private companion object {
        val SHARED_BASE_RULES = """
            package ev.base;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            public class SharedBaseRules {
                @ArchTest
                static final ArchRule shared_base_rule = classes().should().beInterfaces();
            }
        """.trimIndent()
        val HIDING_RULES = """
            package ev.tests;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            public interface HidingRules {
                @ArchTest
                ArchRule hidden_rule = classes().should().beInterfaces();

                @ArchTest
                ArchRule visible_rule = classes().should().beEnums();

                @AnalyzeClasses(packages = "ev.target.a")
                class HidingTest extends ev.lib.CompiledMid implements HidingRules {
                }

                @AnalyzeClasses(packages = "ev.target.b")
                class InterfaceOnlyTest implements HidingRules {
                }
            }
        """.trimIndent()
        val TARGET_PACKAGES = listOf("ev.target.a", "ev.target.b", "ev.target.c")
        val NO_PATH_RULES = listOf(
            "c10_unreferenced_rule",
            "c10_unreferenced_suffix",
            "c10_unreferenced_dependency",
            "c10_abstract_base_rule",
            "c10_included_rule",
            "c10_cycle_rule",
        )
        val MUST_BE_INTERFACE: String = ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")
        val MUST_BE_ENUM: String = ArchUnitLensBundle.message("inspection.problem.class.mustBeEnum")
        val STUBS = listOf(
            "com/tngtech/archunit/junit/AnalyzeClasses.java" to "AnalyzeClasses.java",
            "com/tngtech/archunit/junit/ArchTest.java" to "ArchTest.java",
            "com/tngtech/archunit/junit/ArchTests.java" to "ArchTests.java",
            "com/tngtech/archunit/junit/ArchIgnore.java" to "ArchIgnore.java",
            "com/tngtech/archunit/junit/ArchUnitRunner.java" to "ArchUnitRunner.java",
            "org/junit/runner/RunWith.java" to "RunWith.java",
            "java/lang/Class.java" to "Class.java",
            "java/lang/annotation/Retention.java" to "Retention.java",
            "java/lang/annotation/RetentionPolicy.java" to "RetentionPolicy.java",
            "java/lang/annotation/Inherited.java" to "Inherited.java",
        )
    }
}
