package io.github.archunitlens.inspections.quickfix

import com.intellij.codeInsight.FileModificationService
import com.intellij.codeInsight.intention.FileModifier
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo
import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiFile
import com.intellij.refactoring.rename.RenameProcessor
import io.github.archunitlens.ArchUnitLensBundle

/**
 * Renames a class by appending the suffix required by a supported ArchUnit rule.
 *
 * The fix does not start in a write action because [RenameProcessor] manages its own command and write actions
 * and logs an error when started inside one.
 */
class AppendClassSuffixQuickFix(private val requiredSuffix: String) : LocalQuickFix {
    override fun getFamilyName() = ArchUnitLensBundle.message("quickfix.appendSuffix.family")

    override fun getName() = ArchUnitLensBundle.message("quickfix.appendSuffix.name", requiredSuffix)

    override fun startInWriteAction(): Boolean = false

    // The default preview calls applyFix on a copy, but RenameProcessor requires a write-safe context.
    override fun generatePreview(project: Project, descriptor: ProblemDescriptor): IntentionPreviewInfo = IntentionPreviewInfo.EMPTY

    override fun getFileModifierForPreview(target: PsiFile): FileModifier? = null

    override fun applyFix(project: Project, descriptor: ProblemDescriptor) {
        val psiClass = descriptor.psiElement.parent as? PsiClass ?: return
        val currentName = psiClass.name ?: return
        if (currentName.endsWith(requiredSuffix)) return

        if (!FileModificationService.getInstance().prepareFileForWrite(psiClass.containingFile)) return

        RenameProcessor(project, psiClass, currentName + requiredSuffix, false, false).run()
    }
}
