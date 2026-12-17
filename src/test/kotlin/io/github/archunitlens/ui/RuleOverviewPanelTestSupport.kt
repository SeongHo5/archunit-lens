package io.github.archunitlens.ui

import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.testFramework.TestActionEvent
import io.github.archunitlens.ArchUnitLensBundle
import java.awt.Component
import java.awt.Container
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.JTree
import javax.swing.event.TreeModelEvent
import javax.swing.event.TreeModelListener
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.TreePath

/*
 * Reads and drives the Rule Overview panel through its Swing components and toolbar actions, as a user does: the
 * "rule file › rule" tree, the details text, the search field, and the actions found by the texts they show.
 */

internal fun overviewDescendants(component: Component): List<Component> = listOf(component) +
    if (component is Container) component.components.flatMap(::overviewDescendants) else emptyList()

internal fun overviewTree(panel: Component): JTree = overviewDescendants(panel).filterIsInstance<JTree>().single()

/** The rule nodes of the tree in the order it shows them, whether their file is expanded or not. */
internal fun overviewRuleNodes(panel: Component): List<DefaultMutableTreeNode> {
    val root = overviewTree(panel).model.root as DefaultMutableTreeNode
    return root.children().toList().flatMap { file -> file.children().toList().map { it as DefaultMutableTreeNode } }
}

/** The file nodes of the tree in the order it shows them. */
internal fun overviewFileNodes(panel: Component): List<DefaultMutableTreeNode> {
    val root = overviewTree(panel).model.root as DefaultMutableTreeNode
    return root.children().toList().map { it as DefaultMutableTreeNode }
}

/** The names the rule rows show, which their `toString()` gives. */
internal fun overviewRuleRows(panel: Component): List<String> = overviewRuleNodes(panel).map { it.userObject.toString() }

internal fun overviewRuleCount(panel: Component): Int = overviewRuleNodes(panel).size

/** Selects the rule row at [index] of [overviewRuleRows]. */
internal fun selectOverviewRule(
    panel: Component,
    index: Int,
) {
    overviewTree(panel).selectionPath = TreePath(overviewRuleNodes(panel)[index].path)
}

/** The name of the selected rule row, or `null` when no rule row is selected. */
internal fun selectedOverviewRule(panel: Component): String? = (overviewTree(panel).selectionPath?.lastPathComponent as? DefaultMutableTreeNode)
    ?.userObject
    ?.takeIf { it is RuleOverviewRow }
    ?.toString()

internal fun overviewDetails(panel: Component): JTextArea = overviewDescendants(panel).filterIsInstance<JTextArea>().single()

internal fun overviewDetailsText(panel: Component): String = overviewDetails(panel).text

internal fun overviewSearchField(panel: Component): JTextField = overviewDescendants(panel).filterIsInstance<JTextField>().single()

/** Every action of the toolbar, those of its drop-down groups included, without separators. */
internal fun overviewToolbarActions(panel: Component): List<AnAction> {
    val toolbar = overviewDescendants(panel).filterIsInstance<ActionToolbar>().single()
    fun flatten(group: ActionGroup): List<AnAction> = (group as DefaultActionGroup).childActionsOrStubs.flatMap { action ->
        when (action) {
            is Separator -> emptyList()
            is DefaultActionGroup -> listOf(action) + flatten(action)
            else -> listOf(action)
        }
    }
    return flatten(toolbar.actionGroup)
}

internal fun overviewToolbarAction(
    panel: Component,
    text: String,
): AnAction = overviewToolbarActions(panel).single { it.templatePresentation.text == text }

/** Performs the toolbar action that shows [text]; a toggle action switches its value. */
internal fun clickOverviewAction(
    panel: Component,
    text: String,
) {
    val action = overviewToolbarAction(panel, text)
    action.actionPerformed(TestActionEvent.createTestEvent(action))
}

/** Clicks the toolbar toggle of the filter whose text is the bundle message `toolwindow.filter.<name>`. */
internal fun clickOverviewFilter(
    panel: Component,
    name: String,
) = clickOverviewAction(panel, ArchUnitLensBundle.message("toolwindow.filter.$name"))

internal fun overviewFilterSelected(
    panel: Component,
    name: String,
): Boolean {
    val action = overviewToolbarAction(panel, ArchUnitLensBundle.message("toolwindow.filter.$name")) as ToggleAction
    return action.isSelected(TestActionEvent.createTestEvent(action))
}

internal fun refreshOverview(panel: Component) = clickOverviewAction(panel, ArchUnitLensBundle.message("toolwindow.refresh"))

/** Counts the events of the tree model from now on; with [structuralOnly], node changes are not counted. */
internal fun observeOverviewTree(
    panel: Component,
    structuralOnly: Boolean,
): () -> Int {
    var changes = 0
    overviewTree(panel).model.addTreeModelListener(
        object : TreeModelListener {
            override fun treeNodesChanged(event: TreeModelEvent) {
                if (!structuralOnly) changes++
            }

            override fun treeNodesInserted(event: TreeModelEvent) {
                changes++
            }

            override fun treeNodesRemoved(event: TreeModelEvent) {
                changes++
            }

            override fun treeStructureChanged(event: TreeModelEvent) {
                changes++
            }
        },
    )
    return { changes }
}
