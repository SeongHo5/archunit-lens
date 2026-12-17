package io.github.archunitlens.ui

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.VersionBehaviorTable
import io.github.archunitlens.rules.shownRuleNames

/**
 * User-selected filters for the rule overview surface.
 */
internal data class RuleOverviewFilter(
    val showSupported: Boolean = true,
    val showUnsupported: Boolean = true,
    val showUnconfirmed: Boolean = true,
    val searchQuery: String = "",
    val currentPackage: String? = null,
    val currentPackageOnly: Boolean = false,
    val showDiagnostics: Boolean = true,
)

/**
 * UI-ready rule overview row data resolved under the caller's read-action boundary. [shownName] is the name of the rule
 * among the rules the overview holds, see [withShownNames]. [declaringModule] is the module of the rule's file.
 * [showPathModules] is set in a project of several modules, where each "Run by" line names the module whose classpath
 * it imports.
 */
internal data class RuleOverviewItem(
    val discovery: DiscoveredArchRule,
    val sourceFileName: String?,
    val sourceFileUrl: String? = null,
    val shownName: String = discovery.id.label,
    val showPathModules: Boolean = false,
    val declaringModule: String? = null,
)

/**
 * [this] with each rule named by [shownRuleNames] among all of them. The overview names the rules it holds before the
 * search and the status filters, so a row keeps its text while the filters change.
 */
internal fun List<RuleOverviewItem>.withShownNames(): List<RuleOverviewItem> {
    val names = shownRuleNames(this, { it.discovery.id }, RuleOverviewItem::declaringModule)
    return map { it.copy(shownName = names.getValue(it)) }
}

/** What an overview row says about a rule: evaluated, listed only, or listed because no test class that ArchUnit Lens sees runs it. */
internal enum class RuleOverviewStatus {
    /** Evaluated while editing. */
    LIVE,

    /** Listed with a reason, but no editor warning is registered. */
    METADATA_ONLY,

    /** No test class that ArchUnit Lens can see runs the rule, so it is not evaluated (execution path unconfirmed). */
    UNCONFIRMED,
}

internal fun RuleOverviewItem.status(): RuleOverviewStatus = when {
    discovery.liveRule != null -> RuleOverviewStatus.LIVE
    discovery.executionPathUnconfirmed -> RuleOverviewStatus.UNCONFIRMED
    else -> RuleOverviewStatus.METADATA_ONLY
}

/**
 * The short text after the name of a row: why the rule is not evaluated, or `null` for a live rule and for a
 * metadata-only rule that has no reason.
 */
internal fun RuleOverviewItem.statusReason(): String? = when (status()) {
    RuleOverviewStatus.LIVE -> null
    RuleOverviewStatus.UNCONFIRMED -> ArchUnitLensBundle.message("overview.status.unconfirmed")
    RuleOverviewStatus.METADATA_ONLY -> (discovery.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason?.label()
}

/** [count] rules that are not evaluated for the same [reason]. */
internal data class RuleOverviewReasonCount(
    val reason: String,
    val count: Int,
)

/**
 * The rules of an overview by status: [total] is [live] + [metadataOnly] + [unconfirmed], and [reasons] counts the rules
 * that are not evaluated by the text of their reason, the largest first.
 */
internal data class RuleOverviewSummary(
    val total: Int,
    val live: Int,
    val metadataOnly: Int,
    val unconfirmed: Int,
    val reasons: List<RuleOverviewReasonCount>,
)

/**
 * One rule file of the overview tree: the rules of [items] that the file of [fileUrl] declares, in the order of the
 * names the rows show. [fileName] is the name of the file; [location] is set only when another listed file has the
 * same name, to tell them apart: the directory of the file, after its module when those files are in different modules.
 */
internal data class RuleOverviewFileGroup(
    val fileUrl: String?,
    val fileName: String,
    val location: String?,
    val items: List<RuleOverviewItem>,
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
                ),
            )
            if (metrics.unconfirmedRules > 0) {
                appendLine(ArchUnitLensBundle.message("overview.scan.unconfirmed", metrics.unconfirmedRules))
            }
            if (metrics.archIgnoredMembers > 0) {
                appendLine(ArchUnitLensBundle.message("overview.scan.archIgnored", metrics.archIgnoredMembers))
            }
            if (metrics.unresolvedAnnotationMembers > 0) {
                appendLine(ArchUnitLensBundle.message("overview.scan.unresolvedAnnotation", metrics.unresolvedAnnotationMembers))
            }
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
            // The metrics are project-wide, so they still count the rules that the current-file lookup filtered out.
            val projectRuleCount = metrics.supportedRules + metrics.unsupportedRules + metrics.unconfirmedRules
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
            .sortedWith(
                compareBy<RuleOverviewItem> { it.discovery.statusOrder() }
                    .thenBy { it.discovery.descriptor.subject.label() }
                    .then(SHOWN_NAME_ORDER),
            )
            .groupBy { it.discovery.groupLabel() }
            .forEach { (group, groupDiscoveries) ->
                appendLine(group)
                groupDiscoveries.forEachIndexed { index, item ->
                    append(renderRule(item, index + 1, filter.showDiagnostics))
                }
            }
    }

    /** Counts [discoveries] by status and by the reason that keeps a rule from being evaluated. */
    fun summarize(discoveries: List<RuleOverviewItem>): RuleOverviewSummary {
        val statuses = discoveries.groupingBy { it.status() }.eachCount()
        val reasons = discoveries
            .filter { it.status() != RuleOverviewStatus.LIVE }
            .mapNotNull { it.statusReason() }
            .groupingBy { it }
            .eachCount()
            .map { (reason, count) -> RuleOverviewReasonCount(reason, count) }
            .sortedWith(compareByDescending<RuleOverviewReasonCount> { it.count }.thenBy { it.reason })
        return RuleOverviewSummary(
            total = discoveries.size,
            live = statuses[RuleOverviewStatus.LIVE] ?: 0,
            metadataOnly = statuses[RuleOverviewStatus.METADATA_ONLY] ?: 0,
            unconfirmed = statuses[RuleOverviewStatus.UNCONFIRMED] ?: 0,
            reasons = reasons,
        )
    }

    /** The rules that [filter] lists, in the alphabetical order of the names that the rows show. */
    fun filteredDiscoveries(
        discoveries: List<RuleOverviewItem>,
        filter: RuleOverviewFilter,
    ): List<RuleOverviewItem> = discoveries
        .filter { filter.showSupported || it.discovery.liveRule == null }
        .filter { filter.showUnsupported || it.discovery.liveRule != null || it.discovery.executionPathUnconfirmed }
        .filter { filter.showUnconfirmed || !it.discovery.executionPathUnconfirmed }
        .filter { it.matchesSearch(filter.searchQuery) }
        .sortedWith(SHOWN_NAME_ORDER)

    /**
     * [shown], as [filteredDiscoveries] orders it, grouped by the file that declares each rule. The files are in the
     * alphabetical order of their names, and each keeps the order of [shown].
     */
    fun groupByFile(shown: List<RuleOverviewItem>): List<RuleOverviewFileGroup> {
        val byFile = shown.groupBy { it.sourceFileUrl }
        val names = byFile.mapValues { (_, items) -> items.first().sourceFileName ?: ArchUnitLensBundle.message("overview.file.unknown") }
        // The modules of the files of each name; a location names the module only when files of its name differ in it.
        val modulesByName = byFile.entries.groupBy({ names.getValue(it.key) }, { it.value.first().declaringModule })
        return byFile
            .map { (url, items) ->
                val name = names.getValue(url)
                val modules = modulesByName.getValue(name)
                val location = if (modules.size > 1) {
                    fileLocation(url, items.first().declaringModule.takeIf { modules.distinct().size > 1 })
                } else {
                    null
                }
                RuleOverviewFileGroup(url, name, location, items)
            }
            .sortedWith(
                compareBy<RuleOverviewFileGroup, String>(String.CASE_INSENSITIVE_ORDER) { it.fileName }
                    .thenBy { it.location.orEmpty() }
                    .thenBy { it.fileUrl.orEmpty() },
            )
    }

    fun renderDetails(
        item: RuleOverviewItem,
        currentPackage: String?,
    ): String = buildString {
        append(renderRule(item, index = 1, includeDiagnostic = true))
        appendCurrentPackage(currentPackage)
    }

    /** The details of a rule file: its name and the details of each rule it declares that the filters list. */
    fun renderFileDetails(
        group: RuleOverviewFileGroup,
        currentPackage: String?,
    ): String = buildString {
        appendLine(ArchUnitLensBundle.message("overview.file", group.fileName, group.items.size))
        group.location?.let { appendLine(indented("overview.file.location", it)) }
        appendLine()
        group.items.forEachIndexed { index, item -> append(renderRule(item, index + 1, includeDiagnostic = true)) }
        appendCurrentPackage(currentPackage)
    }

    /**
     * The name of the method whose call keeps a rule field from being evaluated, when its unsupported reason names one,
     * or `null`. The editor highlights that call in the rule file when exactly one call of the chain matches it.
     */
    fun unevaluatedCallName(item: RuleOverviewItem): String? {
        if (item.status() != RuleOverviewStatus.METADATA_ONLY || item.discovery.id.kind != RuleMemberKind.FIELD) return null
        return when (val reason = (item.discovery.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason) {
            is UnsupportedReason.InvalidArity -> reason.methodName
            is UnsupportedReason.UnsupportedArgument -> reason.methodName
            is UnsupportedReason.UnresolvedSymbol -> reason.methodName
            else -> null
        }
    }

    private fun StringBuilder.appendCurrentPackage(currentPackage: String?) {
        appendLine(
            currentPackage?.let { ArchUnitLensBundle.message("overview.currentPackage", it) }
                ?: ArchUnitLensBundle.message("overview.currentPackage.none"),
        )
    }

    /** The module and the directory of a file, from its URL, such as `[app] /src/test/java/com/example`. */
    private fun fileLocation(
        url: String?,
        module: String?,
    ): String? {
        val directory = url?.substringAfter("://")?.substringBeforeLast('/', missingDelimiterValue = "")?.takeIf { it.isNotEmpty() }
        return listOfNotNull(module?.let { "[$it]" }, directory).joinToString(" ").takeIf { it.isNotEmpty() }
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
            if (metrics.archIgnoredMembers > 0) {
                add(ArchUnitLensBundle.message("overview.empty.cause.archIgnored", metrics.archIgnoredMembers))
            }
            if (metrics.unresolvedAnnotationMembers > 0) {
                add(ArchUnitLensBundle.message("overview.empty.cause.unresolvedAnnotation", metrics.unresolvedAnnotationMembers))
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
                filter.showUnconfirmed.label(),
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
        appendLine(ArchUnitLensBundle.message("overview.rule.index", index, item.shownName))
        appendLine(indented("overview.status", discovery.statusLabel()))
        discovery.statusHint()?.let { appendLine(indented("overview.hint", it)) }
        appendLine(indented("overview.subject", descriptor.subject.label()))
        if (discovery.hasRuleCallChain()) {
            appendLine(indented("overview.polarity", descriptor.polarity.label()))
        }
        if (!discovery.executionPathUnconfirmed) appendLine(indented("overview.scope", descriptor.scope.label()))
        discovery.executionPathLines(item.showPathModules).forEach { appendLine("   $it") }
        discovery.verdictBaselineLine()?.let(::appendLine)
        if (discovery.hasRuleCallChain()) {
            appendLine(indented("overview.predicate", descriptor.predicate.display()))
            appendLine(indented("overview.condition", descriptor.condition.display()))
        }
        descriptor.reason?.let { appendLine(indented("overview.reason", it)) }
        appendLine(indented("overview.source", item.sourceFileName ?: item.shownName))
        if (includeDiagnostic) {
            appendLine(indented("overview.diagnostic", discovery.diagnostic()))
        }
        appendLine()
    }

    /** Live rules first, then metadata-only rules, then rules that no test class runs. */
    private fun DiscoveredArchRule.statusOrder(): Int = when {
        liveRule != null -> 0
        executionPathUnconfirmed -> 2
        else -> 1
    }

    private fun DiscoveredArchRule.groupLabel(): String = when {
        liveRule != null -> ArchUnitLensBundle.message("overview.group.supported", descriptor.subject.label())
        executionPathUnconfirmed -> ArchUnitLensBundle.message("overview.group.unconfirmed")
        else -> ArchUnitLensBundle.message("overview.group.unsupported", unsupportedReasonLabel().orEmpty())
    }

    private fun DiscoveredArchRule.diagnostic(): String = when {
        liveRule != null -> ArchUnitLensBundle.message("overview.diagnostic.supported")
        executionPathUnconfirmed -> ArchUnitLensBundle.message("overview.diagnostic.unconfirmed")
        else -> ArchUnitLensBundle.message("overview.diagnostic.unsupported", unsupportedReasonLabel().orEmpty())
    }

    private fun RuleOverviewItem.matchesSearch(searchQuery: String): Boolean {
        val query = searchQuery.trim()
        if (query.isEmpty()) return true
        val descriptor = discovery.descriptor
        val callChainLines = if (discovery.hasRuleCallChain()) {
            listOf(descriptor.polarity.label(), descriptor.predicate.display(), descriptor.condition.display())
        } else {
            emptyList()
        }
        val haystack = listOfNotNull(
            shownName,
            descriptor.subject.label(),
            // An unconfirmed rule shows no scope, so its scope is not searched either.
            descriptor.scope.label().takeUnless { discovery.executionPathUnconfirmed },
            descriptor.reason,
            discovery.statusLabel(),
            discovery.unsupportedReasonLabel(),
            discovery.statusHint(),
            sourceFileName,
        ) + callChainLines + discovery.executionPaths.map { it.label(showPathModules) }
        return haystack.any { it.contains(query, ignoreCase = true) }
    }

    private fun DiscoveredArchRule.executionPathLines(showModules: Boolean): List<String> = executionPaths.map { it.label(showModules) }
        .ifEmpty { listOf(ArchUnitLensBundle.message("overview.executionPath.none")) }

    /**
     * The ArchUnit and javac versions that the version-dependent verdicts of a live rule follow, over all test classes
     * that run it; a version outside [VersionBehaviorTable] is marked as not verified.
     */
    private fun DiscoveredArchRule.verdictBaselineLine(): String? {
        if (liveRule == null || executionPaths.isEmpty()) return null
        val archUnit = executionPaths.map { it.baseline.archUnit }.distinct().sortedWith(nullsLast(naturalOrder()))
            .map { version -> version?.let { baselineLabel(it.toString(), VersionBehaviorTable.isKnownArchUnit(it)) } ?: unknownBaseline() }
        val javac = executionPaths.flatMap { it.baseline.javac.ifEmpty { listOf(null) } }.distinct().sortedWith(nullsLast(naturalOrder()))
            .map { feature -> feature?.let { baselineLabel(it.toString(), VersionBehaviorTable.isKnownJavac(it)) } ?: unknownBaseline() }
        return indented("overview.baseline", archUnit.distinct().joinToString(", "), javac.distinct().joinToString(", "))
    }

    private fun baselineLabel(
        version: String,
        known: Boolean,
    ): String = if (known) version else ArchUnitLensBundle.message("overview.baseline.unverified", version)

    private fun unknownBaseline(): String = ArchUnitLensBundle.message("overview.baseline.unknown")

    /** Without a rule call chain the polarity, predicate, and condition are placeholders, so they are neither shown nor searched. */
    private fun DiscoveredArchRule.hasRuleCallChain(): Boolean = descriptor.subject != SubjectKind.NotDetermined

    private fun DiscoveredArchRule.unsupportedReasonLabel(): String? = when (val status = descriptor.supportStatus) {
        SupportStatus.Supported -> null
        is SupportStatus.Unsupported -> status.reason.label()
    }

    private fun RulePolarity.label(): String = when (this) {
        RulePolarity.POSITIVE -> ArchUnitLensBundle.message("overview.polarity.positive")
        RulePolarity.NEGATIVE -> ArchUnitLensBundle.message("overview.polarity.negative")
    }

    private fun Boolean.label(): String = if (this) {
        ArchUnitLensBundle.message("overview.boolean.yes")
    } else {
        ArchUnitLensBundle.message("overview.boolean.no")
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
        is PredicateExpr.ResideOutsideOfPackages -> "resideOutsideOfPackages(${patterns.joinToString()})"
        is PredicateExpr.HaveSimpleNameEndingWith -> "haveSimpleNameEndingWith($suffix)"
        is PredicateExpr.HaveSimpleNameNotEndingWith -> "haveSimpleNameNotEndingWith($suffix)"
        is PredicateExpr.HaveSimpleName -> "${if (expected) "haveSimpleName" else "doNotHaveSimpleName"}($name)"
        is PredicateExpr.HaveSimpleNameStartingWith ->
            "${if (expected) "haveSimpleNameStartingWith" else "haveSimpleNameNotStartingWith"}($prefix)"
        is PredicateExpr.HaveSimpleNameContaining ->
            "${if (expected) "haveSimpleNameContaining" else "haveSimpleNameNotContaining"}($infix)"
        is PredicateExpr.HaveFullyQualifiedName ->
            "${if (expected) "haveFullyQualifiedName" else "doNotHaveFullyQualifiedName"}($name)"
        is PredicateExpr.HaveNameMatching -> "${if (expected) "haveNameMatching" else "haveNameNotMatching"}($pattern)"
        is PredicateExpr.HavePosition -> ArchRuleParser.positionPredicateName(position, expected)
        is PredicateExpr.HaveVisibility -> ArchRuleParser.visibilityPredicateName(visibility, expected)
        is PredicateExpr.HaveModifier -> "${if (expected) "haveModifier" else "doNotHaveModifier"}(${modifier.name})"
        is PredicateExpr.AreAnnotations -> if (expected) "areAnnotations" else "areNotAnnotations"
        is PredicateExpr.AreAssignableFrom -> "${if (expected) "are" else "areNot"}AssignableFrom($qualifiedName)"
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
        is ConditionExpr.ResideOutsideOfPackages -> "resideOutsideOfPackages(${patterns.joinToString()})"
        is ConditionExpr.HaveSimpleNameEndingWith -> if (required) {
            "haveSimpleNameEndingWith($suffix)"
        } else {
            "haveSimpleNameNotEndingWith($suffix)"
        }
        is ConditionExpr.HaveSimpleName -> "${if (required) "haveSimpleName" else "notHaveSimpleName"}($name)"
        is ConditionExpr.HaveSimpleNameStartingWith ->
            "${if (required) "haveSimpleNameStartingWith" else "haveSimpleNameNotStartingWith"}($prefix)"
        is ConditionExpr.HaveSimpleNameContaining ->
            "${if (required) "haveSimpleNameContaining" else "haveSimpleNameNotContaining"}($infix)"
        is ConditionExpr.HaveFullyQualifiedName ->
            "${if (required) "haveFullyQualifiedName" else "notHaveFullyQualifiedName"}($name)"
        is ConditionExpr.HaveNameMatching -> "${if (required) "haveNameMatching" else "haveNameNotMatching"}($pattern)"
        is ConditionExpr.HavePosition -> ArchRuleParser.positionConditionName(position, required)
        is ConditionExpr.HaveVisibility -> ArchRuleParser.visibilityConditionName(visibility, required)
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
        is ConditionExpr.BeAssignableTo -> "${if (required) "beAssignableTo" else "notBeAssignableTo"}($qualifiedName)"
        is ConditionExpr.BeAssignableFrom -> "${if (required) "beAssignableFrom" else "notBeAssignableFrom"}($qualifiedName)"
        is ConditionExpr.Implement -> "${if (required) "implement" else "notImplement"}($qualifiedName)"
        is ConditionExpr.AccessField -> "accessField($ownerQualifiedName.$fieldName)"
        is ConditionExpr.CallMethod -> "callMethod($ownerQualifiedName.$methodName(${parameterTypeQualifiedNames.joinToString()}))"
        is ConditionExpr.CallConstructor -> "callConstructor($ownerQualifiedName(${parameterTypeQualifiedNames.joinToString()}))"
        // The text of the former exact rule shape, kept so the Rule Overview shows a package dependency ban as before.
        is ConditionExpr.Dependency -> "$dslMethodName.resideInPackages(${targetPackagePatterns.joinToString()})"
        is ConditionExpr.And -> "(${left.display()} AND ${right.display()})"
        is ConditionExpr.Or -> "(${left.display()} OR ${right.display()})"
    }

    private fun indented(
        key: String,
        vararg params: Any,
    ): String = "   " + ArchUnitLensBundle.message(key, *params)
}

/** The rows of the overview by the text they show; ties keep the source file and the declaration apart. */
private val SHOWN_NAME_ORDER: Comparator<RuleOverviewItem> = compareBy<RuleOverviewItem, String>(String.CASE_INSENSITIVE_ORDER) { it.shownName }
    .thenBy { it.shownName }
    .thenBy { it.sourceFileUrl.orEmpty() }
    .thenBy { it.discovery.id.label }
