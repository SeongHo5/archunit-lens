package io.github.archunitlens.inspections

import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleSource
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.rules.ScanExclusions
import io.github.archunitlens.rules.UnsupportedArchTestSource
import io.github.archunitlens.rules.UnsupportedDeclarationShape
import io.github.archunitlens.rules.isInJavaSourceRoot
import io.github.archunitlens.settings.ArchUnitLensSettings

/**
 * Reports defects of the ArchUnit rules themselves in Java rule files: package identifiers that ArchUnit rejects,
 * SOURCE-retained annotations, nested types named in dot notation, exact access owners that have subtypes, and
 * `@ArchTest` fields that are not `static final`.
 *
 * It reads only the `@ArchTest` fields that rule discovery finds and never evaluates target code, so it is independent
 * of the `ArchUnitLens` inspection and can be turned off on its own. Each check reports only what it can prove from
 * resolved PSI; see [RuleLintChecks].
 */
class ArchUnitLensRuleLintInspection : LocalInspectionTool() {
    override fun getShortName() = SHORT_NAME

    override fun getDisplayName() = ArchUnitLensBundle.message("ruleLint.display.name")

    override fun getGroupDisplayName() = ArchUnitLensBundle.message("inspection.group.name")

    override fun buildVisitor(
        holder: ProblemsHolder,
        isOnTheFly: Boolean,
    ): PsiElementVisitor {
        // The offline inspection results viewer re-runs local inspections without waiting for smart mode.
        if (DumbService.isDumb(holder.project)) return PsiElementVisitor.EMPTY_VISITOR
        val javaFile = holder.file as? PsiJavaFile ?: return PsiElementVisitor.EMPTY_VISITOR
        val virtualFile = javaFile.virtualFile ?: return PsiElementVisitor.EMPTY_VISITOR
        val fileIndex = ProjectFileIndex.getInstance(holder.project)
        if (!fileIndex.isInJavaSourceRoot(virtualFile) || fileIndex.isInLibrary(virtualFile)) return PsiElementVisitor.EMPTY_VISITOR
        val exclusions = ScanExclusions.parse(service<ArchUnitLensSettings>().state.excludedPathFragments)
        if (exclusions.exclusionReason(virtualFile, fileIndex) != null) return PsiElementVisitor.EMPTY_VISITOR
        if (!ArchRuleSourceFinder.mayContainArchRuleSources(javaFile)) return PsiElementVisitor.EMPTY_VISITOR

        val shapesByField = ArchRuleSourceFinder.findInFile(javaFile).mapNotNull { source ->
            when (source) {
                is ArchRuleSource -> source.fieldPointer.element?.let { it to null }
                is UnsupportedArchTestSource -> (source.memberPointer.element as? PsiField)?.let { it to source.shape }
            }
        }.toMap()
        if (shapesByField.isEmpty()) return PsiElementVisitor.EMPTY_VISITOR

        val checks = RuleLintChecks(holder, javaFile.resolveScope)
        return object : JavaElementVisitor() {
            override fun visitField(field: PsiField) {
                if (field !in shapesByField) return
                val shape = shapesByField[field]
                if (isOnTheFly) checks.checkDeclaration(field, shape)
                if (shape != UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION) {
                    field.initializer?.let(checks::checkInitializer)
                }
            }
        }
    }

    private companion object {
        const val SHORT_NAME = "ArchUnitLensRuleLint"
    }
}
