package io.github.archunitlens.ui

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.module.Module
import com.intellij.openapi.project.ModuleListener
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.components.JBList
import com.intellij.util.Function
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addArchUnitStubs
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.renameModules
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withModuleDependency
import java.awt.Component
import java.awt.Container
import java.util.concurrent.TimeUnit
import javax.swing.JCheckBox
import javax.swing.JPanel

/** The Rule Overview's "current file only" list follows the module classpath of the selected file. */
class ModuleBoundaryOverviewTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = MultiModuleProjectDescriptor

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
        project.addArchUnitStubs()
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

    /** Adding and removing a module dependency changes the list for the selected file without an edit of any file. */
    fun testCurrentFileListFollowsModuleDependencyChanges() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", RULE_CLASS, test = true)
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", "package com.example.target; public class InB {}")
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", "package com.example.target; public class InC {}")
        FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, inC), true)
        val panel = ArchUnitLensRuleOverviewPanel(project, isOverviewVisible = { true })
        try {
            awaitRefresh()
            checkbox(panel).doClick()
            awaitCondition { rows(panel) == listOf(ROW) }

            FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, inB), true)
            awaitCondition { rows(panel).isEmpty() }

            project.withModuleDependency(FixtureModule.A, FixtureModule.B) {
                awaitCondition { rows(panel) == listOf(ROW) }
            }
            awaitCondition { rows(panel).isEmpty() }
        } finally {
            Disposer.dispose(panel)
        }
    }

    /**
     * After the test class's module is renamed and its old name is given to another module, a file of the renamed
     * module keeps its rule and a file of the module that took the name gets none.
     */
    fun testCurrentFileListKeepsTheModuleBoundaryAcrossModuleRenames() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", RULE_CLASS, test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", "package com.example.target; public class InA {}")
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", "package com.example.target; public class InB {}")
        FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, inA), true)
        val panel = ArchUnitLensRuleOverviewPanel(project, isOverviewVisible = { true })
        val moduleA = FixtureModule.A.module(project)
        val moduleB = FixtureModule.B.module(project)
        try {
            awaitRefresh()
            checkbox(panel).doClick()
            awaitCondition { rows(panel) == listOf(ROW) }

            project.renameModules(moduleA to "a_renamed", moduleB to FixtureModule.A.moduleName)
            awaitCondition { rows(panel) == listOf(ROW) }

            FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, inB), true)
            awaitCondition { rows(panel).isEmpty() }
            FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, inA), true)
            awaitCondition { rows(panel) == listOf(ROW) }
        } finally {
            Disposer.dispose(panel)
            project.renameModules(moduleB to FixtureModule.B.moduleName, moduleA to FixtureModule.A.moduleName)
        }
    }

    /**
     * A module event refreshes the open Overview, which collects again because the event dropped the scan, even though
     * no root or PSI change came with it. The list itself stays the same, so the new scan is what shows the refresh.
     */
    fun testOverviewRefreshesWhenAModuleIsRenamedWithoutARootsChange() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", RULE_CLASS, test = true)
        val panel = ArchUnitLensRuleOverviewPanel(project, isOverviewVisible = { true })
        try {
            awaitRefresh()
            awaitCondition { rows(panel) == listOf(ROW) }
            val scan = project.service<ArchRuleProjectService>().scanMetrics()
            awaitRefresh()
            assertSame("Nothing refreshes the Overview without an event", scan, project.service<ArchRuleProjectService>().scanMetrics())

            project.messageBus.syncPublisher(ModuleListener.TOPIC).modulesRenamed(project, emptyList(), Function<Module, String> { it.name })
            awaitCondition { project.service<ArchRuleProjectService>().scanMetrics() !== scan }
            awaitCondition { rows(panel) == listOf(ROW) }
        } finally {
            Disposer.dispose(panel)
        }
    }

    private fun rows(panel: JPanel): List<String> {
        val model = descendants(panel).filterIsInstance<JBList<*>>().single().model
        return (0 until model.size).map { model.getElementAt(it).toString() }
    }

    private fun checkbox(panel: JPanel): JCheckBox = descendants(panel).filterIsInstance<JCheckBox>().single {
        it.text == ArchUnitLensBundle.message("toolwindow.filter.currentFile")
    }

    private fun descendants(component: Component): List<Component> = listOf(component) +
        if (component is Container) component.components.flatMap(::descendants) else emptyList()

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            awaitRefresh()
            if (condition()) return
            assertTrue("Condition was not met within 10 seconds", System.nanoTime() < deadline)
            Thread.sleep(20)
        }
    }

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private companion object {
        const val ROW = "ArchitectureTest.must_be_interfaces"

        val RULE_CLASS = """
            package com.example.arch;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @AnalyzeClasses(packages = "com.example.target")
            public class ArchitectureTest {
                @ArchTest
                static final ArchRule must_be_interfaces = classes().should().beInterfaces();
            }
        """.trimIndent()
    }
}
