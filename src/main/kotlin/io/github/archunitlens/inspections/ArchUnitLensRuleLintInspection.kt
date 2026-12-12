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
 * SOURCE-retained annotations, nested types named in dot notation, and exact access owners that have subtypes.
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

        // ArchUnit runs every listed field, also the ones that are not static final; an `ArchTests` inclusion has no rule.
        // Members of an `@ArchIgnore` class are left out, as before execution paths were followed, whether or not a test
        // class inherits or includes them; the lint does not depend on which test classes run a rule.
        val ruleFields = ArchRuleSourceFinder.findInFile(javaFile).filterNot { it.declaringClassIgnored }.mapNotNullTo(HashSet()) { source ->
            when (source) {
                is ArchRuleSource -> source.fieldPointer.element
                is UnsupportedArchTestSource ->
                    (source.memberPointer.element as? PsiField)?.takeIf { source.shape != UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION }
            }
        }
        if (ruleFields.isEmpty()) return PsiElementVisitor.EMPTY_VISITOR

        val checks = RuleLintChecks(holder, javaFile.resolveScope)
        return object : JavaElementVisitor() {
            override fun visitField(field: PsiField) {
                if (field in ruleFields) field.initializer?.let(checks::checkInitializer)
            }
        }
    }

    private companion object {
        const val SHORT_NAME = "ArchUnitLensRuleLint"
    }
}
