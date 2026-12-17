package io.github.archunitlens.ui

import com.intellij.codeInsight.hint.HintManager
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.components.JBTextArea
import com.intellij.util.concurrency.AppExecutorUtil
import com.intellij.util.concurrency.annotations.RequiresReadLock
import com.intellij.util.ui.JBUI
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ClassEvaluationExplanation
import io.github.archunitlens.inspections.EvaluationExplainer
import org.jetbrains.concurrency.CancellablePromise
import java.awt.Dimension
import javax.swing.Icon

/**
 * "Explain ArchUnit Rule Evaluation": shows, for the class at the caret, why each rule gives a warning there or not,
 * step by step. The evaluation runs off the EDT in a non-blocking read action in smart mode; while the IDE indexes, the
 * action says so instead of evaluating.
 */
class ExplainRuleEvaluationAction :
    DumbAwareAction(
        ArchUnitLensBundle.messagePointer("action.ArchUnitLens.ExplainRuleEvaluation.text"),
        ArchUnitLensBundle.messagePointer("action.ArchUnitLens.ExplainRuleEvaluation.description"),
        null as Icon?,
    ) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(event: AnActionEvent) {
        event.presentation.isEnabledAndVisible = event.project != null &&
            event.getData(CommonDataKeys.EDITOR) != null &&
            event.getData(CommonDataKeys.PSI_FILE) is PsiJavaFile
    }

    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: return
        val editor = event.getData(CommonDataKeys.EDITOR) ?: return
        val file = event.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        requestEvaluationExplanation(project, file, editor.caretModel.offset, expired = editor::isDisposed) { result ->
            showExplanation(editor, result)
        }
    }
}

/** What an explanation request ends with. */
internal sealed interface ExplanationRequestResult {
    /** The IDE indexes, so nothing was evaluated. */
    data object IndexingInProgress : ExplanationRequestResult

    /** The caret is not in a class of a Java file. */
    data object NoClass : ExplanationRequestResult

    /** The [explanation] of the class at the caret, and its [text]. */
    class Explained(val explanation: ClassEvaluationExplanation, val text: String) : ExplanationRequestResult
}

/**
 * Explains the rules of the class at [offset] of [file] and hands the result to [onResult] on the EDT. During indexing it
 * reports [ExplanationRequestResult.IndexingInProgress] at once without evaluating and returns `null`; otherwise it
 * returns the pending computation, which waits for smart mode and for the documents to be committed, so [offset], read
 * from the document, points into the PSI it reads, and is cancelled when [expired] holds, as when the editor closes, or
 * when the project closes or the plugin unloads. With [firstClassOutsideClasses], an [offset] outside every class
 * explains the first class of the file instead, as the evaluation status banner asks for the file as a whole.
 */
internal fun requestEvaluationExplanation(
    project: Project,
    file: VirtualFile,
    offset: Int,
    expired: () -> Boolean = { false },
    firstClassOutsideClasses: Boolean = false,
    onResult: (ExplanationRequestResult) -> Unit,
): CancellablePromise<ExplanationRequestResult>? {
    if (DumbService.isDumb(project)) {
        onResult(ExplanationRequestResult.IndexingInProgress)
        return null
    }
    return ReadAction.nonBlocking<ExplanationRequestResult> { explainAt(project, file, offset, firstClassOutsideClasses) }
        .inSmartMode(project)
        .withDocumentsCommitted(project)
        .expireWhen(expired)
        .expireWith(project.service<EvaluationExplanationRequests>())
        .finishOnUiThread(ModalityState.defaultModalityState(), onResult)
        .submit(AppExecutorUtil.getAppExecutorService())
}

/**
 * The explanation of the innermost class around [offset] of [file]; type parameters do not count as classes. With
 * [firstClassOutsideClasses], an offset outside every class explains the first top-level class of the file.
 */
@RequiresReadLock
internal fun explainAt(
    project: Project,
    file: VirtualFile,
    offset: Int,
    firstClassOutsideClasses: Boolean = false,
): ExplanationRequestResult {
    if (!file.isValid) return ExplanationRequestResult.NoClass
    val javaFile = PsiManager.getInstance(project).findFile(file) as? PsiJavaFile ?: return ExplanationRequestResult.NoClass
    val element = javaFile.findElementAt(offset.coerceIn(0, maxOf(0, javaFile.textLength - 1))) ?: return ExplanationRequestResult.NoClass
    var aClass = PsiTreeUtil.getParentOfType(element, PsiClass::class.java, false)
    while (aClass is PsiTypeParameter) aClass = PsiTreeUtil.getParentOfType(aClass, PsiClass::class.java, true)
    if (aClass == null && firstClassOutsideClasses) aClass = javaFile.classes.firstOrNull()
    if (aClass == null) return ExplanationRequestResult.NoClass
    val explanation = EvaluationExplainer.explainClass(project, aClass)
    return ExplanationRequestResult.Explained(explanation, EvaluationExplanationFormatter.render(explanation))
}

/** The parent of the pending explanation requests of a project, disposed with the project or when the plugin unloads. */
@Service(Service.Level.PROJECT)
internal class EvaluationExplanationRequests : Disposable {
    override fun dispose() = Unit
}

/** Shows [result] in a popup or a hint at the caret of [editor]. */
internal fun showExplanation(editor: Editor, result: ExplanationRequestResult) {
    if (editor.isDisposed) return
    when (result) {
        ExplanationRequestResult.IndexingInProgress ->
            HintManager.getInstance().showInformationHint(editor, ArchUnitLensBundle.message("explain.indexing"))
        ExplanationRequestResult.NoClass ->
            HintManager.getInstance().showInformationHint(editor, ArchUnitLensBundle.message("explain.noClass"))
        is ExplanationRequestResult.Explained -> {
            val text = JBTextArea(result.text).apply {
                isEditable = false
                font = EditorColorsManager.getInstance().globalScheme.getFont(EditorFontType.PLAIN)
                border = JBUI.Borders.empty(POPUP_PADDING)
                caretPosition = 0
            }
            val scrollPane = ScrollPaneFactory.createScrollPane(text, true).apply {
                val preferred = text.preferredSize
                preferredSize = Dimension(
                    minOf(preferred.width + JBUI.scale(POPUP_PADDING * 2), JBUI.scale(MAX_POPUP_WIDTH)),
                    minOf(preferred.height + JBUI.scale(POPUP_PADDING * 2), JBUI.scale(MAX_POPUP_HEIGHT)),
                )
            }
            JBPopupFactory.getInstance()
                .createComponentPopupBuilder(scrollPane, text)
                .setTitle(ArchUnitLensBundle.message("explain.popup.title", result.explanation.className))
                .setResizable(true)
                .setMovable(true)
                .setRequestFocus(true)
                .createPopup()
                .showInBestPositionFor(editor)
        }
    }
}

private const val POPUP_PADDING = 8
private const val MAX_POPUP_WIDTH = 900
private const val MAX_POPUP_HEIGHT = 600
