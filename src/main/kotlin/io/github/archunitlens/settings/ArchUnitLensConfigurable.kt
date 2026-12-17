package io.github.archunitlens.settings

import com.intellij.openapi.components.service
import com.intellij.openapi.options.BoundConfigurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogPanel
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.Cell
import com.intellij.ui.dsl.builder.LabelPosition
import com.intellij.ui.dsl.builder.MutableProperty
import com.intellij.ui.dsl.builder.Panel
import com.intellij.ui.dsl.builder.bindSelected
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.dsl.builder.selected
import com.intellij.ui.layout.not
import io.github.archunitlens.ArchUnitLensBundle
import javax.swing.JTextField
import kotlin.reflect.KMutableProperty1

/**
 * Settings page under **Settings | Tools | ArchUnit Lens**.
 *
 * It is registered as a project configurable, so the platform passes the project whose settings are open. While the
 * project switch is off, the rule family and scan exclusion fields edit the values for all projects; while it is on,
 * they edit the project's own values, and the other set of fields is hidden. For the default project behind the
 * Welcome screen and "Settings for New Projects", and without a project, the page shows only the values for all
 * projects. The Rule Overview, rule-file, and Java file display values always apply to all projects.
 */
class ArchUnitLensConfigurable(project: Project? = null) : BoundConfigurable(ArchUnitLensBundle.message("settings.display.name")) {
    private val project: Project? = project?.takeUnless { it.isDefault }

    /** Changes collected while the panel applies its modified fields, committed together by [apply]. */
    private val applicationChanges = mutableListOf<(ArchUnitLensSettingsState) -> Unit>()
    private val projectChanges = mutableListOf<(ArchUnitLensProjectSettingsState) -> Unit>()

    override fun createPanel(): DialogPanel = panel {
        val project = project
        val projectSwitch = project?.let { switchRow(it) }
        lateinit var applicationFields: RuleFields
        val applicationRules = group(ArchUnitLensBundle.message("settings.section.rules.allProjects")) {
            applicationFields = ruleRows(
                current = { service<ArchUnitLensSettings>().state },
                changes = applicationChanges,
                family = { it.application },
                exclusions = ArchUnitLensSettingsState::excludedPathFragments,
            )
        }
        if (project != null && projectSwitch != null) {
            applicationRules.visibleIf(projectSwitch.selected.not())
            lateinit var projectFields: RuleFields
            group(ArchUnitLensBundle.message("settings.section.rules.project")) {
                projectFields = ruleRows(
                    current = { project.service<ArchUnitLensProjectSettings>().state },
                    changes = projectChanges,
                    family = { it.project },
                    exclusions = ArchUnitLensProjectSettingsState::excludedPathFragments,
                )
            }.visibleIf(projectSwitch.selected)
            projectSwitch.component.addActionListener {
                switchToggled(projectSwitch.component.isSelected, project, applicationFields, projectFields)
            }
        }
        group(ArchUnitLensBundle.message("settings.section.overview")) {
            displayRow("settings.overview.showSupported", ArchUnitLensSettingsState::showSupportedRulesInOverview)
            displayRow("settings.overview.showUnsupported", ArchUnitLensSettingsState::showUnsupportedRulesInOverview)
            displayRow("settings.overview.showUnconfirmed", ArchUnitLensSettingsState::showUnconfirmedRulesInOverview)
            displayRow("settings.overview.showDiagnostics", ArchUnitLensSettingsState::showDiagnosticsInOverview)
        }
        group(ArchUnitLensBundle.message("settings.section.ruleFiles")) {
            displayRow("settings.ruleFiles.showStatus", ArchUnitLensSettingsState::showRuleStatusInRuleFiles)
        }
        group(ArchUnitLensBundle.message("settings.section.javaFiles")) {
            displayRow("settings.javaFiles.showEvaluationStatus", ArchUnitLensSettingsState::showEvaluationStatusBanner)
        }
        row {
            browserLink(ArchUnitLensBundle.message("settings.readme.link"), README_SETTINGS_URL)
        }
    }

    override fun apply() {
        applicationChanges.clear()
        projectChanges.clear()
        try {
            super.apply()
            if (applicationChanges.isNotEmpty()) {
                service<ArchUnitLensSettings>().update { state -> applicationChanges.forEach { it(state) } }
            }
            val project = project
            if (projectChanges.isNotEmpty() && project != null) {
                project.service<ArchUnitLensProjectSettings>().update { state -> projectChanges.forEach { it(state) } }
            }
        } finally {
            applicationChanges.clear()
            projectChanges.clear()
        }
    }

    private fun Panel.switchRow(project: Project): Cell<JBCheckBox> {
        lateinit var switch: Cell<JBCheckBox>
        row {
            switch = checkBox(ArchUnitLensBundle.message("settings.project.useProjectSettings"))
                .bindSelected(
                    { project.service<ArchUnitLensProjectSettings>().state.useProjectSettings },
                    { value -> projectChanges += { it.useProjectSettings = value } },
                )
                .comment(ArchUnitLensBundle.message("settings.project.useProjectSettings.comment"))
        }
        return switch
    }

    /**
     * Shows the stored values in the group that the switch now hides. Apply runs for every modified field, shown or
     * not, so an edit left in a hidden group would otherwise be written although the user no longer sees it.
     *
     * A project without values of its own starts from the applied values for all projects, so that turning the switch
     * on alone changes no result and keeps the user's scan exclusions.
     */
    private fun switchToggled(
        useProjectSettings: Boolean,
        project: Project,
        applicationFields: RuleFields,
        projectFields: RuleFields,
    ) {
        if (useProjectSettings) {
            val application = service<ArchUnitLensSettings>().state
            applicationFields.show({ it.application.get(application) }, application.excludedPathFragments)
            if (!project.service<ArchUnitLensProjectSettings>().state.hasOwnValues()) {
                projectFields.show({ it.application.get(application) }, application.excludedPathFragments)
            }
        } else {
            val own = project.service<ArchUnitLensProjectSettings>().state
            projectFields.show({ it.project.get(own) }, own.excludedPathFragments)
        }
    }

    private fun <S> Panel.ruleRows(
        current: () -> S,
        changes: MutableList<(S) -> Unit>,
        family: (RuleFamily) -> KMutableProperty1<S, Boolean>,
        exclusions: KMutableProperty1<S, String>,
    ): RuleFields {
        row { comment(ArchUnitLensBundle.message("settings.ruleFamilies.comment")) }
        val checkBoxes = RuleFamily.entries.associateWith { ruleFamily ->
            val property = family(ruleFamily)
            lateinit var checkBox: JBCheckBox
            row {
                checkBox = checkBox(ArchUnitLensBundle.message(ruleFamily.nameKey))
                    .bindSelected({ property.get(current()) }, { value -> changes += { property.set(it, value) } })
                    .comment(ArchUnitLensBundle.message(ruleFamily.commentKey))
                    .component
            }
            checkBox
        }
        lateinit var exclusionField: JTextField
        row {
            // The popup shows one entry per line; the field and the stored value stay comma-separated.
            exclusionField = expandableTextField({ text -> text.split(',').mapTo(mutableListOf(), String::trim) }, { entries -> entries.joinToString(",") })
                .label(ArchUnitLensBundle.message("settings.excludedPaths"), LabelPosition.TOP)
                .align(AlignX.FILL)
                .bind(
                    { field -> field.text.trim() },
                    { field, value -> field.text = value },
                    MutableProperty({ exclusions.get(current()) }, { value -> changes += { exclusions.set(it, value) } }),
                )
                .component
        }
        return RuleFields(checkBoxes, exclusionField)
    }

    /** The family checkboxes and the exclusion field of one group of rule values. */
    private class RuleFields(private val checkBoxes: Map<RuleFamily, JBCheckBox>, private val exclusionField: JTextField) {
        fun show(enabled: (RuleFamily) -> Boolean, exclusions: String) {
            checkBoxes.forEach { (ruleFamily, checkBox) -> checkBox.isSelected = enabled(ruleFamily) }
            exclusionField.text = exclusions
        }
    }

    private fun Panel.displayRow(nameKey: String, property: KMutableProperty1<ArchUnitLensSettingsState, Boolean>) {
        row {
            checkBox(ArchUnitLensBundle.message(nameKey))
                .bindSelected(
                    { property.get(service<ArchUnitLensSettings>().state) },
                    { value -> applicationChanges += { property.set(it, value) } },
                )
        }
    }

    private enum class RuleFamily(
        val nameKey: String,
        val commentKey: String,
        val application: KMutableProperty1<ArchUnitLensSettingsState, Boolean>,
        val project: KMutableProperty1<ArchUnitLensProjectSettingsState, Boolean>,
    ) {
        CLASS_NAMING(
            "settings.ruleFamily.classNaming",
            "settings.ruleFamily.classNaming.comment",
            ArchUnitLensSettingsState::classNamingRulesEnabled,
            ArchUnitLensProjectSettingsState::classNamingRulesEnabled,
        ),
        DEPENDENCIES(
            "settings.ruleFamily.dependencies",
            "settings.ruleFamily.dependencies.comment",
            ArchUnitLensSettingsState::dependencyRulesEnabled,
            ArchUnitLensProjectSettingsState::dependencyRulesEnabled,
        ),
        ANNOTATIONS(
            "settings.ruleFamily.annotations",
            "settings.ruleFamily.annotations.comment",
            ArchUnitLensSettingsState::annotationRulesEnabled,
            ArchUnitLensProjectSettingsState::annotationRulesEnabled,
        ),
        INTERFACES(
            "settings.ruleFamily.interfaces",
            "settings.ruleFamily.interfaces.comment",
            ArchUnitLensSettingsState::interfaceRulesEnabled,
            ArchUnitLensProjectSettingsState::interfaceRulesEnabled,
        ),
        MEMBER_DECLARATIONS(
            "settings.ruleFamily.memberDeclarations",
            "settings.ruleFamily.memberDeclarations.comment",
            ArchUnitLensSettingsState::memberDeclarationRulesEnabled,
            ArchUnitLensProjectSettingsState::memberDeclarationRulesEnabled,
        ),
    }
}

private const val README_SETTINGS_URL = "https://github.com/SeongHo5/archunit-lens#settings"
