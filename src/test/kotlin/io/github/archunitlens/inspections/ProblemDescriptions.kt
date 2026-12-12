package io.github.archunitlens.inspections

import io.github.archunitlens.ArchUnitLensBundle

/**
 * The rule names on the first line of a warning [description] of ArchUnit Lens, one for a warning of a single rule
 * and several when rules that report the same detail on the same element share a warning; `null` for any other
 * description.
 */
internal fun violatedRuleNames(description: String?): List<String>? {
    val firstLine = description?.lineSequence()?.first() ?: return null
    val single = ArchUnitLensBundle.message("inspection.problem.message", "")
    val multiple = ArchUnitLensBundle.message("inspection.problem.message.multiple", "")
    return when {
        firstLine.startsWith(multiple) -> firstLine.removePrefix(multiple).split(", ")
        firstLine.startsWith(single) -> listOf(firstLine.removePrefix(single))
        else -> null
    }
}
