package io.github.archunitlens.ui

import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.AnnotationSession
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.colors.CodeInsightColors
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.SupportStatus

/**
 * Highlights the call that keeps a discovered `@ArchTest` rule metadata-only, for unsupported reasons that name a call.
 *
 * The highlight has information severity, so it marks the call and explains the Rule Overview reason on hover without
 * counting as a problem of the file. Catch-all reasons name no call and leave only the gutter status of the field.
 */
class ArchRuleUnevaluatedCallAnnotator : Annotator {
    override fun annotate(
        element: PsiElement,
        holder: AnnotationHolder,
    ) {
        val field = element as? PsiField ?: return
        val discovery = holder.currentAnnotationSession.ruleFileStatus().discoveryFor(field) ?: return
        val reason = (discovery.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason ?: return
        val call = RuleFileStatus.unevaluatedCall(field, reason) ?: return
        holder.newAnnotation(HighlightSeverity.INFORMATION, ArchUnitLensBundle.message("ruleFile.call.unevaluated", reason.label()))
            .range(call.nameAndArgumentsRange())
            .textAttributes(CodeInsightColors.WEAK_WARNING_ATTRIBUTES)
            .create()
    }
}

/** The rule-file status lookups of this session, which highlights one file, so the file is checked once per session. */
private fun AnnotationSession.ruleFileStatus(): RuleFileStatus.Lookups = getUserData(RULE_FILE_STATUS_LOOKUPS)
    ?: RuleFileStatus.Lookups().also { putUserData(RULE_FILE_STATUS_LOOKUPS, it) }

private val RULE_FILE_STATUS_LOOKUPS = Key.create<RuleFileStatus.Lookups>("archUnitLens.ruleFileStatusLookups")
