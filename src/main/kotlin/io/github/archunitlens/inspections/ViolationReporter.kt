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
    private val groups = LinkedHashMap<GroupKey, Group>()

    /**
     * [acceptsAppendedSuffix] tells whether the class that [anchor] names can take a suffix; every report on the same
     * anchor comes from the same class, so the first report of a group decides.
     */
    fun report(anchor: PsiElement, violation: ArchUnitViolation, acceptsAppendedSuffix: (String) -> Boolean = { false }) {
        groups.getOrPut(GroupKey(anchor, violation.detailMessage())) { Group(acceptsAppendedSuffix) }.violations += violation
    }

    fun flush() {
        groups.forEach { (key, group) ->
            holder.registerProblem(
                key.anchor,
                group.violations.problemMessage(),
                *group.violations.quickFixes(group.acceptsAppendedSuffix),
            )
        }
        groups.clear()
    }

    private data class GroupKey(val anchor: PsiElement, val detail: String)

    private class Group(val acceptsAppendedSuffix: (String) -> Boolean) {
        val violations = mutableListOf<ArchUnitViolation>()
    }
}
