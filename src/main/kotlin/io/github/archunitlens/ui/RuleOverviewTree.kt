package io.github.archunitlens.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonShortcuts
import com.intellij.openapi.fileTypes.FileTypeRegistry
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.TreeSpeedSearch
import com.intellij.ui.treeStructure.Tree
import io.github.archunitlens.ArchUnitLensBundle
import java.awt.event.MouseEvent
import javax.swing.JTree
import javax.swing.ToolTipManager
import javax.swing.event.TreeExpansionEvent
import javax.swing.event.TreeExpansionListener
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath
import javax.swing.tree.TreeSelectionModel

/** A row of the overview tree that shows one rule. [toString] gives the name the row shows. */
internal class RuleOverviewRow(
    val item: RuleOverviewItem,
) {
    val selectionKey: RuleOverviewSelectionKey = item.selectionKey()

    override fun toString(): String = item.shownName
}

/** A row of the overview tree that shows one rule file above its rules. [toString] gives the file name. */
internal class RuleOverviewFileRow(
    val group: RuleOverviewFileGroup,
) {
    val fileKey: RuleOverviewFileKey = RuleOverviewFileKey(group.fileUrl)

    override fun toString(): String = group.fileName
}

/** Identifies a rule file row across rebuilds; `null` stands for the rules whose file is not known. */
internal data class RuleOverviewFileKey(
    val fileUrl: String?,
)

/**
 * The "rule file › rule" tree of the overview, holding only the PSI-free rows of the last filter pass.
 *
 * A rebuild keeps the selected row, the files the user collapsed, and, when the same files and rules come back in the
 * same order, the rows themselves, so a refresh that changes no rule moves nothing. Selection changes that a rebuild
 * makes are not reported to [onSelectionChanged]; the caller updates its details after [show] instead.
 */
internal class RuleOverviewTree {
    private val root = DefaultMutableTreeNode()
    private val model = DefaultTreeModel(root)
    private val collapsedFiles = HashSet<RuleOverviewFileKey>()
    private var rebuilding = false

    val component: Tree = Tree(model).apply {
        name = RULE_OVERVIEW_TREE_NAME
        isRootVisible = false
        showsRootHandles = true
        selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
        cellRenderer = RuleOverviewTreeRenderer()
        emptyText.text = ArchUnitLensBundle.message("toolwindow.tree.empty")
        accessibleContext.accessibleName = ArchUnitLensBundle.message("toolwindow.tree.accessibleName")
        // The renderer's tooltip gives the whole status when the row clips its reason.
        ToolTipManager.sharedInstance().registerComponent(this)
    }

    init {
        TreeSpeedSearch.installOn(component)
        component.addTreeExpansionListener(
            object : TreeExpansionListener {
                override fun treeExpanded(event: TreeExpansionEvent) {
                    if (!rebuilding) fileRowOf(event.path)?.let { collapsedFiles.remove(it.fileKey) }
                }

                override fun treeCollapsed(event: TreeExpansionEvent) {
                    if (!rebuilding) fileRowOf(event.path)?.let { collapsedFiles.add(it.fileKey) }
                }
            },
        )
    }

    val selectedRule: RuleOverviewRow?
        get() = selectedNode()?.userObject as? RuleOverviewRow

    val selectedFile: RuleOverviewFileRow?
        get() = selectedNode()?.userObject as? RuleOverviewFileRow

    fun onSelectionChanged(listener: () -> Unit) {
        component.addTreeSelectionListener { if (!rebuilding) listener() }
    }

    /**
     * Shows [groups]. The selected rule or file stays selected while it is listed; otherwise the first rule of a file
     * that is not collapsed is selected, or the first file when all are collapsed. Returns without a structure change
     * when the same files and rules are listed in the same order.
     */
    fun show(groups: List<RuleOverviewFileGroup>) {
        if (groups.map(::structureOf) == fileNodes().map(::structureOf)) {
            fileNodes().zip(groups).forEach { (fileNode, group) ->
                fileNode.userObject = RuleOverviewFileRow(group)
                model.nodeChanged(fileNode)
                fileNode.children().toList().zip(group.items).forEach { (ruleNode, item) ->
                    (ruleNode as DefaultMutableTreeNode).userObject = RuleOverviewRow(item)
                    model.nodeChanged(ruleNode)
                }
            }
            return
        }
        val selected = selectedNode()?.userObject
        rebuilding = true
        try {
            root.removeAllChildren()
            groups.forEach { group ->
                root.add(
                    DefaultMutableTreeNode(RuleOverviewFileRow(group)).apply {
                        group.items.forEach { add(DefaultMutableTreeNode(RuleOverviewRow(it), false)) }
                    },
                )
            }
            model.reload()
            fileNodes().filter { (it.userObject as RuleOverviewFileRow).fileKey !in collapsedFiles }.forEach {
                component.expandPath(TreePath(it.path))
            }
            val retained = when (selected) {
                is RuleOverviewRow -> rulePath(selected.selectionKey)
                is RuleOverviewFileRow -> filePath(selected.fileKey)
                else -> null
            }
            val path = retained ?: firstShownRulePath() ?: fileNodes().firstOrNull()?.let { TreePath(it.path) }
            if (path == null) component.clearSelection() else component.selectionPath = path
        } finally {
            rebuilding = false
        }
        // Scrolls without expanding, so a file the user collapsed stays collapsed.
        component.selectionPath?.let(component::getPathBounds)?.let(component::scrollRectToVisible)
    }

    /** The first rule of a file that is not collapsed, which the tree shows without expanding anything. */
    private fun firstShownRulePath(): TreePath? = fileNodes()
        .firstOrNull { (it.userObject as RuleOverviewFileRow).fileKey !in collapsedFiles }
        ?.let { TreePath((it.firstChild as DefaultMutableTreeNode).path) }

    /** Selects the rule of [key] and scrolls to it, or returns `false` when the tree does not list it. */
    fun selectRule(key: RuleOverviewSelectionKey): Boolean {
        val path = rulePath(key) ?: return false
        component.selectionPath = path
        component.scrollPathToVisible(path)
        return true
    }

    fun clearSelection() = component.clearSelection()

    private fun selectedNode(): DefaultMutableTreeNode? = component.selectionPath?.lastPathComponent as? DefaultMutableTreeNode

    private fun fileNodes(): List<DefaultMutableTreeNode> = root.children().toList().map { it as DefaultMutableTreeNode }

    private fun rulePath(key: RuleOverviewSelectionKey): TreePath? = fileNodes().asSequence()
        .flatMap { it.children().asSequence() }
        .map { it as DefaultMutableTreeNode }
        .firstOrNull { (it.userObject as RuleOverviewRow).selectionKey == key }
        ?.let { TreePath(it.path) }

    private fun filePath(key: RuleOverviewFileKey): TreePath? = fileNodes()
        .firstOrNull { (it.userObject as RuleOverviewFileRow).fileKey == key }
        ?.let { TreePath(it.path) }

    private fun fileRowOf(path: TreePath): RuleOverviewFileRow? = (path.lastPathComponent as? DefaultMutableTreeNode)?.userObject as? RuleOverviewFileRow

    private fun structureOf(group: RuleOverviewFileGroup): Pair<RuleOverviewFileKey, List<RuleOverviewSelectionKey>> = RuleOverviewFileKey(group.fileUrl) to group.items.map { it.selectionKey() }

    private fun structureOf(fileNode: DefaultMutableTreeNode): Pair<RuleOverviewFileKey, List<RuleOverviewSelectionKey>> = (fileNode.userObject as RuleOverviewFileRow).fileKey to
        fileNode.children().toList().map { ((it as DefaultMutableTreeNode).userObject as RuleOverviewRow).selectionKey }
}

/**
 * Draws a rule row as the state icon of the rule, its shown name, and the reason it is not evaluated in the gray of
 * secondary text, with the whole status in the tooltip; and a file row as the file type icon, the file name, the
 * location that tells it from a file of the same name, and its number of listed rules.
 */
private class RuleOverviewTreeRenderer : ColoredTreeCellRenderer() {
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
            is RuleOverviewRow -> {
                val item = userObject.item
                icon = if (item.status() == RuleOverviewStatus.LIVE) LIVE_RULE_ICON else METADATA_ONLY_RULE_ICON
                append(item.shownName)
                item.statusReason()?.let { append("  $it", SimpleTextAttributes.GRAYED_ATTRIBUTES) }
                toolTipText = ArchUnitLensBundle.message("overview.status", item.discovery.statusLabel())
            }
            is RuleOverviewFileRow -> {
                val group = userObject.group
                icon = FileTypeRegistry.getInstance().getFileTypeByFileName(group.fileName).icon
                append(group.fileName)
                group.location?.let { append("  $it", SimpleTextAttributes.GRAYED_ATTRIBUTES) }
                append("  " + ArchUnitLensBundle.message("toolwindow.tree.file.rules", group.items.size), SimpleTextAttributes.GRAYED_ATTRIBUTES)
                toolTipText = group.fileUrl?.let(VirtualFileManager::extractPath)
            }
        }
    }
}

/**
 * Makes Enter and double-click on [tree] do the same: open the selected row with [open], or, on a row for which
 * [isGroupRow] holds, expand or collapse it. Double-click on such a row is left to the tree, which toggles it.
 */
internal fun installRowActivation(
    tree: JTree,
    parent: Disposable,
    isGroupRow: (Any?) -> Boolean,
    open: () -> Unit,
) {
    fun selectedObject(): Any? = (tree.selectionPath?.lastPathComponent as? DefaultMutableTreeNode)?.userObject
    object : DumbAwareAction() {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

        override fun update(event: AnActionEvent) {
            event.presentation.isEnabled = tree.selectionPath != null
        }

        override fun actionPerformed(event: AnActionEvent) {
            val path = tree.selectionPath ?: return
            when {
                !isGroupRow(selectedObject()) -> open()
                tree.isExpanded(path) -> tree.collapsePath(path)
                else -> tree.expandPath(path)
            }
        }
    }.registerCustomShortcutSet(CommonShortcuts.ENTER, tree, parent)
    object : DoubleClickListener() {
        override fun onDoubleClick(event: MouseEvent): Boolean {
            val row = selectedObject() ?: return false
            if (isGroupRow(row)) return false
            open()
            return true
        }
    }.installOn(tree)
}

internal fun RuleOverviewItem.selectionKey(): RuleOverviewSelectionKey = RuleOverviewSelectionKey(
    sourceFileUrl = sourceFileUrl,
    id = discovery.id,
)

internal const val RULE_OVERVIEW_TREE_NAME = "ruleOverviewTree"
