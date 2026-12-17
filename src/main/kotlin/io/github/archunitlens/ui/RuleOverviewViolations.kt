package io.github.archunitlens.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TreeSpeedSearch
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.NamedColorUtil
import io.github.archunitlens.ArchUnitLensBundle
import java.awt.BorderLayout
import javax.swing.BoxLayout
import javax.swing.JPanel
import javax.swing.JTree
import javax.swing.ToolTipManager
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath
import javax.swing.tree.TreeSelectionModel

/**
 * The state of the last "Find violations of this rule" search of an overview, for the rule of [key], which the
 * overview names [ruleName].
 */
internal sealed interface RuleViolationSearchState {
    val key: RuleOverviewSelectionKey
    val ruleName: String

    class Running(
        override val key: RuleOverviewSelectionKey,
        override val ruleName: String,
    ) : RuleViolationSearchState

    /** [inputs] are the inputs of the editor's verdicts when the search started; see [RuleViolationSearchInputs]. */
    class Finished(
        override val key: RuleOverviewSelectionKey,
        override val ruleName: String,
        val result: RuleViolationSearchResult,
        val inputs: RuleViolationSearchInputs,
    ) : RuleViolationSearchState

    class Cancelled(
        override val key: RuleOverviewSelectionKey,
        override val ruleName: String,
    ) : RuleViolationSearchState

    class Failed(
        override val key: RuleOverviewSelectionKey,
        override val ruleName: String,
    ) : RuleViolationSearchState

    /** The settings turn the family of the rule off, so the editor reports none of its violations; nothing was searched. */
    class TurnedOff(
        override val key: RuleOverviewSelectionKey,
        override val ruleName: String,
    ) : RuleViolationSearchState
}

/**
 * The counts of the changes that can change the warnings of a rule: PSI changes, project root changes, and changes of the
 * settings and the module structure that the overview counts itself. A result whose counts differ from the current ones
 * may be outdated.
 */
internal data class RuleViolationSearchInputs(
    val psiModificationCount: Long,
    val rootModificationCount: Long,
    val overviewInputChanges: Long,
)

/** A row of the violation tree that shows one file with warnings. */
internal class RuleViolationFileRow(
    val file: RuleViolationFile,
) {
    override fun toString(): String = file.fileName
}

/** A row of the violation tree that shows one warning. */
internal class RuleViolationRow(
    val violation: RuleViolation,
) {
    override fun toString(): String = ArchUnitLensBundle.message("toolwindow.violations.row", violation.line + 1, violation.detail)
}

/**
 * The section of the details that shows the last search for the violations of the selected rule: a status line, a note
 * when the result may be outdated, a link that cancels a running search or runs it again, and the warnings in a
 * "file › warning" tree. Enter and double-click open a warning and expand or collapse a file; Jump to Source opens
 * either. It holds only the PSI-free result; [navigate] opens the code off the EDT.
 */
internal class RuleViolationsView(
    parent: Disposable,
    private val navigate: (RuleOverviewNavigationTarget) -> Unit,
    private val runAgain: () -> Unit,
    private val cancel: () -> Unit,
) : JPanel(BorderLayout()) {
    private val statusLabel = JBLabel().apply {
        name = RULE_OVERVIEW_VIOLATIONS_STATUS_NAME
    }
    private val outdatedLabel = JBLabel(ArchUnitLensBundle.message("toolwindow.violations.outdated")).apply {
        name = RULE_OVERVIEW_VIOLATIONS_OUTDATED_NAME
        foreground = NamedColorUtil.getErrorForeground()
        isVisible = false
    }
    private var running = false
    private val link = ActionLink("") { if (running) cancel() else runAgain() }.apply {
        name = RULE_OVERVIEW_VIOLATIONS_LINK_NAME
    }
    private val root = DefaultMutableTreeNode()
    private val model = DefaultTreeModel(root)
    private var shownResult: RuleViolationSearchResult? = null

    val tree: Tree = Tree(model).apply {
        name = RULE_OVERVIEW_VIOLATIONS_TREE_NAME
        isRootVisible = false
        showsRootHandles = true
        selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
        cellRenderer = RuleViolationTreeRenderer()
        accessibleContext.accessibleName = ArchUnitLensBundle.message("toolwindow.violations.accessibleName")
        // The renderer's tooltip gives the whole message of a warning, which a row shortens to its requirement.
        ToolTipManager.sharedInstance().registerComponent(this)
    }
    private val treeScrollPane = ScrollPaneFactory.createScrollPane(tree, true)

    init {
        name = RULE_OVERVIEW_VIOLATIONS_NAME
        add(
            JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                border = JBUI.Borders.empty(PADDING / 2, PADDING)
                add(statusLabel)
                add(outdatedLabel)
                add(link)
            },
            BorderLayout.NORTH,
        )
        add(treeScrollPane, BorderLayout.CENTER)
        TreeSpeedSearch.installOn(tree)
        installRowActivation(tree, parent, isGroupRow = { it is RuleViolationFileRow }, open = ::openSelected)
        OpenSelectedViolationAction().registerCustomShortcutSet(CommonShortcuts.getEditSource(), tree, parent)
    }

    /** Shows [state]; [outdated] adds the note that a change since the search may have changed its result. */
    fun show(
        state: RuleViolationSearchState,
        outdated: Boolean,
    ) {
        running = state is RuleViolationSearchState.Running
        statusLabel.text = statusText(state)
        link.text = ArchUnitLensBundle.message(if (running) "toolwindow.violations.cancel" else "toolwindow.violations.runAgain")
        link.isVisible = state !is RuleViolationSearchState.TurnedOff
        outdatedLabel.isVisible = outdated && state is RuleViolationSearchState.Finished
        val result = (state as? RuleViolationSearchState.Finished)?.result
        treeScrollPane.isVisible = result != null && result.files.isNotEmpty()
        if (result !== shownResult) {
            shownResult = result
            showResult(result)
        }
        revalidate()
        repaint()
    }

    private fun statusText(state: RuleViolationSearchState): String = when (state) {
        is RuleViolationSearchState.Running -> ArchUnitLensBundle.message("toolwindow.violations.running", state.ruleName)
        is RuleViolationSearchState.Finished -> state.result.let { result ->
            when {
                result.checkedFiles == 0 -> ArchUnitLensBundle.message("toolwindow.violations.noFiles", state.ruleName)
                result.violationCount == 0 -> ArchUnitLensBundle.message("toolwindow.violations.none", state.ruleName, result.checkedFiles)
                else -> ArchUnitLensBundle.message("toolwindow.violations.found", result.violationCount, state.ruleName, result.files.size, result.checkedFiles)
            }
        }
        is RuleViolationSearchState.Cancelled -> ArchUnitLensBundle.message("toolwindow.violations.cancelled", state.ruleName)
        is RuleViolationSearchState.Failed -> ArchUnitLensBundle.message("toolwindow.violations.failed", state.ruleName)
        is RuleViolationSearchState.TurnedOff -> ArchUnitLensBundle.message("toolwindow.violations.turnedOff", state.ruleName)
    }

    private fun showResult(result: RuleViolationSearchResult?) {
        root.removeAllChildren()
        result?.files?.forEach { file ->
            root.add(
                DefaultMutableTreeNode(RuleViolationFileRow(file)).apply {
                    file.violations.forEach { add(DefaultMutableTreeNode(RuleViolationRow(it), false)) }
                },
            )
        }
        model.reload()
        root.children().toList().forEach { tree.expandPath(TreePath((it as DefaultMutableTreeNode).path)) }
    }

    private fun selectedRow(): Any? = (tree.selectionPath?.lastPathComponent as? DefaultMutableTreeNode)?.userObject

    /** Opens the selected warning, or the selected file at its start. */
    private fun openSelected() {
        when (val row = selectedRow()) {
            is RuleViolationRow -> navigate(RuleOverviewNavigationTarget.Violation(row.violation.fileUrl, row.violation.offset))
            is RuleViolationFileRow -> navigate(RuleOverviewNavigationTarget.RuleFile(row.file.fileUrl))
        }
    }

    /** Jump to Source on the violation tree: opens the selected warning or file. */
    private inner class OpenSelectedViolationAction : DumbAwareAction() {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

        override fun update(event: AnActionEvent) {
            event.presentation.isEnabled = selectedRow() != null
        }

        override fun actionPerformed(event: AnActionEvent) = openSelected()
    }
}

/** Draws a file row as the Java file icon, the file name, its package, and its number of warnings; a warning row as its line and requirement. */
private class RuleViolationTreeRenderer : ColoredTreeCellRenderer() {
    override fun customizeCellRenderer(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean,
    ) {
        when (val userObject = (value as? DefaultMutableTreeNode)?.userObject) {
            is RuleViolationFileRow -> {
                icon = JavaFileType.INSTANCE.icon
                append(userObject.file.fileName)
                userObject.file.packageName.takeIf { it.isNotEmpty() }?.let { append("  $it", SimpleTextAttributes.GRAYED_ATTRIBUTES) }
                append("  " + ArchUnitLensBundle.message("toolwindow.violations.file.count", userObject.file.violations.size), SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
            is RuleViolationRow -> {
                icon = AllIcons.General.Warning
                append(ArchUnitLensBundle.message("toolwindow.violations.line", userObject.violation.line + 1), SimpleTextAttributes.GRAYED_ATTRIBUTES)
                append("  " + userObject.violation.detail)
                toolTipText = violationTooltip(userObject.violation.message)
            }
        }
    }
}

/** The whole [message] of a warning as an HTML tooltip, one line of the message per line of the tooltip. */
internal fun violationTooltip(message: String): String = message.lines().joinToString(separator = "<br>", prefix = "<html>", postfix = "</html>") {
    StringUtil.escapeXmlEntities(it)
}

private const val PADDING = 8
internal const val RULE_OVERVIEW_VIOLATIONS_NAME = "ruleOverviewViolations"
internal const val RULE_OVERVIEW_VIOLATIONS_STATUS_NAME = "ruleOverviewViolationsStatus"
internal const val RULE_OVERVIEW_VIOLATIONS_OUTDATED_NAME = "ruleOverviewViolationsOutdated"
internal const val RULE_OVERVIEW_VIOLATIONS_LINK_NAME = "ruleOverviewViolationsLink"
internal const val RULE_OVERVIEW_VIOLATIONS_TREE_NAME = "ruleOverviewViolationsTree"
