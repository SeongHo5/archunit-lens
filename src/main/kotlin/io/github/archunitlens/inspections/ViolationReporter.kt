package io.github.archunitlens.inspections

import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiElement

/**
 * Registers the violations found in one visitor callback, one problem per anchor element and detail: when several rules
 * report the same detail on the same element, the user sees one warning that names every rule.
 *
 * Violations are only grouped within one [flush], so each visitor callback flushes before it returns.
 */
internal class ViolationReporter(private val holder: ProblemsHolder) {
    private val groups = LinkedHashMap<GroupKey, MutableList<ArchUnitViolation>>()

    fun report(anchor: PsiElement, violation: ArchUnitViolation) {
        groups.getOrPut(GroupKey(anchor, violation.detailMessage()), ::mutableListOf) += violation
    }

    fun flush() {
        groups.forEach { (key, violations) ->
            holder.registerProblem(key.anchor, violations.problemMessage(), *violations.quickFixes())
        }
        groups.clear()
    }

    private data class GroupKey(val anchor: PsiElement, val detail: String)
}
