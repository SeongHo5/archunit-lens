package io.github.archunitlens.inspections

import com.intellij.codeInsight.intention.CustomizableIntentionAction.RangeToHighlight
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo
import com.intellij.codeInspection.ContainerBasedSuppressQuickFix
import com.intellij.codeInspection.InjectionAwareSuppressQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.codeInspection.SuppressQuickFix
import com.intellij.modcommand.ModCommand
import com.intellij.modcommand.ModCommandQuickFix
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Iconable
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.util.ThreeState
import javax.swing.Icon

/**
 * A platform suppress action of the ArchUnit Lens inspection that is unavailable on the package statement and behaves like the wrapped
 * action everywhere else. From IntelliJ IDEA 2026.2 `PsiPackageStatement` is a `PsiJavaDocumentedElement`, so the Java "Suppress for
 * field" action applies there and writes a doc comment; on 2026.3 its `///` comment swallows the package annotation on the same line.
 *
 * The availability decides, not the action array: the Inspect Code results view reuses the array of one element for every element of
 * the tool. The final members of [ModCommandQuickFix] (`applyFix`, `startInWriteAction`, `getElementToMakeWritable`,
 * `getFileModifierForPreview`) run on [perform] as in the wrapped action, which extends [ModCommandQuickFix] as well.
 */
internal class PackageStatementSuppressGuard private constructor(
    private val command: ModCommandQuickFix,
    private val suppress: ContainerBasedSuppressQuickFix,
    private val injection: InjectionAwareSuppressQuickFix,
    private val iconable: Iconable,
) : ModCommandQuickFix(),
    ContainerBasedSuppressQuickFix,
    InjectionAwareSuppressQuickFix,
    Iconable {
    override fun perform(project: Project, descriptor: ProblemDescriptor): ModCommand = command.perform(project, descriptor)

    override fun generatePreview(project: Project, previewDescriptor: ProblemDescriptor): IntentionPreviewInfo =
        command.generatePreview(project, previewDescriptor)

    override fun getRangesToHighlight(project: Project, descriptor: ProblemDescriptor): List<RangeToHighlight> =
        command.getRangesToHighlight(project, descriptor)

    override fun availableInBatchMode(): Boolean = command.availableInBatchMode()

    override fun getName(): String = command.name

    override fun getFamilyName(): String = command.familyName

    override fun isAvailable(project: Project, context: PsiElement): Boolean = !inPackageStatement(context) && suppress.isAvailable(project, context)

    override fun getContainer(context: PsiElement?): PsiElement? = if (inPackageStatement(context)) null else suppress.getContainer(context)

    override fun isSuppressAll(): Boolean = suppress.isSuppressAll

    override fun getPriority(): Int = suppress.priority

    override fun isShouldBeAppliedToInjectionHost(): ThreeState = injection.isShouldBeAppliedToInjectionHost

    override fun setShouldBeAppliedToInjectionHost(shouldBeAppliedToInjectionHost: ThreeState) {
        injection.isShouldBeAppliedToInjectionHost = shouldBeAppliedToInjectionHost
    }

    override fun getIcon(flags: Int): Icon? = iconable.getIcon(flags)

    override fun toString(): String = command.toString()

    companion object {
        /** Wraps [fix] when it has the shape of the platform Java suppress actions; returns any other action unchanged. */
        fun guard(fix: SuppressQuickFix): SuppressQuickFix = if (
            fix is ModCommandQuickFix &&
            fix is ContainerBasedSuppressQuickFix &&
            fix is InjectionAwareSuppressQuickFix &&
            fix is Iconable
        ) {
            PackageStatementSuppressGuard(fix, fix, fix, fix)
        } else {
            fix
        }

        private fun inPackageStatement(context: PsiElement?): Boolean =
            PsiTreeUtil.getParentOfType(context, PsiPackageStatement::class.java, false) != null
    }
}
