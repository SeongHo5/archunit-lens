package io.github.archunitlens.inspections.quickfix

import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.ProblemDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiLiteralExpression
import io.github.archunitlens.ArchUnitLensBundle

/**
 * Replaces a string literal that names a nested type in dot notation (`"pkg.Outer.Nested"`) with the JVM binary name
 * (`"pkg.Outer$Nested"`) that ArchUnit compares type names with.
 *
 * The fix holds only the name, so the platform builds its intention preview on a copy of the file, and it runs in a
 * write action, which makes the platform ask before it changes a read-only file.
 */
class ReplaceWithBinaryNameQuickFix(private val binaryName: String) : LocalQuickFix {
    override fun getFamilyName() = ArchUnitLensBundle.message("quickfix.binaryName.family")

    override fun getName() = ArchUnitLensBundle.message("quickfix.binaryName.name", binaryName)

    override fun applyFix(
        project: Project,
        descriptor: ProblemDescriptor,
    ) {
        val literal = descriptor.psiElement as? PsiLiteralExpression ?: return
        if (literal.value !is String) return
        val replacement = JavaPsiFacade.getElementFactory(project)
            .createExpressionFromText("\"${StringUtil.escapeStringCharacters(binaryName)}\"", literal)
        literal.replace(replacement)
    }
}
