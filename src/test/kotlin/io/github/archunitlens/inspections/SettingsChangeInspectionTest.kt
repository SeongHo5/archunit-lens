package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.openapi.components.service
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.settings.ArchUnitLensConfigurable
import io.github.archunitlens.settings.ArchUnitLensProjectSettings
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import javax.swing.JCheckBox
import javax.swing.JPanel
import javax.swing.JTextField

/** A settings change decides which rules warn in the open files, without an edit of their source. */
class SettingsChangeInspectionTest : ArchRuleInspectionTestCase() {
    fun testSettingsApplyRestartsActiveDiagnosticsWithoutSourceEdit() {
        val configurable = ArchUnitLensConfigurable()
        try {
            addArchitectureRulesFixture("controllerSuffix")
            configureJavaFixture("UserApi.java", "javaSources/settingsRefresh/UserApi.java")
            assertEquals(1, warningHighlights().size)
            val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
            assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
            val sourceStamp = myFixture.file.modificationStamp
            val component = configurable.createComponent() as JPanel
            val naming = component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.ruleFamily.classNaming")
            }

            naming.isSelected = false
            configurable.apply()

            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertTrue(warningHighlights().isEmpty())
            assertEquals(sourceStamp, myFixture.file.modificationStamp)

            naming.isSelected = true
            configurable.apply()
            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertEquals(1, warningHighlights().size)

            component.components.filterIsInstance<JTextField>().single().text = "src/test/java"
            configurable.apply()
            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertTrue(warningHighlights().isEmpty())
            assertEquals(sourceStamp, myFixture.file.modificationStamp)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testProjectSettingsApplyRestartsActiveDiagnosticsWithoutSourceEdit() {
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
        val projectSettings = project.service<ArchUnitLensProjectSettings>()
        addArchitectureRulesFixture("controllerSuffix")
        configureJavaFixture("UserApi.java", "javaSources/settingsRefresh/UserApi.java")
        assertEquals(1, warningHighlights().size)
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
        val sourceStamp = myFixture.file.modificationStamp

        projectSettings.update { it.classNamingRulesEnabled = false }
        assertTrue("Project values that do not hold do not restart", daemon.isAllAnalysisFinished(myFixture.file))

        projectSettings.update { it.useProjectSettings = true }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertTrue(warningHighlights().isEmpty())

        service<ArchUnitLensSettings>().update { it.classNamingRulesEnabled = false }
        assertTrue("Application values do not hold for the project", daemon.isAllAnalysisFinished(myFixture.file))

        projectSettings.update {
            it.classNamingRulesEnabled = true
            it.excludedPathFragments = "src/test/java"
        }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertTrue(warningHighlights().isEmpty())

        projectSettings.update { it.excludedPathFragments = "generated" }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(1, warningHighlights().size)

        projectSettings.update { it.useProjectSettings = false }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertTrue(warningHighlights().isEmpty())
        assertEquals(sourceStamp, myFixture.file.modificationStamp)
    }

    fun testPresentationSettingsApplyDoesNotRestartActiveDiagnostics() {
        val configurable = ArchUnitLensConfigurable()
        try {
            configureJavaFixture("Plain.java", "javaSources/settingsRefresh/Plain.java")
            warningHighlights()
            val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
            assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
            val component = configurable.createComponent() as JPanel
            component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.overview.showDiagnostics")
            }.isSelected = false
            component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.overview.showSupported")
            }.isSelected = false

            configurable.apply()

            assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testSettingsCanDisableDependencyRuleWarnings() {
        addArchitectureRulesFixture("packageDependencyBan")
        myFixture.addTestDataSources("stubs/dependencyReferences")
        val state = service<ArchUnitLensSettings>().state
        val original = state.dependencyRulesEnabled
        val orderService = testData("javaSources/packageDependencyBan/fieldType/OrderService.java")
        try {
            state.dependencyRulesEnabled = true
            myFixture.configureByText("OrderService.java", orderService)
            assertTrue(warningDescriptions().any { it.startsWith(problemMessage("domain_should_not_depend_on_infrastructure")) })

            state.dependencyRulesEnabled = false
            myFixture.configureByText("OrderService.java", orderService)

            assertTrue(warningDescriptions().isEmpty())
        } finally {
            state.dependencyRulesEnabled = original
        }
    }

    fun testClassConventionRequiresEveryLeafFamilySetting() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Mapper.java",
            "package com.example; public @interface Mapper {}",
        )
        addArchitectureRulesFixture("classConventionMapper")
        configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")
        val state = service<ArchUnitLensSettings>().state
        val originalNaming = state.classNamingRulesEnabled
        val originalAnnotations = state.annotationRulesEnabled
        val originalInterfaces = state.interfaceRulesEnabled
        try {
            state.classNamingRulesEnabled = true
            state.annotationRulesEnabled = true
            state.interfaceRulesEnabled = true
            assertEquals(3, warningDescriptions().size)
            listOf<(Boolean) -> Unit>(
                { state.classNamingRulesEnabled = it },
                { state.annotationRulesEnabled = it },
                { state.interfaceRulesEnabled = it },
            ).forEach { setEnabled ->
                setEnabled(false)
                configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")
                assertTrue(warningDescriptions().isEmpty())
                setEnabled(true)
                configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")
            }
        } finally {
            state.classNamingRulesEnabled = originalNaming
            state.annotationRulesEnabled = originalAnnotations
            state.interfaceRulesEnabled = originalInterfaces
        }
    }
}
