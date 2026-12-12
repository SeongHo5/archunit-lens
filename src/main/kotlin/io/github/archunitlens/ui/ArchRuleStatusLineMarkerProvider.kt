package io.github.archunitlens.ui

import com.intellij.codeInsight.daemon.GutterIconNavigationHandler
import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor
import com.intellij.icons.AllIcons
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.util.text.HtmlBuilder
import com.intellij.openapi.util.text.HtmlChunk
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiIdentifier
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.SupportStatus
import java.awt.event.MouseEvent
import javax.swing.Icon

/**
 * Shows in the gutter of each discovered `@ArchTest` field or method whether the rule is live or metadata-only.
 *
 * Live rules get [AllIcons.General.InspectionsOK] and metadata-only rules get [AllIcons.General.InspectionsPause]. The
 * tooltip shows the status, subject, and scope of the rule as declared in its own file, and a click shows the rule in
 * the Rule Overview. The scope given by the test classes that run the rule, and whether an `@ArchIgnore` or an
 * inclusion cycle leaves it out or makes it metadata-only, is shown only in the Rule Overview and applied only by the
 * inspection, so the two can differ.
 * Markers are collected in the slow pass because the status comes from parsing the rule file, which resolves symbols.
 */
class ArchRuleStatusLineMarkerProvider : LineMarkerProviderDescriptor() {
    override fun getName(): String = ArchUnitLensBundle.message("ruleFile.marker.name")

    override fun getIcon(): Icon = LIVE_RULE_ICON

    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? = null

    override fun collectSlowLineMarkers(
        elements: List<PsiElement>,
        result: MutableCollection<in LineMarkerInfo<*>>,
    ) {
        for (element in elements) {
            val identifier = element as? PsiIdentifier ?: continue
            val member: PsiMember = when (val parent = identifier.parent) {
                is PsiField -> parent.takeIf { it.nameIdentifier == identifier }
                is PsiMethod -> parent.takeIf { it.nameIdentifier == identifier }
                else -> null
            } ?: continue
            ProgressManager.checkCanceled()
            val discovery = RuleFileStatus.discoveryFor(member) ?: continue
            val fileUrl = member.containingFile.virtualFile?.url ?: continue
            result += statusMarker(identifier, discovery, RuleOverviewSelectionKey(fileUrl, discovery.ruleName))
        }
    }
}

/** Opens the Rule Overview on the rule that a rule-file gutter icon belongs to. */
internal class ShowRuleInOverviewNavigationHandler(
    val key: RuleOverviewSelectionKey,
) : GutterIconNavigationHandler<PsiElement> {
    override fun navigate(
        event: MouseEvent?,
        element: PsiElement,
    ) {
        showRuleInOverview(element.project, key)
    }
}

private fun statusMarker(
    identifier: PsiIdentifier,
    discovery: DiscoveredArchRule,
    key: RuleOverviewSelectionKey,
): LineMarkerInfo<PsiElement> {
    val live = discovery.liveRule != null
    val headline = ArchUnitLensBundle.message(if (live) "ruleFile.marker.live" else "ruleFile.marker.metadataOnly")
    val tooltip = ruleStatusTooltip(headline, discovery)
    return LineMarkerInfo(
        identifier,
        identifier.textRange,
        if (live) LIVE_RULE_ICON else METADATA_ONLY_RULE_ICON,
        { tooltip },
        ShowRuleInOverviewNavigationHandler(key),
        GutterIconRenderer.Alignment.LEFT,
        { headline },
    )
}

private fun ruleStatusTooltip(
    headline: String,
    discovery: DiscoveredArchRule,
): String {
    val descriptor = discovery.descriptor
    val hint = (descriptor.supportStatus as? SupportStatus.Unsupported)?.reason?.hint()
    return HtmlBuilder()
        .append(HtmlChunk.text(headline).bold())
        .br()
        .append(ArchUnitLensBundle.message("overview.status", descriptor.supportStatus.label()))
        .br()
        .apply { if (hint != null) append(ArchUnitLensBundle.message("overview.hint", hint)).br() }
        .append(ArchUnitLensBundle.message("overview.subject", descriptor.subject.label()))
        .br()
        .append(ArchUnitLensBundle.message("overview.scope", descriptor.scope.label()))
        .br()
        .append(ArchUnitLensBundle.message("ruleFile.marker.showInOverview"))
        .wrapWithHtmlBody()
        .toString()
}

private val LIVE_RULE_ICON: Icon = AllIcons.General.InspectionsOK
private val METADATA_ONLY_RULE_ICON: Icon = AllIcons.General.InspectionsPause
