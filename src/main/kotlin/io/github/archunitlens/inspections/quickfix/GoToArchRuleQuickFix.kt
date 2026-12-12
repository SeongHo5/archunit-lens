package io.github.archunitlens.inspections.quickfix

import com.intellij.codeInsight.intention.FileModifier
import com.intellij.codeInsight.intention.LowPriorityAction
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.SmartPsiElementPointer
import io.github.archunitlens.ArchUnitLensBundle

/**
 * Navigates from an inspection warning to the ArchUnit field that produced it; [ruleLabel] names the rule in the fix.
 *
 * The fix only opens an editor, so it does not start in a write action, never asks to make the current file
 * writable, and is excluded from batch inspection fixes.
 */
class GoToArchRuleQuickFix(
    private val ruleLabel: String,
    internal val sourcePointer: SmartPsiElementPointer<out PsiElement>,
) : LocalQuickFix,
    LowPriorityAction {
    override fun getFamilyName() = ArchUnitLensBundle.message("quickfix.goto.family")

    override fun getName() = ArchUnitLensBundle.message("quickfix.goto.name", ruleLabel)

    override fun startInWriteAction(): Boolean = false

    override fun getElementToMakeWritable(currentFile: PsiFile): PsiElement? = null

    override fun availableInBatchMode(): Boolean = false

    override fun generatePreview(project: Project, descriptor: ProblemDescriptor): IntentionPreviewInfo = IntentionPreviewInfo.EMPTY

    override fun getFileModifierForPreview(target: PsiFile): FileModifier? = null

    override fun applyFix(project: Project, descriptor: ProblemDescriptor) {
        val navigationTarget = ApplicationManager.getApplication().runReadAction<OpenFileDescriptor?> {
            val element = sourcePointer.element ?: return@runReadAction null
            val virtualFile = element.containingFile?.virtualFile ?: return@runReadAction null
            OpenFileDescriptor(project, virtualFile, element.textOffset)
        } ?: return
        navigationTarget.navigate(true)
    }
}
