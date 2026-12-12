package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import io.github.archunitlens.ArchUnitLensBundle
import org.junit.Assert.assertTrue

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

/**
 * The warnings of ArchUnit Lens among [this], in both forms of their message: the warning of one rule and the warning
 * that several rules share.
 */
internal fun List<HighlightInfo>.archUnitLensWarnings(): List<HighlightInfo> = filter { violatedRuleNames(it.description) != null }

/** Every warning of ArchUnit Lens among [this] once for each rule that it names, paired with that rule. */
internal fun List<HighlightInfo>.archUnitLensWarningsByRule(): List<Pair<String, HighlightInfo>> = flatMap { info ->
    violatedRuleNames(info.description).orEmpty().map { rule -> rule to info }
}

/**
 * Fails when two warnings of ArchUnit Lens in [highlights] share the element and the requirement, or when one warning names
 * a rule twice. Rules that report the same requirement on the same element share a warning, so a harness that counts the
 * rules of warnings sees a duplicate or a missed merge only through this check.
 */
internal fun assertOneWarningPerElementAndRequirement(highlights: List<HighlightInfo>) {
    val warnings = highlights.mapNotNull { info -> violatedRuleNames(info.description)?.let { info to it } }
    val shared = warnings
        .groupBy { (info, _) -> Triple(info.startOffset, info.endOffset, info.description.orEmpty().lines().getOrElse(1) { "" }) }
        .filterValues { it.size > 1 }
        .map { (key, group) -> "$key: ${group.map { it.second }}" }
    assertTrue("Warnings that share the element and the requirement: $shared", shared.isEmpty())
    val repeated = warnings.map { it.second }.filter { it.size != it.distinct().size }
    assertTrue("Warnings that name a rule more than once: $repeated", repeated.isEmpty())
}
