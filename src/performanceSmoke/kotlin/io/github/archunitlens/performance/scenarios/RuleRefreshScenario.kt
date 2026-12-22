package io.github.archunitlens.performance.scenarios

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.UIUtil
import javax.swing.JComponent
import javax.swing.JTree
import javax.swing.tree.TreeNode
import javax.swing.tree.TreePath

private const val TOOL_WINDOW_ID = "ArchUnit Lens"
private const val RULE_FILE = "src/main/java/com/example/architecture/ArchitectureRules.java"
private const val HANDLER_FILE = "src/main/java/com/example/handler/OrderHandler.java"
private const val RULE_NAME = "handlers_should_end_with_handler"
private const val OLD_REQUIREMENT = "haveSimpleNameEndingWith(\"Handler\")"
private const val NEW_REQUIREMENT = "haveSimpleNameEndingWith(\"Command\")"
private const val NEW_SUFFIX = "Command"
private const val NEW_SUFFIX_WARNING = "Class name does not end with 'Command'"
private const val REFRESH_TIMEOUT_SECONDS = 60L

/**
 * The refresh scenario of the IDE scenarios: with the Rule Overview open and one rule selected, a user edit of the
 * rule file changes the suffix that the rule requires, and both the overview and the editor warnings must follow
 * without a manual refresh.
 */
class RuleRefreshScenario {
    /** Runs the whole scenario and fails with the state that did not follow the edit. */
    @Suppress("unused")
    fun run(project: Project) {
        val parent = Disposer.newDisposable("ArchUnit Lens rule refresh scenario")
        try {
            val passes = DaemonPasses(project, parent)
            val overview = showRuleOverview(project)
            val handlerFile = projectFile(project, HANDLER_FILE)
            val handlerEditor = openEditor(project, handlerFile)
            val restarted = restartDaemon(project, passes)
            awaitState(
                "a daemon pass over ${handlerFile.name} without a warning while the rule requires 'Handler'",
                REFRESH_TIMEOUT_SECONDS,
                read = { passes.finishedSince(restarted) to lensWarnings(project, handlerEditor.document) },
                done = { (finishedPasses, warnings) -> finishedPasses > 0 && warnings.isEmpty() },
            )
            selectRule(overview)
            awaitState(
                "the details of the selected rule $RULE_NAME without '$NEW_SUFFIX'",
                REFRESH_TIMEOUT_SECONDS,
                read = { overview.state() },
                done = { it.selectedRow?.contains(RULE_NAME) == true && NEW_SUFFIX !in it.details },
            )

            val edited = editRuleFile(project, passes)
            awaitState(
                "the Rule Overview to show '$NEW_SUFFIX' for the still selected rule $RULE_NAME",
                REFRESH_TIMEOUT_SECONDS,
                read = { overview.state() },
                done = { it.selectedRow?.contains(RULE_NAME) == true && NEW_SUFFIX in it.details },
            )
            awaitState(
                "the warning '$NEW_SUFFIX_WARNING' in ${handlerFile.name} after a daemon pass",
                REFRESH_TIMEOUT_SECONDS,
                read = { passes.finishedSince(edited) to lensWarnings(project, handlerEditor.document) },
                done = { (finishedPasses, warnings) -> finishedPasses > 0 && warnings.any { NEW_SUFFIX_WARNING in it.description } },
            )
        } finally {
            Disposer.dispose(parent)
        }
    }

    private fun showRuleOverview(project: Project): RuleOverview {
        onEdt("show the $TOOL_WINDOW_ID tool window") {
            val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)
                ?: error("No tool window $TOOL_WINDOW_ID is registered")
            toolWindow.show()
        }
        val component = awaitState(
            "the content of the $TOOL_WINDOW_ID tool window",
            REFRESH_TIMEOUT_SECONDS,
            read = {
                onEdt("read the tool window content") {
                    ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID)
                        ?.contentManager?.contents?.firstOrNull()?.component
                        ?.takeIf { it.isShowing }
                }
            },
            done = { it != null },
        )!!
        return RuleOverview(component)
    }

    private fun selectRule(overview: RuleOverview) {
        awaitState(
            "the rule $RULE_NAME listed in the Rule Overview",
            REFRESH_TIMEOUT_SECONDS,
            read = { overview.state() },
            done = { state -> state.rows.any { RULE_NAME in it } },
        )
        onEdt("select the rule $RULE_NAME") {
            val tree = overview.tree()
            val node = overview.ruleNodes().first { RULE_NAME in it.toString() }
            tree.selectionPath = pathOf(node)
        }
    }

    /**
     * Edits the rule file as a user would and returns the [DaemonPasses.mark] of [passes] read on the EDT right after
     * the edit, so that no pass can start between the edit and the mark.
     */
    private fun editRuleFile(
        project: Project,
        passes: DaemonPasses,
    ): Long {
        val document = documentOf(projectFile(project, RULE_FILE))
        val edited = onEdt("edit the rule file") {
            val start = document.text.indexOf(OLD_REQUIREMENT)
            check(start >= 0) { "The rule file does not contain $OLD_REQUIREMENT" }
            WriteCommandAction.runWriteCommandAction(project, "Change the required suffix", null, {
                document.replaceString(start, start + OLD_REQUIREMENT.length, NEW_REQUIREMENT)
            })
            passes.mark()
        }
        ideScenarioLog.info("Edited the rule file: $OLD_REQUIREMENT -> $NEW_REQUIREMENT")
        return edited
    }

    /**
     * The Rule Overview, read through its Swing components as a user sees it: a tree of rule files whose children are
     * the rules, each shown by its `toString()`.
     */
    private class RuleOverview(
        private val component: JComponent,
    ) {
        fun tree(): JTree = UIUtil.findComponentsOfType(component, JTree::class.java).singleOrNull()
            ?: error("The Rule Overview has no single rule tree")

        fun ruleNodes(): List<TreeNode> {
            val root = tree().model.root as? TreeNode ?: return emptyList()
            return root.children().toList().flatMap { file -> file.children().toList() }
        }

        private fun details(): JBTextArea = UIUtil.findComponentsOfType(component, JBTextArea::class.java).singleOrNull()
            ?: error("The Rule Overview has no single details area")

        fun state(): OverviewState = onEdt("read the Rule Overview") {
            OverviewState(
                rows = ruleNodes().map { it.toString() },
                selectedRow = (tree().selectionPath?.lastPathComponent as? TreeNode)?.takeIf { it.isLeaf }?.toString(),
                details = details().text,
            )
        }
    }

    private fun pathOf(node: TreeNode): TreePath = TreePath(generateSequence(node) { it.parent }.toList().asReversed().toTypedArray())

    private data class OverviewState(
        val rows: List<String>,
        val selectedRow: String?,
        val details: String,
    )
}
