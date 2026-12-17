package io.github.archunitlens.ui

import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import com.intellij.util.concurrency.annotations.RequiresEdt
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.EvaluationStatus
import io.github.archunitlens.inspections.EvaluationStatusKind
import io.github.archunitlens.inspections.EvaluationStatusResolver
import io.github.archunitlens.settings.ArchUnitLensConfigurable
import io.github.archunitlens.settings.ArchUnitLensSettings
import java.util.function.Function
import javax.swing.JComponent

/**
 * Shows, at the top of a Java file, what the absence of ArchUnit Lens warnings means when something that applies to the
 * file is not evaluated (#182): the rules are metadata-only, the inspection withheld a verdict, the file is not under a
 * Java source root, the inspection is turned off for it, or the IDE is indexing. Nothing is shown when every rule that
 * applies was evaluated, when no rule applies, or when the setting turns the banner off.
 *
 * The platform calls [collectNotificationData] in a background read action. It reads the cached rule lookup and the
 * withheld verdicts that the inspection recorded ([EvaluationStatusResolver]); it evaluates no rule and walks no PSI of
 * the file. The component is built on the EDT.
 *
 * The provider is dumb-aware so that it can say that evaluation is paused while the IDE indexes. In dumb mode it reads
 * neither the indexes nor PSI, only the status that it remembered for the file in smart mode, so it stays consistent
 * with the inspection, the line markers, the annotator, and the Rule Overview, which do nothing during indexing.
 */
class EvaluationStatusNotificationProvider :
    EditorNotificationProvider,
    DumbAware {
    override fun collectNotificationData(
        project: Project,
        file: VirtualFile,
    ): Function<in FileEditor, out JComponent?>? {
        if (!service<ArchUnitLensSettings>().state.showEvaluationStatusBanner) return null
        val status = EvaluationStatusResolver.statusOf(project, file)?.takeIf { it.kind.isShown } ?: return null
        return Function { fileEditor -> createEvaluationStatusBanner(project, file, fileEditor, status) }
    }
}

/** The text of the banner of [status], whose kind is shown. */
internal fun evaluationStatusText(status: EvaluationStatus): String = when (status.kind) {
    EvaluationStatusKind.ONLY_METADATA_ONLY -> ArchUnitLensBundle.message("status.banner.onlyMetadataOnly", status.applicableRules)
    EvaluationStatusKind.PARTLY_METADATA_ONLY ->
        ArchUnitLensBundle.message("status.banner.partlyMetadataOnly", status.notEvaluatedRules, status.applicableRules)
    EvaluationStatusKind.WITHHELD_UNKNOWN -> listOfNotNull(
        ArchUnitLensBundle.message("status.banner.withheldUnknown", status.withheldRules),
        status.notEvaluatedRules.takeIf { it > 0 }?.let { ArchUnitLensBundle.message("status.banner.alsoNotEvaluated", it) },
    ).joinToString(" ")
    EvaluationStatusKind.SKIPPED_DURING_INDEXING -> ArchUnitLensBundle.message("status.banner.skippedDuringIndexing")
    EvaluationStatusKind.EXCLUDED_FROM_SCANNING -> ArchUnitLensBundle.message("status.banner.excludedFromScanning", status.applicableRules)
    EvaluationStatusKind.INSPECTION_OFF -> ArchUnitLensBundle.message("status.banner.inspectionOff", status.applicableRules)
    EvaluationStatusKind.COMPLIANT, EvaluationStatusKind.NO_APPLICABLE_RULE -> ""
}

/** The texts of the links of the banner of [status], in order; [hasEditor] when the banner sits above a text editor. */
internal fun evaluationStatusLinks(
    status: EvaluationStatus,
    hasEditor: Boolean,
): List<String> = buildList {
    // While the IDE indexes, nothing can be explained and the Rule Overview shows no content.
    if (status.kind != EvaluationStatusKind.SKIPPED_DURING_INDEXING) {
        if (hasEditor) add(ArchUnitLensBundle.message("status.banner.explain"))
        add(ArchUnitLensBundle.message("status.banner.overview"))
    }
    add(ArchUnitLensBundle.message("status.banner.dontShowAgain"))
    add(ArchUnitLensBundle.message("status.banner.settings"))
}

@RequiresEdt
private fun createEvaluationStatusBanner(
    project: Project,
    file: VirtualFile,
    fileEditor: FileEditor,
    status: EvaluationStatus,
): EditorNotificationPanel {
    val panel = EditorNotificationPanel(fileEditor, EditorNotificationPanel.Status.Info)
    panel.text = evaluationStatusText(status)
    val editor = (fileEditor as? TextEditor)?.editor
    val actions = buildList<Runnable> {
        if (status.kind != EvaluationStatusKind.SKIPPED_DURING_INDEXING) {
            if (editor != null) {
                add(
                    Runnable {
                        requestEvaluationExplanation(project, file, editor.caretModel.offset, expired = editor::isDisposed, firstClassOutsideClasses = true) { result ->
                            showExplanation(editor, result)
                        }
                    },
                )
            }
            add(Runnable { showRuleOverviewOfCurrentFile(project) })
        }
        add(Runnable { service<ArchUnitLensSettings>().update { it.showEvaluationStatusBanner = false } })
        add(Runnable { ShowSettingsUtil.getInstance().showSettingsDialog(project, ArchUnitLensConfigurable::class.java) })
    }
    evaluationStatusLinks(status, editor != null).zip(actions).forEach { (text, action) -> panel.createActionLabel(text, action) }
    return panel
}

/** Opens the Rule Overview with "Current file only" on, which lists the rules that apply to the file of the selected editor. */
@RequiresEdt
private fun showRuleOverviewOfCurrentFile(project: Project) {
    val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(ARCH_UNIT_LENS_TOOL_WINDOW_ID) ?: return
    toolWindow.activate {
        toolWindow.contentManager.contents
            .firstNotNullOfOrNull { it.component as? ArchUnitLensRuleOverviewPanel }
            ?.currentFileOnly = true
    }
}
