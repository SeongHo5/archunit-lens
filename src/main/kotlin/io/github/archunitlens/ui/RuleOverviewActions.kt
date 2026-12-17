package io.github.archunitlens.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.CommonActionsManager
import com.intellij.ide.TreeExpander
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbAwareToggleAction
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.settings.ArchUnitLensSettingsState
import javax.swing.JComponent

/** A display filter of the overview toolbar. Its value is an application setting, so every overview shares it. */
internal enum class RuleOverviewDisplayFilter(
    val textKey: String,
) {
    SUPPORTED("toolwindow.filter.supported") {
        override fun read(state: ArchUnitLensSettingsState): Boolean = state.showSupportedRulesInOverview

        override fun write(
            state: ArchUnitLensSettingsState,
            selected: Boolean,
        ) {
            state.showSupportedRulesInOverview = selected
        }
    },
    UNSUPPORTED("toolwindow.filter.unsupported") {
        override fun read(state: ArchUnitLensSettingsState): Boolean = state.showUnsupportedRulesInOverview

        override fun write(
            state: ArchUnitLensSettingsState,
            selected: Boolean,
        ) {
            state.showUnsupportedRulesInOverview = selected
        }
    },
    UNCONFIRMED("toolwindow.filter.unconfirmed") {
        override fun read(state: ArchUnitLensSettingsState): Boolean = state.showUnconfirmedRulesInOverview

        override fun write(
            state: ArchUnitLensSettingsState,
            selected: Boolean,
        ) {
            state.showUnconfirmedRulesInOverview = selected
        }
    },
    DIAGNOSTICS("toolwindow.filter.diagnostics") {
        override fun read(state: ArchUnitLensSettingsState): Boolean = state.showDiagnosticsInOverview

        override fun write(
            state: ArchUnitLensSettingsState,
            selected: Boolean,
        ) {
            state.showDiagnosticsInOverview = selected
        }
    },
    ;

    abstract fun read(state: ArchUnitLensSettingsState): Boolean

    abstract fun write(
        state: ArchUnitLensSettingsState,
        selected: Boolean,
    )
}

/**
 * Builds the toolbar of [panel]: Refresh, Current file only, a Filter drop-down with the status filters and
 * Diagnostics, Expand All and Collapse All for [tree], Open source, Find violations of this rule, and Copy diagnostics.
 *
 * The buttons are icons, so the toolbar fits a narrow tool window, and the platform's toolbar puts the buttons that
 * still do not fit behind its overflow button. The actions belong to this one panel and read only its Swing state and
 * PSI-free model in `update()`, so they update on the EDT; navigation resolves PSI in the panel, off the EDT.
 */
internal fun createRuleOverviewToolbar(
    panel: ArchUnitLensRuleOverviewPanel,
    tree: JComponent,
    treeExpander: TreeExpander,
): ActionToolbar {
    val filters = DefaultActionGroup(ArchUnitLensBundle.message("toolwindow.filter.group"), true).apply {
        templatePresentation.icon = AllIcons.General.Filter
        add(DisplayFilterToggleAction(panel, RuleOverviewDisplayFilter.SUPPORTED))
        add(DisplayFilterToggleAction(panel, RuleOverviewDisplayFilter.UNSUPPORTED))
        add(DisplayFilterToggleAction(panel, RuleOverviewDisplayFilter.UNCONFIRMED))
        addSeparator()
        add(DisplayFilterToggleAction(panel, RuleOverviewDisplayFilter.DIAGNOSTICS))
    }
    val commonActions = CommonActionsManager.getInstance()
    val group = DefaultActionGroup().apply {
        add(RefreshOverviewAction(panel))
        addSeparator()
        add(CurrentFileOnlyToggleAction(panel))
        add(filters)
        addSeparator()
        add(commonActions.createExpandAllAction(treeExpander, tree))
        add(commonActions.createCollapseAllAction(treeExpander, tree))
        addSeparator()
        add(panel.openSourceAction)
        add(FindRuleViolationsAction(panel))
        add(CopyDiagnosticsAction(panel))
    }
    return ActionManager.getInstance().createActionToolbar(RULE_OVERVIEW_TOOLBAR_PLACE, group, true).apply {
        targetComponent = panel
    }
}

private class RefreshOverviewAction(
    private val panel: ArchUnitLensRuleOverviewPanel,
) : DumbAwareAction(ArchUnitLensBundle.message("toolwindow.refresh"), null, AllIcons.Actions.Refresh) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun actionPerformed(event: AnActionEvent) = panel.refresh()
}

private class DisplayFilterToggleAction(
    private val panel: ArchUnitLensRuleOverviewPanel,
    private val filter: RuleOverviewDisplayFilter,
) : DumbAwareToggleAction(ArchUnitLensBundle.message(filter.textKey)) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun isSelected(event: AnActionEvent): Boolean = panel.isDisplayFilterSelected(filter)

    override fun setSelected(
        event: AnActionEvent,
        state: Boolean,
    ) = panel.setDisplayFilterSelected(filter, state)
}

private class CurrentFileOnlyToggleAction(
    private val panel: ArchUnitLensRuleOverviewPanel,
) : DumbAwareToggleAction(ArchUnitLensBundle.message("toolwindow.filter.currentFile"), null, AllIcons.General.Locate) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun isSelected(event: AnActionEvent): Boolean = panel.currentFileOnly

    override fun setSelected(
        event: AnActionEvent,
        state: Boolean,
    ) {
        panel.currentFileOnly = state
    }
}

/**
 * Searches the project for the warnings of the selected rule and lists them in its details. It is enabled only for a
 * live rule, and, as it is not dumb-aware, not while the IDE indexes.
 */
private class FindRuleViolationsAction(
    private val panel: ArchUnitLensRuleOverviewPanel,
) : AnAction(
    ArchUnitLensBundle.message("toolwindow.findViolations"),
    ArchUnitLensBundle.message("toolwindow.findViolations.description"),
    AllIcons.Actions.Find,
) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(event: AnActionEvent) {
        event.presentation.isEnabled = panel.canFindViolationsOfSelectedRule()
    }

    override fun actionPerformed(event: AnActionEvent) = panel.findViolationsOfSelectedRule()
}

/** Opens the selected rule or rule file; also bound to Jump to Source in the tree. */
internal class OpenRuleSourceAction(
    private val panel: ArchUnitLensRuleOverviewPanel,
) : DumbAwareAction(ArchUnitLensBundle.message("toolwindow.openSource"), null, AllIcons.Actions.EditSource) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(event: AnActionEvent) {
        event.presentation.isEnabled = panel.hasSelectedSource()
    }

    override fun actionPerformed(event: AnActionEvent) = panel.openSelectedSource()
}

private class CopyDiagnosticsAction(
    private val panel: ArchUnitLensRuleOverviewPanel,
) : DumbAwareAction(ArchUnitLensBundle.message("toolwindow.copyDiagnostics"), null, AllIcons.Actions.Copy) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun actionPerformed(event: AnActionEvent) = panel.copyOverviewDiagnostics()
}

/** The action place of the overview toolbar, which the platform reports in its action statistics. */
internal const val RULE_OVERVIEW_TOOLBAR_PLACE = "ArchUnitLensRuleOverviewToolbar"
