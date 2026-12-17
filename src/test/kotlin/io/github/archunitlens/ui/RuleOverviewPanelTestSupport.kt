package io.github.archunitlens.ui

import com.intellij.ide.DataManager
import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.util.ui.MouseEventAdapter
import io.github.archunitlens.ArchUnitLensBundle
import java.awt.Component
import java.awt.Container
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import javax.swing.JComponent
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.JTree
import javax.swing.KeyStroke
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

internal fun overviewTree(panel: Component): JTree = overviewDescendants(panel).filterIsInstance<JTree>().single { it.name == RULE_OVERVIEW_TREE_NAME }

/** Performs the action registered on [component] for [keyStroke], as the IDE does for a key press while it has the focus. */
internal fun pressOverviewShortcut(
    component: JComponent,
    keyStroke: KeyStroke,
): Boolean {
    val action = ActionUtil.getActions(component).singleOrNull { action ->
        action.shortcutSet.shortcuts.any { it is KeyboardShortcut && it.firstKeyStroke == keyStroke && it.secondKeyStroke == null }
    } ?: return false
    val event = TestActionEvent.createTestEvent(action, DataManager.getInstance().getDataContext(component))
    action.update(event)
    if (!event.presentation.isEnabled) return false
    action.actionPerformed(event)
    return true
}

/** The key of Enter, and the first key of Jump to Source as the active keymap binds it (F4 in the default keymap). */
internal val ENTER_KEY: KeyStroke = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)

internal fun jumpToSourceKey(): KeyStroke = CommonShortcuts.getEditSource().shortcuts.filterIsInstance<KeyboardShortcut>().first().firstKeyStroke

/**
 * Double-clicks the row of [path] in [tree] with the left mouse button, as a user does: two clicks in a row.
 *
 * Headless Swing cannot run the mouse handler of the tree's look and feel, which asks the toolkit for the menu shortcut
 * key, so this stands in for it as `BasicTreeUI` handles a press: the press selects the row, and the press with
 * [JTree.getToggleClickCount] clicks expands or collapses a row that has children. Every other mouse listener of
 * [tree], such as a `DoubleClickListener`, gets the events.
 */
internal fun doubleClickOverviewRow(
    tree: JTree,
    path: TreePath,
) {
    tree.setSize(400, 400)
    tree.doLayout()
    val bounds = requireNotNull(tree.getPathBounds(path)) { "row of $path is not laid out" }
    val x = bounds.x + bounds.width / 2
    val y = bounds.y + bounds.height / 2
    val time = System.currentTimeMillis()
    // The look and feel's handler, directly or wrapped by the IntelliJ tree UI.
    val listeners = tree.mouseListeners.filterNot { it.javaClass.name.startsWith("javax.swing.plaf.") || it is MouseEventAdapter<*> }
    listOf(1, 2).forEach { clickCount ->
        tree.selectionPath = path
        if (clickCount == tree.toggleClickCount && !tree.model.isLeaf(path.lastPathComponent)) {
            if (tree.isExpanded(path)) tree.collapsePath(path) else tree.expandPath(path)
        }
        listOf(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED).forEach { id ->
            val event = MouseEvent(tree, id, time, InputEvent.BUTTON1_DOWN_MASK, x, y, clickCount, false, MouseEvent.BUTTON1)
            listeners.forEach { listener ->
                when (id) {
                    MouseEvent.MOUSE_PRESSED -> listener.mousePressed(event)
                    MouseEvent.MOUSE_RELEASED -> listener.mouseReleased(event)
                    else -> listener.mouseClicked(event)
                }
            }
        }
    }
}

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
