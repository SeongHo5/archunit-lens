package io.github.archunitlens.ui

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason

// Shared by the Rule Overview and the rule-file status display so both show the same text for one rule.

internal fun SupportStatus.label(): String = when (this) {
    SupportStatus.Supported -> ArchUnitLensBundle.message("overview.status.supported")
    is SupportStatus.Unsupported -> ArchUnitLensBundle.message("overview.status.unsupported", reason.label())
}

internal fun SubjectKind.label(): String = when (this) {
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

internal fun AnalyzeScope.label(): String = when (this) {
    AnalyzeScope.All -> ArchUnitLensBundle.message("overview.scope.all")
    AnalyzeScope.Unknown -> ArchUnitLensBundle.message("overview.scope.unknown")
    is AnalyzeScope.Packages -> ArchUnitLensBundle.message("overview.scope.packages", packageNames.joinToString(separator = ","))
}

/** Unsupported reason text shown by the Rule Overview and by rule-file tooltips and call highlights. */
internal fun UnsupportedReason.label(): String = when (this) {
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
