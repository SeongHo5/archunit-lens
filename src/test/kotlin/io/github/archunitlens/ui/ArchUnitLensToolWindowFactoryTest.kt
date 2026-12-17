package io.github.archunitlens.ui

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.settings.ArchUnitLensConfigurable
import io.github.archunitlens.settings.ArchUnitLensProjectSettings
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.awt.event.HierarchyEvent
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JCheckBox
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.Timer

class ArchUnitLensToolWindowFactoryTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
    }

    fun testSettingsApplyRefreshesExistingPanelsWithoutSourceEditAndSynchronizesFilters() {
        val settings = service<ArchUnitLensSettings>()
        addOverviewRule()
        val first = ArchUnitLensRuleOverviewPanel(project)
        val second = ArchUnitLensRuleOverviewPanel(project)
        val configurable = ArchUnitLensConfigurable()
        try {
            awaitRefresh()
            assertEquals(1, ruleCount(first))
            assertEquals(1, ruleCount(second))
            val component = configurable.createComponent() as JPanel
            component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.overview.showSupported")
            }.isSelected = false
            component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.overview.showDiagnostics")
            }.isSelected = false
            val metrics = project.service<ArchRuleProjectService>().scanMetrics()

            configurable.apply()
            awaitRefresh()

            assertEquals(0, ruleCount(first))
            assertEquals(0, ruleCount(second))
            assertFalse(overviewFilterSelected(first, "supported"))
            assertFalse(overviewFilterSelected(second, "diagnostics"))
            assertEquals(metrics, project.service<ArchRuleProjectService>().scanMetrics())

            // A stale value of a panel must not overwrite unrelated preferences when another filter is clicked: the
            // stored values change without a published change, so both panels still show them as off.
            settings.state.showSupportedRulesInOverview = true
            settings.state.showDiagnosticsInOverview = true
            clickOverviewFilter(second, "unsupported")
            awaitRefresh()

            assertTrue(settings.state.showSupportedRulesInOverview)
            assertTrue(settings.state.showDiagnosticsInOverview)
            assertFalse(settings.state.showUnsupportedRulesInOverview)
            assertFalse(overviewFilterSelected(first, "unsupported"))
            assertTrue("the published change updates every panel", overviewFilterSelected(first, "supported"))
            assertEquals(1, ruleCount(first))
            clickOverviewFilter(second, "unconfirmed")
            awaitRefresh()
            assertFalse(settings.state.showUnconfirmedRulesInOverview)
            assertFalse(overviewFilterSelected(first, "unconfirmed"))
            assertFalse("another filter keeps its value", settings.state.showUnsupportedRulesInOverview)

            clickOverviewFilter(first, "supported")
            awaitRefresh()
            assertEquals(0, ruleCount(first))
            assertEquals(0, ruleCount(second))
            assertFalse(overviewFilterSelected(second, "supported"))

            clickOverviewFilter(first, "supported")
            awaitRefresh()
            assertEquals(1, ruleCount(first))
            assertEquals(1, ruleCount(second))
            assertTrue(overviewFilterSelected(second, "supported"))
        } finally {
            Disposer.dispose(first)
            Disposer.dispose(second)
            configurable.disposeUIResources()
        }
    }

    fun testSettingsApplyRefreshesScanExclusionsAndDisposedPanelsStopListening() {
        val settings = service<ArchUnitLensSettings>()
        addOverviewRule()
        val panel = ArchUnitLensRuleOverviewPanel(project)
        val configurable = ArchUnitLensConfigurable()
        var panelDisposed = false
        try {
            awaitRefresh()
            assertEquals(1, ruleCount(panel))
            val component = configurable.createComponent() as JPanel
            component.components.filterIsInstance<JTextField>().single().text = "src/test/java"

            configurable.apply()
            awaitRefresh()

            assertEquals(0, ruleCount(panel))
            Disposer.dispose(panel)
            panelDisposed = true
            component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.overview.showSupported")
            }.isSelected = false
            configurable.apply()
            awaitRefresh()
            assertTrue("a disposed panel keeps its value", overviewFilterSelected(panel, "supported"))
        } finally {
            if (!panelDisposed) Disposer.dispose(panel)
            configurable.disposeUIResources()
        }
    }

    fun testProjectSettingsApplyRefreshesExistingPanelsWithoutSourceEdit() {
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
        val projectSettings = project.service<ArchUnitLensProjectSettings>()
        addOverviewRule()
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitRefresh()
            assertEquals(1, ruleCount(panel))

            projectSettings.update {
                it.useProjectSettings = true
                it.excludedPathFragments = "src/test/java"
            }
            awaitRefresh()
            assertEquals(0, ruleCount(panel))

            service<ArchUnitLensSettings>().update { it.excludedPathFragments = "" }
            awaitRefresh()
            assertEquals("Application exclusions do not hold for the project", 0, ruleCount(panel))

            projectSettings.update { it.excludedPathFragments = "generated" }
            awaitRefresh()
            assertEquals(1, ruleCount(panel))

            projectSettings.update { it.excludedPathFragments = "src/test/java" }
            awaitRefresh()
            assertEquals(0, ruleCount(panel))
            projectSettings.update { it.useProjectSettings = false }
            awaitRefresh()
            assertEquals(1, ruleCount(panel))
        } finally {
            Disposer.dispose(panel)
        }
    }

    fun testOverviewShowsExcludedCandidateCountWhenScanExclusionsHideEveryRule() {
        val settings = service<ArchUnitLensSettings>()
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/lang/syntax/ArchRuleDefinition.java",
            testData("stubs/settingsRefresh/ArchRuleDefinition.java"),
        )
        myFixture.addFileToProject(
            "src/test/java/generated/ArchitectureRules.java",
            testData("archrules/classSuffixQuickFix.java"),
        )
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitRefresh()
            assertEquals(0, ruleCount(panel))
            assertTrue(detailsText(panel).lines().contains(ArchUnitLensBundle.message("overview.scan.excluded", 1, 0, 1)))

            settings.update { it.excludedPathFragments = "" }
            awaitRefresh()

            assertEquals(1, ruleCount(panel))
        } finally {
            Disposer.dispose(panel)
        }
    }

    fun testCurrentFileOverviewFollowsSelectedJavaEditorWithoutManualRefresh() {
        withEditorSelectionOverview { panel, first, second ->
            clickOverviewFilter(panel, "currentFile")
            awaitRefresh()
            assertEquals(listOf("package_a_rule"), ruleNames(panel))
            assertCurrentPackage(panel, "com.example.a")

            selectEditor(second)
            awaitRefresh()

            assertEquals(listOf("package_b_rule"), ruleNames(panel))
            assertCurrentPackage(panel, "com.example.b")
            assertEquals(second, FileEditorManager.getInstance(project).selectedFiles.single())
            assertTrue(first.isValid)
        }
    }

    fun testRapidJavaEditorSwitchesInvalidateEveryPreviousRefreshIncludingReturnToSameFile() {
        withEditorSelectionOverview { panel, first, second ->
            clickOverviewFilter(panel, "currentFile")
            awaitRefresh()
            val generation = refreshGeneration(panel)

            // Keep all switches in the same EDT event so previous callbacks cannot run between them.
            selectEditor(second)
            selectEditor(first)
            assertEquals(generation + 2, refreshGeneration(panel))
            awaitRefresh()

            assertEquals(listOf("package_a_rule"), ruleNames(panel))
            assertCurrentPackage(panel, "com.example.a")
        }
    }

    fun testCurrentFileOverviewUsesAllRulesWithoutJavaEditorAndClearsPreviousPackage() {
        withEditorSelectionOverview { panel, first, _ ->
            val notes = myFixture.addFileToProject(
                "notes.txt",
                testData("javaSources/editorSelectionOverview/notes.txt"),
            ).virtualFile
            clickOverviewFilter(panel, "currentFile")
            awaitRefresh()
            assertEquals(listOf("package_a_rule"), ruleNames(panel))

            selectEditor(notes)
            awaitRefresh()
            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))
            assertCurrentPackage(panel, null)

            selectEditor(first)
            awaitRefresh()
            assertEquals(listOf("package_a_rule"), ruleNames(panel))
            FileEditorManager.getInstance(project).openFiles.forEach {
                FileEditorManager.getInstance(project).closeFile(it)
            }
            awaitRefresh()

            assertEmpty(FileEditorManager.getInstance(project).selectedFiles.toList())
            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))
            assertCurrentPackage(panel, null)
        }
    }

    fun testEditorSwitchDoesNotRefreshWhenCurrentFileFilterIsOff() {
        withEditorSelectionOverview { panel, first, second ->
            val changes = observeOverviewTree(panel, structuralOnly = false)
            val generation = refreshGeneration(panel)
            val metrics = project.service<ArchRuleProjectService>().scanMetrics()

            selectEditor(second)
            selectEditor(first)
            awaitRefresh()

            assertEquals(generation, refreshGeneration(panel))
            assertEquals(0, changes())
            assertEquals(metrics, project.service<ArchRuleProjectService>().scanMetrics())
            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))
        }
    }

    fun testDisposedCurrentFileOverviewStopsFollowingEditorSelection() {
        withEditorSelectionOverview { panel, _, second ->
            clickOverviewFilter(panel, "currentFile")
            awaitRefresh()
            Disposer.dispose(panel)
            val generation = refreshGeneration(panel)
            val changes = observeOverviewTree(panel, structuralOnly = false)

            selectEditor(second)
            awaitRefresh()

            assertEquals(generation, refreshGeneration(panel))
            assertEquals(0, changes())
            assertEquals(listOf("package_a_rule"), ruleNames(panel))
        }
    }

    fun testRefreshKeepsSelectedRuleAndSelectsFirstRuleOnlyWhenSelectedRuleDisappears() {
        withEditorSelectionOverview { panel, _, _ ->
            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))
            assertEquals("package_a_rule", selectedRuleName(panel))

            selectOverviewRule(panel, 1)
            assertTrue(detailsText(panel).contains("package_b_rule"))
            refreshOverview(panel)
            awaitRefresh()

            assertEquals("package_b_rule", selectedRuleName(panel))
            assertTrue(detailsText(panel).contains("package_b_rule"))

            editRuleFile { it.replace("package_b_rule", "package_c_rule") }
            refreshOverview(panel)
            awaitRefresh()

            assertEquals(listOf("package_a_rule", "package_c_rule"), ruleNames(panel))
            assertEquals("package_a_rule", selectedRuleName(panel))
            assertTrue(detailsText(panel).contains("package_a_rule"))
        }
    }

    fun testRuleFileEditWhileOverviewIsVisibleUpdatesListAndDetailsWithoutRefresh() {
        var visible = true
        withEditorSelectionOverview(
            createPanel = { ArchUnitLensRuleOverviewPanel(project, isOverviewVisible = { visible }) },
        ) { panel, _, _ ->
            selectOverviewRule(panel, 1)
            assertTrue(detailsText(panel).contains("haveSimpleNameEndingWith(Repository)"))

            editRuleFile { it.replace("package_a_rule", "package_x_rule").replace("\"Repository\"", "\"Dao\"") }
            awaitCondition { ruleNames(panel) == listOf("package_b_rule", "package_x_rule") }

            assertEquals("package_b_rule", selectedRuleName(panel))
            assertTrue(detailsText(panel).contains("haveSimpleNameEndingWith(Dao)"))

            visible = false
            val generation = refreshGeneration(panel)
            editRuleFile { it.replace("\"Dao\"", "\"Gateway\"") }
            awaitRefresh()

            assertFalse(sourceChangeRefreshScheduled(panel))
            assertEquals(generation, refreshGeneration(panel))
            assertTrue(detailsText(panel).contains("haveSimpleNameEndingWith(Dao)"))

            visible = true
            panel.dispatchEvent(
                HierarchyEvent(panel, HierarchyEvent.HIERARCHY_CHANGED, panel, null, HierarchyEvent.SHOWING_CHANGED.toLong()),
            )
            awaitRefresh()

            assertEquals("package_b_rule", selectedRuleName(panel))
            assertTrue(detailsText(panel).contains("haveSimpleNameEndingWith(Gateway)"))
        }
    }

    fun testSourceEditThatKeepsRulesUnchangedKeepsListRowsAndDetailsCaret() {
        withEditorSelectionOverview(
            createPanel = { ArchUnitLensRuleOverviewPanel(project, isOverviewVisible = { true }) },
        ) { panel, _, _ ->
            selectOverviewRule(panel, 1)
            overviewDetails(panel).caretPosition = 10
            val structuralChanges = observeOverviewTree(panel, structuralOnly = true)
            val generation = refreshGeneration(panel)

            editRuleFile { "$it\n// unrelated comment\n" }
            awaitCondition { refreshGeneration(panel) > generation }
            awaitRefresh()

            assertEquals(0, structuralChanges())
            assertEquals("package_b_rule", selectedRuleName(panel))
            assertEquals(10, overviewDetails(panel).caretPosition)

            val changedGeneration = refreshGeneration(panel)
            editRuleFile { it.replace("\"Repository\"", "\"Dao\"") }
            awaitCondition { refreshGeneration(panel) > changedGeneration }
            awaitRefresh()

            assertTrue(detailsText(panel).contains("haveSimpleNameEndingWith(Dao)"))
            assertEquals(0, overviewDetails(panel).caretPosition)
        }
    }

    fun testDisposedOverviewIgnoresRuleFileEdits() {
        val reads = AtomicInteger()
        withEditorSelectionOverview(
            createPanel = {
                ArchUnitLensRuleOverviewPanel(
                    project,
                    readDiscoveries = { currentFile ->
                        reads.incrementAndGet()
                        val service = project.service<ArchRuleProjectService>()
                        if (currentFile == null) service.discoverySnapshot() else service.discoverySnapshot(currentFile.file, currentFile.packageName)
                    },
                    isOverviewVisible = { true },
                )
            },
        ) { panel, _, _ ->
            editRuleFile { it.replace("\"Repository\"", "\"Dao\"") }
            awaitCondition { reads.get() == 2 }
            assertTrue(detailsText(panel).contains("package_a_rule"))

            Disposer.dispose(panel)
            val generation = refreshGeneration(panel)
            editRuleFile { it.replace("\"Dao\"", "\"Gateway\"") }
            awaitRefresh()

            assertFalse(sourceChangeRefreshScheduled(panel))
            assertEquals(generation, refreshGeneration(panel))
            assertEquals(2, reads.get())
        }
    }

    fun testSearchByRuleFileNameUsesDiscoveredSourceFile() {
        withEditorSelectionOverview { panel, _, _ ->
            overviewSearchField(panel).text = "TargetA.java"
            awaitCondition { ruleNames(panel).isEmpty() }

            overviewSearchField(panel).text = "architecturerules.java"
            awaitCondition { ruleNames(panel).isNotEmpty() }

            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))
            assertTrue(detailsText(panel).contains(ArchUnitLensBundle.message("overview.source", "ArchitectureRules.java")))
        }
    }

    fun testSearchAndDisplayFilterChangesReFilterWithoutReadingDiscoveriesAgain() {
        val reads = AtomicInteger()
        withEditorSelectionOverview(
            createPanel = {
                ArchUnitLensRuleOverviewPanel(
                    project,
                    readDiscoveries = { currentFile ->
                        reads.incrementAndGet()
                        val service = project.service<ArchRuleProjectService>()
                        if (currentFile == null) service.discoverySnapshot() else service.discoverySnapshot(currentFile.file, currentFile.packageName)
                    },
                )
            },
        ) { panel, _, _ ->
            assertEquals(1, reads.get())
            assertEquals(listOf("package_a_rule", "package_b_rule"), ruleNames(panel))

            overviewSearchField(panel).text = "resideInPackages(com.example.b..)"
            awaitCondition { ruleNames(panel) == listOf("package_b_rule") }
            assertTrue(detailsText(panel).contains("package_b_rule"))

            clickOverviewFilter(panel, "supported")
            awaitRefresh()
            assertEmpty(ruleNames(panel))

            clickOverviewFilter(panel, "supported")
            awaitRefresh()
            assertEquals(listOf("package_b_rule"), ruleNames(panel))
            assertEquals(1, reads.get())

            refreshOverview(panel)
            awaitRefresh()
            assertEquals(2, reads.get())
            assertEquals(listOf("package_b_rule"), ruleNames(panel))
        }
    }

    private fun withEditorSelectionOverview(
        createPanel: () -> ArchUnitLensRuleOverviewPanel = { ArchUnitLensRuleOverviewPanel(project) },
        action: (ArchUnitLensRuleOverviewPanel, VirtualFile, VirtualFile) -> Unit,
    ) {
        val settings = service<ArchUnitLensSettings>()
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/lang/syntax/ArchRuleDefinition.java",
            testData("stubs/settingsRefresh/ArchRuleDefinition.java"),
        )
        myFixture.addFileToProject(
            "src/test/java/ArchitectureRules.java",
            testData("archrules/editorSelectionOverview.java"),
        )
        val first = myFixture.addFileToProject(
            "src/main/java/com/example/a/TargetA.java",
            testData("javaSources/editorSelectionOverview/TargetA.java"),
        ).virtualFile
        val second = myFixture.addFileToProject(
            "src/main/java/com/example/b/TargetB.java",
            testData("javaSources/editorSelectionOverview/TargetB.java"),
        ).virtualFile
        selectEditor(first)
        // The parent disposes the panel unless the action already did.
        val panelParent = Disposer.newDisposable()
        val panel = createPanel()
        Disposer.register(panelParent, panel)
        try {
            awaitRefresh()
            action(panel, first, second)
        } finally {
            Disposer.dispose(panelParent)
        }
    }

    private fun selectEditor(file: VirtualFile) {
        FileEditorManager.getInstance(project).openTextEditor(OpenFileDescriptor(project, file), true)
    }

    private fun ruleNames(panel: JPanel): List<String> = overviewRuleRows(panel).map(::memberOfRow)

    /** The member name of a row of the fixtures' rule class, whose rows are shown as `ArchitectureRules.member`. */
    private fun memberOfRow(row: String): String {
        assertTrue("Row '$row' does not name the rule class", row.startsWith("ArchitectureRules."))
        return row.removePrefix("ArchitectureRules.")
    }

    private fun assertCurrentPackage(panel: JPanel, packageName: String?) {
        val expected = packageName?.let { ArchUnitLensBundle.message("overview.currentPackage", it) }
            ?: ArchUnitLensBundle.message("overview.currentPackage.none")
        assertTrue(overviewDetailsText(panel).contains(expected))
    }

    private fun detailsText(panel: JPanel): String = overviewDetailsText(panel)

    private fun selectedRuleName(panel: JPanel): String? = selectedOverviewRule(panel)?.let(::memberOfRow)

    private fun editRuleFile(transform: (String) -> String) {
        val file = requireNotNull(myFixture.findFileInTempDir("src/test/java/ArchitectureRules.java"))
        val document = requireNotNull(FileDocumentManager.getInstance().getDocument(file))
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(transform(document.text))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            awaitRefresh()
            if (condition()) return
            assertTrue("Condition was not met within 10 seconds", System.nanoTime() < deadline)
            Thread.sleep(20)
        }
    }

    private fun refreshGeneration(panel: JPanel): Int = panel.javaClass.getDeclaredField("refreshGeneration").let {
        it.isAccessible = true
        it.getInt(panel)
    }

    private fun sourceChangeRefreshScheduled(panel: JPanel): Boolean = panel.javaClass
        .getDeclaredField("sourceChangeDebounceTimer")
        .let {
            it.isAccessible = true
            (it.get(panel) as Timer).isRunning
        }

    private fun addOverviewRule() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/lang/syntax/ArchRuleDefinition.java",
            testData("stubs/settingsRefresh/ArchRuleDefinition.java"),
        )
        myFixture.addFileToProject(
            "src/test/java/ArchitectureRules.java",
            testData("archrules/classSuffixQuickFix.java"),
        )
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private fun ruleCount(panel: JPanel): Int = overviewRuleCount(panel)

    fun testFactoryInheritsPlatformDefaultsWithoutCompatibilityBridges() {
        assertEquals(
            setOf("createToolWindowContent"),
            ArchUnitLensToolWindowFactory::class.java.declaredMethods.map { it.name }.toSet(),
        )
    }

    fun testOverviewPanelDoesNotRetainApplicationSettingsService() {
        val panelClass = Class.forName("io.github.archunitlens.ui.ArchUnitLensRuleOverviewPanel")

        assertFalse(
            panelClass.declaredFields.any {
                ArchUnitLensSettings::class.java.isAssignableFrom(it.type)
            },
        )
    }

    fun testCurrentJavaPackageReadsPsiInsideReadAction() {
        val file = myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                package com.example;

                class ArchitectureRules {
                }
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        val panelParent = Disposer.newDisposable()
        val panel = ArchUnitLensRuleOverviewPanel(project)
        Disposer.register(panelParent, panel)
        try {
            // The overview reads the package of the selected file in its non-blocking read action on a pooled thread.
            clickOverviewFilter(panel, "currentFile")
            awaitRefresh()

            assertCurrentPackage(panel, "com.example")
        } finally {
            Disposer.dispose(panelParent)
        }
    }
}
