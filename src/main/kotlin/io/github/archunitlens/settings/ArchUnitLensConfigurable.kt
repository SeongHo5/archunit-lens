package io.github.archunitlens.settings

import com.intellij.openapi.components.service
import com.intellij.openapi.options.Configurable
import io.github.archunitlens.ArchUnitLensBundle
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import javax.swing.JCheckBox
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField

/**
 * Settings page for the first ArchUnit Lens inspection and overview preferences.
 */
class ArchUnitLensConfigurable : Configurable {
    private var panel: JPanel? = null
    private lateinit var classNamingRules: JCheckBox
    private lateinit var dependencyRules: JCheckBox
    private lateinit var annotationRules: JCheckBox
    private lateinit var interfaceRules: JCheckBox
    private lateinit var memberDeclarationRules: JCheckBox
    private lateinit var showSupported: JCheckBox
    private lateinit var showUnsupported: JCheckBox
    private lateinit var showUnconfirmed: JCheckBox
    private lateinit var showDiagnostics: JCheckBox
    private lateinit var ruleFileStatus: JCheckBox
    private lateinit var excludedPaths: JTextField

    override fun getDisplayName(): String = ArchUnitLensBundle.message("settings.display.name")

    override fun createComponent(): JComponent {
        val root = JPanel(GridBagLayout())
        val constraints = GridBagConstraints().apply {
            anchor = GridBagConstraints.WEST
            fill = GridBagConstraints.HORIZONTAL
            weightx = 1.0
            gridx = 0
            gridy = 0
        }

        classNamingRules = JCheckBox(ArchUnitLensBundle.message("settings.ruleFamily.classNaming"))
        dependencyRules = JCheckBox(ArchUnitLensBundle.message("settings.ruleFamily.dependencies"))
        annotationRules = JCheckBox(ArchUnitLensBundle.message("settings.ruleFamily.annotations"))
        interfaceRules = JCheckBox(ArchUnitLensBundle.message("settings.ruleFamily.interfaces"))
        memberDeclarationRules = JCheckBox(ArchUnitLensBundle.message("settings.ruleFamily.memberDeclarations"))
        showSupported = JCheckBox(ArchUnitLensBundle.message("settings.overview.showSupported"))
        showUnsupported = JCheckBox(ArchUnitLensBundle.message("settings.overview.showUnsupported"))
        showUnconfirmed = JCheckBox(ArchUnitLensBundle.message("settings.overview.showUnconfirmed"))
        showDiagnostics = JCheckBox(ArchUnitLensBundle.message("settings.overview.showDiagnostics"))
        ruleFileStatus = JCheckBox(ArchUnitLensBundle.message("settings.ruleFiles.showStatus"))
        excludedPaths = JTextField()

        listOf(
            JLabel(ArchUnitLensBundle.message("settings.section.inspections")),
            classNamingRules,
            dependencyRules,
            annotationRules,
            interfaceRules,
            memberDeclarationRules,
            JLabel(ArchUnitLensBundle.message("settings.section.overview")),
            showSupported,
            showUnsupported,
            showUnconfirmed,
            showDiagnostics,
            JLabel(ArchUnitLensBundle.message("settings.section.ruleFiles")),
            ruleFileStatus,
            JLabel(ArchUnitLensBundle.message("settings.excludedPaths")),
            excludedPaths,
        ).forEach { component ->
            root.add(component, constraints)
            constraints.gridy++
        }

        panel = root
        reset()
        return root
    }

    override fun isModified(): Boolean {
        val state = service<ArchUnitLensSettings>().state
        return classNamingRules.isSelected != state.classNamingRulesEnabled ||
            dependencyRules.isSelected != state.dependencyRulesEnabled ||
            annotationRules.isSelected != state.annotationRulesEnabled ||
            interfaceRules.isSelected != state.interfaceRulesEnabled ||
            memberDeclarationRules.isSelected != state.memberDeclarationRulesEnabled ||
            showSupported.isSelected != state.showSupportedRulesInOverview ||
            showUnsupported.isSelected != state.showUnsupportedRulesInOverview ||
            showUnconfirmed.isSelected != state.showUnconfirmedRulesInOverview ||
            showDiagnostics.isSelected != state.showDiagnosticsInOverview ||
            ruleFileStatus.isSelected != state.showRuleStatusInRuleFiles ||
            excludedPaths.text.trim() != state.excludedPathFragments
    }

    override fun apply() {
        service<ArchUnitLensSettings>().update { state ->
            state.classNamingRulesEnabled = classNamingRules.isSelected
            state.dependencyRulesEnabled = dependencyRules.isSelected
            state.annotationRulesEnabled = annotationRules.isSelected
            state.interfaceRulesEnabled = interfaceRules.isSelected
            state.memberDeclarationRulesEnabled = memberDeclarationRules.isSelected
            state.showSupportedRulesInOverview = showSupported.isSelected
            state.showUnsupportedRulesInOverview = showUnsupported.isSelected
            state.showUnconfirmedRulesInOverview = showUnconfirmed.isSelected
            state.showDiagnosticsInOverview = showDiagnostics.isSelected
            state.showRuleStatusInRuleFiles = ruleFileStatus.isSelected
            state.excludedPathFragments = excludedPaths.text.trim()
        }
    }

    override fun reset() {
        val state = service<ArchUnitLensSettings>().state
        classNamingRules.isSelected = state.classNamingRulesEnabled
        dependencyRules.isSelected = state.dependencyRulesEnabled
        annotationRules.isSelected = state.annotationRulesEnabled
        interfaceRules.isSelected = state.interfaceRulesEnabled
        memberDeclarationRules.isSelected = state.memberDeclarationRulesEnabled
        showSupported.isSelected = state.showSupportedRulesInOverview
        showUnsupported.isSelected = state.showUnsupportedRulesInOverview
        showUnconfirmed.isSelected = state.showUnconfirmedRulesInOverview
        showDiagnostics.isSelected = state.showDiagnosticsInOverview
        ruleFileStatus.isSelected = state.showRuleStatusInRuleFiles
        excludedPaths.text = state.excludedPathFragments
    }

    override fun disposeUIResources() {
        panel = null
    }
}
