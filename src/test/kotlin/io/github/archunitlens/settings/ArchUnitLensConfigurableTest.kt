package io.github.archunitlens.settings

import com.intellij.openapi.components.service
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.ProjectManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.components.fields.ExpandableTextField
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import javax.swing.Box
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JTextField

/** Drives the settings page without a running IDE: the bound values, `isModified`, `apply`, and `reset` of both levels. */
class ArchUnitLensConfigurableTest : BasePlatformTestCase() {
    private val applicationState: ArchUnitLensSettingsState get() = service<ArchUnitLensSettings>().state
    private val projectState: ArchUnitLensProjectSettingsState get() = project.service<ArchUnitLensProjectSettings>().state

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
    }

    fun testPageIsTheProjectConfigurableThatThePlatformCreatesWithTheProject() {
        val ep = Configurable.PROJECT_CONFIGURABLE.getExtensions(project).single { it.id == "io.github.archunitlens.settings" }
        val configurable = ep.createConfigurable() as ArchUnitLensConfigurable
        try {
            val page = configurable.createComponent()

            assertNotNull(page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings")))
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testPageWithoutProjectEditsTheApplicationValues() {
        listOf(ArchUnitLensConfigurable(), ArchUnitLensConfigurable(ProjectManager.getInstance().defaultProject)).forEach { configurable ->
            try {
                val page = configurable.createComponent()
                assertNull(page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings")))
                assertEquals(1, page.all<JTextField>().size)
                assertFalse(configurable.isModified)

                page.familyCheckBox("settings.ruleFamily.annotations").isSelected = false
                page.exclusionField().text = " gen , build/out "
                assertTrue(configurable.isModified)
                configurable.apply()

                assertFalse(configurable.isModified)
                assertFalse(applicationState.annotationRulesEnabled)
                assertEquals("gen , build/out", applicationState.excludedPathFragments)
                assertEquals(ArchUnitLensProjectSettingsState().allValues(), projectState.allValues())

                service<ArchUnitLensSettings>().update {
                    it.annotationRulesEnabled = true
                    it.excludedPathFragments = DEFAULT_EXCLUDED_PATH_FRAGMENTS
                }
                assertTrue("The page compares with the stored values", configurable.isModified)
                configurable.reset()
                assertFalse(configurable.isModified)
                assertTrue(page.familyCheckBox("settings.ruleFamily.annotations").isSelected)
                assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, page.exclusionField().text)
            } finally {
                configurable.disposeUIResources()
            }
        }
    }

    fun testProjectSwitchDecidesWhichValuesTheFieldsEdit() {
        val configurable = ArchUnitLensConfigurable(project)
        try {
            val page = configurable.createComponent()
            val switch = page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings"))!!
            assertFalse(switch.isSelected)
            assertFalse(configurable.isModified)
            assertEquals(1, page.visible<JTextField>().size)

            page.familyCheckBox("settings.ruleFamily.dependencies").isSelected = false
            configurable.apply()
            assertFalse(applicationState.dependencyRulesEnabled)
            assertTrue(projectState.dependencyRulesEnabled)
            val applicationField = page.exclusionField()

            switch.doClick()
            assertTrue(configurable.isModified)
            assertFalse("The fields for all projects are hidden", applicationField.isVisibleOnPage())
            assertFalse("The project fields start from the values for all projects", page.familyCheckBox("settings.ruleFamily.dependencies").isSelected)
            page.familyCheckBox("settings.ruleFamily.classNaming").isSelected = false
            page.exclusionField().text = "gen"
            configurable.apply()

            assertFalse(configurable.isModified)
            assertTrue(projectState.useProjectSettings)
            assertFalse(projectState.classNamingRulesEnabled)
            assertEquals("gen", projectState.excludedPathFragments)
            assertTrue(applicationState.classNamingRulesEnabled)
            assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, applicationState.excludedPathFragments)
            assertFalse(archUnitLensSettingsFor(project).classNamingRulesEnabled)

            project.service<ArchUnitLensProjectSettings>().update { it.useProjectSettings = false }
            assertTrue(configurable.isModified)
            configurable.reset()
            assertFalse(configurable.isModified)
            assertFalse(switch.isSelected)
            assertFalse(page.familyCheckBox("settings.ruleFamily.dependencies").isSelected)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testEditsForAllProjectsAreDiscardedWhenTheSwitchHidesThem() {
        val configurable = ArchUnitLensConfigurable(project)
        try {
            val page = configurable.createComponent()
            val switch = page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings"))!!
            val applicationFields = listOf(page.familyCheckBox("settings.ruleFamily.classNaming"), page.exclusionField())
            page.familyCheckBox("settings.ruleFamily.classNaming").isSelected = false
            page.exclusionField().text = "gen"

            switch.doClick()
            assertTrue(applicationFields.none { it.isVisibleOnPage() })
            page.familyCheckBox("settings.ruleFamily.interfaces").isSelected = false
            configurable.apply()

            assertTrue("The hidden edit is not applied", applicationState.classNamingRulesEnabled)
            assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, applicationState.excludedPathFragments)
            assertFalse("The visible edit is applied", projectState.interfaceRulesEnabled)
            assertTrue(projectState.useProjectSettings)
            assertFalse(configurable.isModified)

            switch.doClick()
            assertTrue("The fields for all projects show the stored values again", page.familyCheckBox("settings.ruleFamily.classNaming").isSelected)
            assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, page.exclusionField().text)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testProjectEditsAreDiscardedWhenTheSwitchIsTurnedOffBeforeApply() {
        val configurable = ArchUnitLensConfigurable(project)
        try {
            val page = configurable.createComponent()
            val switch = page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings"))!!
            switch.doClick()
            page.familyCheckBox("settings.ruleFamily.dependencies").isSelected = false
            page.exclusionField().text = "gen"

            switch.doClick()
            assertFalse("Hidden project edits leave nothing to apply", configurable.isModified)
            page.familyCheckBox("settings.ruleFamily.annotations").isSelected = false
            configurable.apply()

            assertFalse("The visible edit is applied", applicationState.annotationRulesEnabled)
            assertEquals("Nothing is stored for the project", ArchUnitLensProjectSettingsState().allValues(), projectState.allValues())
            assertTrue(applicationState.dependencyRulesEnabled)
            assertFalse(configurable.isModified)

            switch.doClick()
            assertTrue("The project fields show the stored values again", page.familyCheckBox("settings.ruleFamily.dependencies").isSelected)
            assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, page.exclusionField().text)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testFirstOptInStartsFromTheValuesForAllProjects() {
        service<ArchUnitLensSettings>().update {
            it.dependencyRulesEnabled = false
            it.excludedPathFragments = "gen,out"
        }
        val holdingBefore = archUnitLensSettingsFor(project).ruleValues()
        val configurable = ArchUnitLensConfigurable(project)
        try {
            val page = configurable.createComponent()
            page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings"))!!.doClick()

            assertFalse(page.familyCheckBox("settings.ruleFamily.dependencies").isSelected)
            assertTrue(page.familyCheckBox("settings.ruleFamily.annotations").isSelected)
            assertEquals("gen,out", page.exclusionField().text)
            configurable.apply()

            assertTrue(projectState.useProjectSettings)
            assertFalse(projectState.dependencyRulesEnabled)
            assertEquals("gen,out", projectState.excludedPathFragments)
            assertEquals("Opting in alone changes no value that holds", holdingBefore, archUnitLensSettingsFor(project).ruleValues())
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testOptInKeepsTheValuesTheProjectAlreadyHas() {
        service<ArchUnitLensSettings>().update { it.dependencyRulesEnabled = false }
        project.service<ArchUnitLensProjectSettings>().update {
            it.interfaceRulesEnabled = false
            it.excludedPathFragments = "own"
        }
        val configurable = ArchUnitLensConfigurable(project)
        try {
            val page = configurable.createComponent()
            page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings"))!!.doClick()

            assertTrue("Not prefilled from the values for all projects", page.familyCheckBox("settings.ruleFamily.dependencies").isSelected)
            assertFalse(page.familyCheckBox("settings.ruleFamily.interfaces").isSelected)
            assertEquals("own", page.exclusionField().text)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testFirstOptInWritesNothingWhenTheSwitchIsTurnedOffAgain() {
        service<ArchUnitLensSettings>().update { it.dependencyRulesEnabled = false }
        val configurable = ArchUnitLensConfigurable(project)
        try {
            val page = configurable.createComponent()
            val switch = page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings"))!!
            switch.doClick()
            assertFalse("The project fields are prefilled", page.familyCheckBox("settings.ruleFamily.dependencies").isSelected)
            assertTrue(configurable.isModified)

            switch.doClick()
            assertFalse(configurable.isModified)
            configurable.apply()

            assertEquals(ArchUnitLensProjectSettingsState().allValues(), projectState.allValues())
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testDisplayValuesApplyToAllProjectsAndKeepTheirPlaceWithEitherSwitchPosition() {
        val configurable = ArchUnitLensConfigurable(project)
        try {
            val page = configurable.createComponent()
            page.checkBoxOrNull(ArchUnitLensBundle.message("settings.project.useProjectSettings"))!!.doClick()
            page.checkBoxOrNull(ArchUnitLensBundle.message("settings.overview.showUnsupported"))!!.isSelected = false
            page.checkBoxOrNull(ArchUnitLensBundle.message("settings.overview.showUnconfirmed"))!!.isSelected = false
            page.checkBoxOrNull(ArchUnitLensBundle.message("settings.ruleFiles.showStatus"))!!.isSelected = false
            page.checkBoxOrNull(ArchUnitLensBundle.message("settings.javaFiles.showEvaluationStatus"))!!.isSelected = false
            configurable.apply()

            assertFalse(applicationState.showUnsupportedRulesInOverview)
            assertFalse(applicationState.showUnconfirmedRulesInOverview)
            assertFalse(applicationState.showRuleStatusInRuleFiles)
            assertFalse(applicationState.showEvaluationStatusBanner)
            assertTrue(projectState.useProjectSettings)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testContentStaysAtTheTopOfATallerPageWithoutFiller() {
        listOf(ArchUnitLensConfigurable(), ArchUnitLensConfigurable(project)).forEach { configurable ->
            try {
                val page = configurable.createComponent()
                val width = page.preferredSize.width
                // Comments wrap to the laid-out width, so the preferred height is read again after the first layout.
                page.size = Dimension(width, page.preferredSize.height)
                page.layoutAll()
                page.size = Dimension(width, page.preferredSize.height)
                page.layoutAll()
                val atPreferredHeight = page.visible<JComponent>().map { it.y }
                page.size = Dimension(width, page.preferredSize.height + 600)
                page.layoutAll()

                assertEquals(atPreferredHeight, page.visible<JComponent>().map { it.y })
                assertTrue(page.visible<JComponent>().minOf { it.y } <= page.insets.top + TOP_GAP_LIMIT)
                assertTrue(page.all<Component>().none { it is Box.Filler })
            } finally {
                configurable.disposeUIResources()
            }
        }
    }

    fun testExclusionFieldIsExpandableAndKeepsTheCommaSeparatedValue() {
        service<ArchUnitLensSettings>().update { it.excludedPathFragments = "gen,build/generated" }
        val configurable = ArchUnitLensConfigurable()
        try {
            val field = configurable.createComponent().exclusionField()

            assertTrue(field is ExpandableTextField)
            assertEquals("gen,build/generated", field.text)
        } finally {
            configurable.disposeUIResources()
        }
    }

    private fun Component.familyCheckBox(key: String): JCheckBox = visible<JCheckBox>().single { it.text == ArchUnitLensBundle.message(key) }

    private fun Component.checkBoxOrNull(text: String): JCheckBox? = all<JCheckBox>().singleOrNull { it.text == text }

    private fun Component.exclusionField(): JTextField = visible<JTextField>().single()

    private inline fun <reified T : Component> Component.all(): List<T> = descendants().filterIsInstance<T>()

    /** Components shown on the page: visible themselves and below visible parents up to the page. */
    private inline fun <reified T : Component> Component.visible(): List<T> = all<T>().filter { it.isVisibleOnPage() }

    private fun Component.isVisibleOnPage(): Boolean = generateSequence(this) { it.parent }.all { it.isVisible }

    private fun Component.descendants(): List<Component> = listOf(this) + ((this as? Container)?.components?.flatMap { it.descendants() } ?: emptyList())

    private fun Component.layoutAll() {
        (this as? Container)?.let { container ->
            container.doLayout()
            container.components.forEach { it.layoutAll() }
        }
    }

    private companion object {
        /** Room for the platform's top inset of a settings page; a centered page would start hundreds of pixels lower. */
        const val TOP_GAP_LIMIT = 20
    }
}

private fun ArchUnitLensProjectSettingsState.allValues(): List<Any> = listOf(
    useProjectSettings,
    classNamingRulesEnabled,
    dependencyRulesEnabled,
    annotationRulesEnabled,
    interfaceRulesEnabled,
    memberDeclarationRulesEnabled,
    excludedPathFragments,
)
