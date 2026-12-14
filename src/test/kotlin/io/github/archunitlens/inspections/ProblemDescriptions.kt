package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInspection.ex.QuickFixWrapper
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.quickfix.GoToArchRuleQuickFix
import org.junit.Assert.assertTrue

/**
 * The rule labels on the first line of a warning [description] of ArchUnit Lens (`Class.member`, see
 * `RuleId.label`), one for a warning of a single rule and several when rules that report the same detail on the same
 * element share a warning; `null` for any other description.
 */
internal fun violatedRuleLabels(description: String?): List<String>? {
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
 * The member names of the rules that [violatedRuleLabels] finds in [description], in the same order: the names that
 * the ArchUnit oracle verdicts and most fixtures use. A test that must tell rules of different classes apart uses
 * [violatedRuleLabels].
 */
internal fun violatedRuleNames(description: String?): List<String>? = violatedRuleLabels(description)?.map(::memberNameOf)

/**
 * The member name in a rule label: the part after the last `.`, without the `()` of a method and without the
 * ` [module]` that tells apart rules of equal ids in two modules.
 */
internal fun memberNameOf(label: String): String = label.substringBefore(" [").substringAfterLast('.').removeSuffix("()")

/**
 * The warnings of ArchUnit Lens among [this], in both forms of their message: the warning of one rule and the warning
 * that several rules share.
 */
internal fun List<HighlightInfo>.archUnitLensWarnings(): List<HighlightInfo> = filter { violatedRuleLabels(it.description) != null }

/** Every warning of ArchUnit Lens among [this] once for each rule that it names, paired with that rule's member name. */
internal fun List<HighlightInfo>.archUnitLensWarningsByRule(): List<Pair<String, HighlightInfo>> = flatMap { info ->
    violatedRuleNames(info.description).orEmpty().map { rule -> rule to info }
}

/**
 * Fails when two warnings of ArchUnit Lens in [highlights] share the element and the requirement, or when one warning names
 * a rule twice. Rules that report the same requirement on the same element share a warning, so a harness that counts the
 * rules of warnings sees a duplicate or a missed merge only through this check.
 *
 * Two rules can have the same label, for example classes of the same name in two modules; a warning that names a label
 * twice names two rules only when its "Go to ArchUnit rule" fixes lead to as many different declarations.
 */
internal fun assertOneWarningPerElementAndRequirement(highlights: List<HighlightInfo>) {
    val warnings = highlights.mapNotNull { info -> violatedRuleLabels(info.description)?.let { info to it } }
    val shared = warnings
        .groupBy { (info, _) -> Triple(info.startOffset, info.endOffset, info.description.orEmpty().lines().getOrElse(1) { "" }) }
        .filterValues { it.size > 1 }
        .map { (key, group) -> "$key: ${group.map { it.second }}" }
    assertTrue("Warnings that share the element and the requirement: $shared", shared.isEmpty())
    val repeated = warnings
        .filter { (info, labels) -> labels.size != labels.distinct().size && info.goToRuleTargets().distinct().size != labels.size }
        .map { it.second }
    assertTrue("Warnings that name a rule more than once: $repeated", repeated.isEmpty())
}

/** The declarations that the "Go to ArchUnit rule" fixes of [this] lead to, as file path and offset. */
internal fun HighlightInfo.goToRuleTargets(): List<Pair<String?, Int?>> {
    val targets = mutableListOf<Pair<String?, Int?>>()
    findRegisteredQuickFix { descriptor, _ ->
        (QuickFixWrapper.unwrap(descriptor.action) as? GoToArchRuleQuickFix)?.let { fix ->
            targets += fix.sourcePointer.virtualFile?.path to fix.sourcePointer.range?.startOffset
        }
        null
    }
    return targets
}
