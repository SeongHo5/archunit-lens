package io.github.archunitlens.inspections

import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiElement

/**
 * Registers the violations found in one visitor callback, one problem per anchor element and detail: when several rules
 * report the same detail on the same element, the user sees one warning that names every rule.
 *
 * Violations are only grouped within one [collect], which each visitor callback wraps around its reports.
 */
internal class ViolationReporter(private val holder: ProblemsHolder) {
    private val groups = LinkedHashMap<GroupKey, MutableList<ArchUnitViolation>>()

    fun report(anchor: PsiElement, violation: ArchUnitViolation) {
        groups.getOrPut(GroupKey(anchor, violation.detailMessage()), ::mutableListOf) += violation
    }

    /**
     * Runs [reports] and registers what they reported. When [reports] throws, including a `ProcessCanceledException`,
     * nothing of it is registered or kept for a later callback, and the exception propagates.
     */
    fun collect(reports: () -> Unit) {
        try {
            reports()
            groups.forEach { (key, violations) ->
                holder.registerProblem(key.anchor, violations.problemMessage(), *violations.quickFixes())
            }
        } finally {
            groups.clear()
        }
    }

    private data class GroupKey(val anchor: PsiElement, val detail: String)
}
