package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.actions.AbstractBatchSuppressByNoInspectionCommentFix
import com.intellij.codeInspection.InspectionSuppressor
import com.intellij.codeInspection.SuppressQuickFix
import com.intellij.codeInspection.SuppressionUtil
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiPackageStatement
import com.intellij.psi.util.PsiTreeUtil
import io.github.archunitlens.ArchUnitLensBundle

/**
 * Lets `//noinspection ArchUnitLens` before the `package` statement of `package-info.java` hide the warning on the package
 * name, which no platform form reaches on every supported release line: `@SuppressWarnings` cannot be placed on a package,
 * and the Java suppressor reads a `//noinspection` comment only before a statement, a class, a method, or a field. The
 * `@noinspection` doc tag works only from IntelliJ IDEA 2026.2, where the package statement became a documented element
 * ([#327](https://github.com/SeongHo5/archunit-lens/issues/327)).
 *
 * It is registered for Java next to the platform suppressor and answers only for the ids of this plugin, so no other
 * inspection changes behavior and no action is offered for another inspection.
 */
class PackageStatementSuppressor : InspectionSuppressor {
    override fun isSuppressedFor(
        element: PsiElement,
        toolId: String,
    ): Boolean = toolId in SUPPRESSIBLE_IDS && SuppressionUtil.isSuppressedInStatement(element, toolId, PsiPackageStatement::class.java)

    override fun getSuppressActions(
        element: PsiElement?,
        toolId: String,
    ): Array<SuppressQuickFix> = if (toolId in SUPPRESSIBLE_IDS) arrayOf(SuppressForPackageStatementFix(toolId)) else SuppressQuickFix.EMPTY_ARRAY
}

/** The ids of this plugin that a `//noinspection` comment before a package statement suppresses. */
private val SUPPRESSIBLE_IDS = setOf("ArchUnitLens", "ArchUnitLensRuleLint")

/**
 * Writes a `//noinspection <id>` line comment before the package statement, ahead of its annotations, so that no annotation
 * is taken into the comment. Available only on the package statement: the Inspect Code results view reuses the actions of
 * one element for every other element of the tool, where [getContainer] finds no package statement.
 */
internal class SuppressForPackageStatementFix(id: String) : AbstractBatchSuppressByNoInspectionCommentFix(id, false) {
    override fun getContainer(context: PsiElement?): PsiElement? = PsiTreeUtil.getParentOfType(context, PsiPackageStatement::class.java, false, PsiClass::class.java)

    override fun getName(): String = ArchUnitLensBundle.message("suppression.action.packageStatement")
}
