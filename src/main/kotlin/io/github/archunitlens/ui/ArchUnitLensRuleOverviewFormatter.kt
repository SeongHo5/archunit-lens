package io.github.archunitlens.ui

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleIndexingStatus
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason

/**
 * User-selected filters for the rule overview surface.
 */
internal data class RuleOverviewFilter(
    val showSupported: Boolean = true,
    val showUnsupported: Boolean = true,
    val searchQuery: String = "",
    val currentPackage: String? = null,
    val currentPackageOnly: Boolean = false,
    val showDiagnostics: Boolean = true,
)

/**
 * UI-ready rule overview row data resolved under the caller's read-action boundary.
 */
internal data class RuleOverviewItem(
    val discovery: DiscoveredArchRule,
    val sourceFileName: String?,
    val sourceFileUrl: String? = null,
)

/**
 * Causes of an empty overview that cannot be derived from the scan metrics.
 *
 * [archUnitOnClasspath] is `null` when it was not checked, which suppresses the corresponding cause line.
 */
internal data class RuleOverviewEmptyStateDiagnosis(
    val archUnitOnClasspath: Boolean? = null,
)

/**
 * Builds the textual rule overview shown in the ArchUnit Lens tool window.
 */
internal object ArchUnitLensRuleOverviewFormatter {
    fun render(
        discoveries: List<RuleOverviewItem>,
        metrics: ArchRuleScanMetrics,
        filter: RuleOverviewFilter = RuleOverviewFilter(),
        emptyStateDiagnosis: RuleOverviewEmptyStateDiagnosis = RuleOverviewEmptyStateDiagnosis(),
    ): String = buildString {
        appendLine(ArchUnitLensBundle.message("overview.title"))
        appendLine()
        appendFilterSummary(filter)
        if (filter.showDiagnostics) {
            appendLine(
                ArchUnitLensBundle.message(
                    "overview.scan",
                    metrics.indexedJavaCandidateFiles,
                    metrics.archRuleCandidateFiles,
                    metrics.archRuleSources,
                    metrics.supportedRules,
                    metrics.unsupportedRules,
                    metrics.durationMs,
                    metrics.packageLookupCacheEntries,
                    metrics.packageLookupCacheHits,
                    metrics.packageLookupCacheMisses,
                    metrics.indexingStatus.label(),
                    metrics.staleCacheFallback.label(),
                ),
            )
            if (metrics.excludedCandidateFiles > 0) {
                appendLine(
                    ArchUnitLensBundle.message(
                        "overview.scan.excluded",
                        metrics.excludedCandidateFiles,
                        metrics.excludedGeneratedSourceFiles,
                        metrics.excludedDirectoryFiles,
                    ),
                )
            }
            if (metrics.ignoredOutsideSourceRootFiles > 0) {
                appendLine(
                    ArchUnitLensBundle.message("overview.scan.outsideSourceRoot", metrics.ignoredOutsideSourceRootFiles),
                )
            }
        }
        appendLine()

        if (discoveries.isEmpty()) {
            // The metrics are project-wide, so they still count the rules that the current-package lookup filtered out.
            val projectRuleCount = metrics.supportedRules + metrics.unsupportedRules
            if (filter.currentPackageOnly && projectRuleCount > 0) {
                appendLine(ArchUnitLensBundle.message("overview.empty.packageFiltered", projectRuleCount))
                appendLine(ArchUnitLensBundle.message("overview.empty.packageFiltered.hint"))
            } else {
                appendNoRulesDiscovered(metrics, emptyStateDiagnosis)
            }
            return@buildString
        }

        val visibleDiscoveries = filteredDiscoveries(discoveries, filter)
        if (visibleDiscoveries.isEmpty()) {
            appendLine(ArchUnitLensBundle.message("overview.empty.filtered"))
            return@buildString
        }

        visibleDiscoveries
            .groupBy { it.discovery.groupLabel() }
            .forEach { (group, groupDiscoveries) ->
                appendLine(group)
                groupDiscoveries.forEachIndexed { index, item ->
                    append(renderRule(item, index + 1, filter.showDiagnostics))
                }
            }
    }

    fun filteredDiscoveries(
        discoveries: List<RuleOverviewItem>,
        filter: RuleOverviewFilter,
    ): List<RuleOverviewItem> = discoveries
        .filter { filter.showSupported || it.discovery.liveRule == null }
        .filter { filter.showUnsupported || it.discovery.liveRule != null }
        .filter { it.matchesSearch(filter.searchQuery) }
        .sortedWith(
            compareBy<RuleOverviewItem> { it.discovery.liveRule == null }
                .thenBy { it.discovery.descriptor.subject.label() }
                .thenBy { it.discovery.ruleName },
        )

    fun renderDetails(
        item: RuleOverviewItem,
        currentPackage: String?,
    ): String = buildString {
        append(renderRule(item, index = 1, includeDiagnostic = true))
        appendLine(
            currentPackage?.let { ArchUnitLensBundle.message("overview.currentPackage", it) }
                ?: ArchUnitLensBundle.message("overview.currentPackage.none"),
        )
    }

    private fun StringBuilder.appendNoRulesDiscovered(
        metrics: ArchRuleScanMetrics,
        diagnosis: RuleOverviewEmptyStateDiagnosis,
    ) {
        appendLine(ArchUnitLensBundle.message("overview.empty.noRules"))
        appendLine(ArchUnitLensBundle.message("overview.empty.guidance"))
        val causes = buildList {
            if (diagnosis.archUnitOnClasspath == false) {
                add(ArchUnitLensBundle.message("overview.empty.cause.noArchUnit"))
            }
            if (metrics.excludedCandidateFiles > 0) {
                add(
                    ArchUnitLensBundle.message(
                        "overview.empty.cause.excluded",
                        metrics.excludedCandidateFiles,
                        metrics.excludedGeneratedSourceFiles,
                        metrics.excludedDirectoryFiles,
                    ),
                )
            }
            if (metrics.ignoredOutsideSourceRootFiles > 0) {
                add(ArchUnitLensBundle.message("overview.empty.cause.outsideSourceRoot", metrics.ignoredOutsideSourceRootFiles))
            }
            if (metrics.indexedJavaCandidateFiles > 0 && metrics.archRuleSources == 0) {
                add(ArchUnitLensBundle.message("overview.empty.cause.formMismatch", metrics.indexedJavaCandidateFiles))
            }
        }
        if (causes.isEmpty()) return
        appendLine()
        appendLine(ArchUnitLensBundle.message("overview.empty.cause.header"))
        causes.forEach(::appendLine)
    }

    private fun StringBuilder.appendFilterSummary(filter: RuleOverviewFilter) {
        appendLine(
            ArchUnitLensBundle.message(
                "overview.filter.summary",
                filter.searchQuery.ifBlank { ArchUnitLensBundle.message("overview.filter.search.empty") },
                filter.showSupported.label(),
                filter.showUnsupported.label(),
                filter.currentPackageOnly.label(),
            ),
        )
        appendLine(
            filter.currentPackage?.let { ArchUnitLensBundle.message("overview.currentPackage", it) }
                ?: ArchUnitLensBundle.message("overview.currentPackage.none"),
        )
    }

    private fun renderRule(
        item: RuleOverviewItem,
        index: Int,
        includeDiagnostic: Boolean,
    ): String = buildString {
        val discovery = item.discovery
        val descriptor = discovery.descriptor
        appendLine(ArchUnitLensBundle.message("overview.rule.index", index, discovery.ruleName))
        appendLine(indented("overview.status", descriptor.supportStatus.label()))
        appendLine(indented("overview.subject", descriptor.subject.label()))
        appendLine(indented("overview.polarity", descriptor.polarity.label()))
        appendLine(indented("overview.scope", descriptor.scope.label()))
        appendLine(indented("overview.predicate", descriptor.predicate.display()))
        appendLine(indented("overview.condition", descriptor.condition.display()))
        descriptor.reason?.let { appendLine(indented("overview.reason", it)) }
        appendLine(indented("overview.source", item.sourceFileName ?: discovery.ruleName))
        if (includeDiagnostic) {
            appendLine(indented("overview.diagnostic", discovery.diagnostic()))
        }
        appendLine()
    }

    private fun DiscoveredArchRule.groupLabel(): String = if (liveRule != null) {
        ArchUnitLensBundle.message("overview.group.supported", descriptor.subject.label())
    } else {
        ArchUnitLensBundle.message("overview.group.unsupported", unsupportedReasonLabel().orEmpty())
    }

    private fun DiscoveredArchRule.diagnostic(): String = if (liveRule != null) {
        ArchUnitLensBundle.message("overview.diagnostic.supported")
    } else {
        ArchUnitLensBundle.message("overview.diagnostic.unsupported", unsupportedReasonLabel().orEmpty())
    }

    private fun RuleOverviewItem.matchesSearch(searchQuery: String): Boolean {
        val query = searchQuery.trim()
        if (query.isEmpty()) return true
        val descriptor = discovery.descriptor
        val haystack = listOfNotNull(
            discovery.ruleName,
            descriptor.subject.label(),
            descriptor.polarity.label(),
            descriptor.scope.label(),
            descriptor.predicate.display(),
            descriptor.condition.display(),
            descriptor.reason,
            descriptor.supportStatus.label(),
            discovery.unsupportedReasonLabel(),
            sourceFileName,
        )
        return haystack.any { it.contains(query, ignoreCase = true) }
    }

    private fun DiscoveredArchRule.unsupportedReasonLabel(): String? = when (val status = descriptor.supportStatus) {
        SupportStatus.Supported -> null
        is SupportStatus.Unsupported -> status.reason.label()
    }

    private fun SupportStatus.label(): String = when (this) {
        SupportStatus.Supported -> ArchUnitLensBundle.message("overview.status.supported")
        is SupportStatus.Unsupported -> ArchUnitLensBundle.message("overview.status.unsupported", reason.label())
    }

    private fun SubjectKind.label(): String = when (this) {
        SubjectKind.Classes -> ArchUnitLensBundle.message("overview.subject.classes")
        SubjectKind.SingleClass -> ArchUnitLensBundle.message("overview.subject.singleClass")
        SubjectKind.Members -> ArchUnitLensBundle.message("overview.subject.members")
        SubjectKind.Fields -> ArchUnitLensBundle.message("overview.subject.fields")
        SubjectKind.CodeUnits -> ArchUnitLensBundle.message("overview.subject.codeUnits")
        SubjectKind.Constructors -> ArchUnitLensBundle.message("overview.subject.constructors")
        SubjectKind.Methods -> ArchUnitLensBundle.message("overview.subject.methods")
        is SubjectKind.CustomTransformer -> ArchUnitLensBundle.message(
            "overview.subject.custom",
            description ?: ArchUnitLensBundle.message("overview.subject.unknown"),
        )
    }

    private fun AnalyzeScope.label(): String = when (this) {
        AnalyzeScope.All -> ArchUnitLensBundle.message("overview.scope.all")
        AnalyzeScope.Unknown -> ArchUnitLensBundle.message("overview.scope.unknown")
        is AnalyzeScope.Packages -> ArchUnitLensBundle.message("overview.scope.packages", packageNames.joinToString(separator = ","))
    }

    private fun RulePolarity.label(): String = when (this) {
        RulePolarity.POSITIVE -> ArchUnitLensBundle.message("overview.polarity.positive")
        RulePolarity.NEGATIVE -> ArchUnitLensBundle.message("overview.polarity.negative")
    }

    private fun ArchRuleIndexingStatus.label(): String = when (this) {
        ArchRuleIndexingStatus.SMART -> ArchUnitLensBundle.message("overview.indexing.smart")
        ArchRuleIndexingStatus.INDEXING -> ArchUnitLensBundle.message("overview.indexing.indexing")
    }

    private fun Boolean.label(): String = if (this) {
        ArchUnitLensBundle.message("overview.boolean.yes")
    } else {
        ArchUnitLensBundle.message("overview.boolean.no")
    }

    private fun UnsupportedReason.label(): String = when (this) {
        UnsupportedReason.UnsupportedMultiPackageRuleShape -> ArchUnitLensBundle.message(
            "overview.unsupported.multiPackageRuleShape",
        )
        UnsupportedReason.CustomOrMetaAnnotationPredicates -> ArchUnitLensBundle.message(
            "overview.unsupported.customOrMetaAnnotationPredicates",
        )
        UnsupportedReason.HelperBackedCustomCondition -> ArchUnitLensBundle.message(
            "overview.unsupported.helperBackedCustomCondition",
        )
        is UnsupportedReason.UnsupportedEntryPoint -> ArchUnitLensBundle.message("overview.unsupported.entryPoint", entryPoint)
        is UnsupportedReason.InvalidArity -> ArchUnitLensBundle.message(
            "overview.unsupported.invalidArity",
            methodName,
            expected,
            actual,
        )
        is UnsupportedReason.UnsupportedArgument -> ArchUnitLensBundle.message(
            "overview.unsupported.argument",
            methodName,
            position + 1,
            kind,
        )
        is UnsupportedReason.UnresolvedSymbol -> ArchUnitLensBundle.message(
            "overview.unsupported.unresolved",
            methodName,
            symbol,
        )
        UnsupportedReason.UnsupportedOrAmbiguousRuleChain -> ArchUnitLensBundle.message("overview.unsupported.ambiguous")
    }

    private fun PredicateExpr.display(): String = when (this) {
        PredicateExpr.All -> "all"
        is PredicateExpr.Leaf -> predicate
        is PredicateExpr.AreAnnotatedWith -> "areAnnotatedWith($qualifiedName)"
        is PredicateExpr.AreNotAnnotatedWith -> "areNotAnnotatedWith($qualifiedName)"
        is PredicateExpr.AreMetaAnnotatedWith -> "${if (expected) "are" else "areNot"}MetaAnnotatedWith($qualifiedName)"
        is PredicateExpr.AreAssignableTo -> "${if (expected) "are" else "areNot"}AssignableTo($qualifiedName)"
        is PredicateExpr.Implement -> "${if (expected) "implement" else "doNotImplement"}($qualifiedName)"
        is PredicateExpr.ResideInPackages -> "resideInPackages(${patterns.joinToString()})"
        is PredicateExpr.HaveSimpleNameEndingWith -> "haveSimpleNameEndingWith($suffix)"
        is PredicateExpr.HaveSimpleNameNotEndingWith -> "haveSimpleNameNotEndingWith($suffix)"
        is PredicateExpr.AreInterfaces -> if (expected) "areInterfaces" else "areNotInterfaces"
        is PredicateExpr.AreEnums -> if (expected) "areEnums" else "areNotEnums"
        is PredicateExpr.AreRecords -> if (expected) "areRecords" else "areNotRecords"
        is PredicateExpr.And -> "(${left.display()} AND ${right.display()})"
        is PredicateExpr.Or -> "(${left.display()} OR ${right.display()})"
    }

    private fun ConditionExpr.display(): String = when (this) {
        is ConditionExpr.Leaf -> condition
        is ConditionExpr.BeAnnotatedWith -> if (required) {
            "beAnnotatedWith($qualifiedName)"
        } else {
            "notBeAnnotatedWith($qualifiedName)"
        }
        is ConditionExpr.ResideInPackages -> "resideInPackages(${patterns.joinToString()})"
        is ConditionExpr.HaveSimpleNameEndingWith -> if (required) {
            "haveSimpleNameEndingWith($suffix)"
        } else {
            "haveSimpleNameNotEndingWith($suffix)"
        }
        is ConditionExpr.BeInterfaces -> if (required) "beInterfaces" else "notBeInterfaces"
        is ConditionExpr.BeEnums -> if (required) "beEnums" else "notBeEnums"
        is ConditionExpr.BeRecords -> if (required) "beRecords" else "notBeRecords"
        is ConditionExpr.HaveModifier -> if (required) {
            "haveModifier(${modifier.name})"
        } else {
            "notHaveModifier(${modifier.name})"
        }
        is ConditionExpr.BeMetaAnnotatedWith -> if (required) {
            "beMetaAnnotatedWith($qualifiedName)"
        } else {
            "notBeMetaAnnotatedWith($qualifiedName)"
        }
        is ConditionExpr.BeAssignableTo -> "beAssignableTo($qualifiedName)"
        is ConditionExpr.AccessField -> "accessField($ownerQualifiedName.$fieldName)"
        is ConditionExpr.CallMethod -> "callMethod($ownerQualifiedName.$methodName(${parameterTypeQualifiedNames.joinToString()}))"
        is ConditionExpr.CallConstructor -> "callConstructor($ownerQualifiedName(${parameterTypeQualifiedNames.joinToString()}))"
        is ConditionExpr.And -> "(${left.display()} AND ${right.display()})"
        is ConditionExpr.Or -> "(${left.display()} OR ${right.display()})"
    }

    private fun indented(
        key: String,
        vararg params: Any,
    ): String = "   " + ArchUnitLensBundle.message(key, *params)
}
