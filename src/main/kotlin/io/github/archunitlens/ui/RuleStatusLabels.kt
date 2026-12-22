package io.github.archunitlens.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.module.ModuleManager
import com.intellij.openapi.project.Project
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.ExecutionPath
import io.github.archunitlens.rules.ExecutionVia
import io.github.archunitlens.rules.PredefinedRuleGap
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedCallKind
import io.github.archunitlens.rules.UnsupportedDeclarationShape
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.VersionBehaviorTable
import javax.swing.Icon

// Shared by the Rule Overview and the rule-file status display so both show the same text and icon for one rule.

/** The icon of a live rule in the rule-file gutter and in the Rule Overview. */
internal val LIVE_RULE_ICON: Icon = AllIcons.General.InspectionsOK

/** The icon of a rule that is not evaluated, whether metadata-only or without a found test class, in the gutter and the Rule Overview. */
internal val METADATA_ONLY_RULE_ICON: Icon = AllIcons.General.InspectionsPause

internal fun SupportStatus.label(): String = when (this) {
    SupportStatus.Supported -> ArchUnitLensBundle.message("overview.status.supported")
    is SupportStatus.Unsupported -> ArchUnitLensBundle.message("overview.status.unsupported", reason.label())
}

/** The status of [this] rule: execution path unconfirmed when no test class runs it, otherwise its support status. */
internal fun DiscoveredArchRule.statusLabel(): String = if (executionPathUnconfirmed) {
    ArchUnitLensBundle.message("overview.status.unconfirmed")
} else {
    descriptor.supportStatus.label()
}

/** What makes [this] rule evaluated, or `null` when nothing is to be done or nothing would help. */
internal fun DiscoveredArchRule.statusHint(): String? = if (executionPathUnconfirmed) {
    ArchUnitLensBundle.message("overview.hint.unconfirmed")
} else {
    (descriptor.supportStatus as? SupportStatus.Unsupported)?.reason?.hint()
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
    SubjectKind.Layers -> ArchUnitLensBundle.message("overview.subject.layers")
    SubjectKind.NotDetermined -> ArchUnitLensBundle.message("overview.subject.notDetermined")
}

internal fun AnalyzeScope.label(): String = when (this) {
    AnalyzeScope.All -> ArchUnitLensBundle.message("overview.scope.all")
    AnalyzeScope.Unknown -> ArchUnitLensBundle.message("overview.scope.unknown")
    is AnalyzeScope.Packages -> if (importOptions.isEmpty()) {
        ArchUnitLensBundle.message("overview.scope.packages", packageNames.joinToString(separator = ","))
    } else {
        ArchUnitLensBundle.message(
            "overview.scope.packagesWithImportOptions",
            packageNames.joinToString(separator = ","),
            importOptions.sorted().joinToString(separator = ",") { it.simpleName },
        )
    }
}

/**
 * One "Run by" line of the Rule Overview: the test class, how it reaches the rule, and the scope it runs it with. With
 * [showModule], as in a project of several modules, the line names the module whose classpath the path imports; a
 * path whose module is not determined says so in any project.
 */
internal fun ExecutionPath.label(showModule: Boolean = false): String {
    val how = when (via) {
        ExecutionVia.DECLARED -> ArchUnitLensBundle.message("overview.executionPath.declared")
        ExecutionVia.INHERITED -> ArchUnitLensBundle.message("overview.executionPath.inherited")
        ExecutionVia.INCLUDED -> ArchUnitLensBundle.message(
            "overview.executionPath.included",
            inclusions.joinToString(" > ") { "${it.fieldOwner.substringAfterLast('.')}.${it.fieldName}" },
        )
    }
    val scopeLabel = if (inclusionCycle) ArchUnitLensBundle.message("overview.executionPath.inclusionCycle") else scope.label()
    val line = ArchUnitLensBundle.message("overview.executionPath", runnableClass, how, scopeLabel)
    return when {
        module == null -> "$line, ${ArchUnitLensBundle.message("overview.module.notDetermined")}"
        showModule -> "$line, ${ArchUnitLensBundle.message("overview.module", module)}"
        else -> line
    }
}

/** The modules whose classpaths the paths of this rule import, for a project of several modules. */
internal fun DiscoveredArchRule.moduleLabel(): String = executionPaths
    .map { it.module ?: ArchUnitLensBundle.message("overview.module.notDetermined") }
    .distinct()
    .joinToString(", ")

/** Unsupported reason text shown by the Rule Overview and by rule-file tooltips and call highlights. */
internal fun UnsupportedReason.label(): String = when (this) {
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
    is UnsupportedReason.UnsupportedCall -> ArchUnitLensBundle.message(kind.labelKey(), methodName)
    UnsupportedReason.UnsupportedOrAmbiguousRuleChain -> ArchUnitLensBundle.message("overview.unsupported.ambiguous")
    is UnsupportedReason.DependenciesOfOlderArchUnit -> ArchUnitLensBundle.message(
        "overview.unsupported.dependenciesOfOlderArchUnit",
        archUnit.toString(),
        VersionBehaviorTable.ArchUnitBehavior.DEPENDENCIES_AS_EVALUATED.since.toString(),
    )
    is UnsupportedReason.UnsupportedDeclaration -> ArchUnitLensBundle.message(shape.labelKey())
    is UnsupportedReason.PredefinedRule -> {
        val version = unknownDefinitionIn
        val gap = gap
        when {
            version != null -> ArchUnitLensBundle.message("overview.unsupported.predefinedRule.unknownVersion", version.toString())
            gap != null -> ArchUnitLensBundle.message("overview.unsupported.predefinedRule.gap", ArchUnitLensBundle.message(gap.descriptionKey()))
            else -> ArchUnitLensBundle.message("overview.unsupported.predefinedRule")
        }
    }
}

/** What the user can change so that ArchUnit Lens evaluates the rule, or null when the reason suggests nothing. */
internal fun UnsupportedReason.hint(): String? = when (this) {
    is UnsupportedReason.UnsupportedDeclaration -> ArchUnitLensBundle.message(shape.hintKey())
    else -> null
}

private fun PredefinedRuleGap.descriptionKey(): String = when (this) {
    PredefinedRuleGap.SUPERTYPE_OF_CALLED_CLASS -> "overview.predefinedRuleGap.supertypeOfCalledClass"
    PredefinedRuleGap.SUPERTYPE_OF_CALLING_CLASS -> "overview.predefinedRuleGap.supertypeOfCallingClass"
    PredefinedRuleGap.TYPE_OF_WRITTEN_FIELD -> "overview.predefinedRuleGap.typeOfWrittenField"
    PredefinedRuleGap.ANNOTATION_OF_ACCESSED_MEMBER -> "overview.predefinedRuleGap.annotationOfAccessedMember"
    PredefinedRuleGap.PACKAGE_OF_DEPENDENT_CLASS -> "overview.predefinedRuleGap.packageOfDependentClass"
    PredefinedRuleGap.GENERATED_ASSERTION_ERROR -> "overview.predefinedRuleGap.generatedAssertionError"
}

private fun UnsupportedCallKind.labelKey(): String = when (this) {
    UnsupportedCallKind.UNKNOWN_METHOD -> "overview.unsupported.call.unknownMethod"
    UnsupportedCallKind.UNSUPPORTED_METHOD -> "overview.unsupported.call.unsupportedMethod"
    UnsupportedCallKind.UNSUPPORTED_AT_POSITION -> "overview.unsupported.call.position"
    UnsupportedCallKind.UNSUPPORTED_FOR_SUBJECT -> "overview.unsupported.call.subject"
    UnsupportedCallKind.UNSUPPORTED_POLARITY -> "overview.unsupported.call.polarity"
    UnsupportedCallKind.UNSUPPORTED_COMBINATION -> "overview.unsupported.call.combination"
    UnsupportedCallKind.MISPLACED_RULE_MODIFIER -> "overview.unsupported.call.misplacedRuleModifier"
    UnsupportedCallKind.INCOMPLETE_CHAIN -> "overview.unsupported.call.incompleteChain"
}

private fun UnsupportedDeclarationShape.labelKey(): String = when (this) {
    UnsupportedDeclarationShape.ARCH_TEST_METHOD -> "overview.unsupported.declaration.archTestMethod"
    UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION -> "overview.unsupported.declaration.ruleLibraryInclusion"
    UnsupportedDeclarationShape.UNRESOLVED_RULE_LIBRARY_INCLUSION -> "overview.unsupported.declaration.unresolvedRuleLibraryInclusion"
    UnsupportedDeclarationShape.NOT_AN_ARCH_RULE_TYPE -> "overview.unsupported.declaration.notAnArchRuleType"
    UnsupportedDeclarationShape.NOT_STATIC -> "overview.unsupported.declaration.notStatic"
    UnsupportedDeclarationShape.NOT_FINAL -> "overview.unsupported.declaration.notFinal"
    UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE -> "overview.unsupported.declaration.archRuleSubtype"
    UnsupportedDeclarationShape.SHARED_ARCHITECTURE -> "overview.unsupported.declaration.sharedArchitecture"
    UnsupportedDeclarationShape.NO_INITIALIZER -> "overview.unsupported.declaration.noInitializer"
    UnsupportedDeclarationShape.WRAPPED_INITIALIZER -> "overview.unsupported.declaration.wrappedInitializer"
    UnsupportedDeclarationShape.REFERENCE_INITIALIZER -> "overview.unsupported.declaration.referenceInitializer"
    UnsupportedDeclarationShape.OTHER_INITIALIZER -> "overview.unsupported.declaration.otherInitializer"
}

private fun UnsupportedDeclarationShape.hintKey(): String = when (this) {
    UnsupportedDeclarationShape.ARCH_TEST_METHOD -> "overview.hint.declaration.archTestMethod"
    UnsupportedDeclarationShape.RULE_LIBRARY_INCLUSION -> "overview.hint.declaration.ruleLibraryInclusion"
    UnsupportedDeclarationShape.UNRESOLVED_RULE_LIBRARY_INCLUSION -> "overview.hint.declaration.unresolvedRuleLibraryInclusion"
    UnsupportedDeclarationShape.NOT_AN_ARCH_RULE_TYPE -> "overview.hint.declaration.notAnArchRuleType"
    UnsupportedDeclarationShape.NOT_STATIC -> "overview.hint.declaration.notStatic"
    UnsupportedDeclarationShape.NOT_FINAL -> "overview.hint.declaration.notFinal"
    UnsupportedDeclarationShape.ARCH_RULE_SUBTYPE -> "overview.hint.declaration.archRuleSubtype"
    UnsupportedDeclarationShape.SHARED_ARCHITECTURE -> "overview.hint.declaration.sharedArchitecture"
    UnsupportedDeclarationShape.NO_INITIALIZER -> "overview.hint.declaration.noInitializer"
    UnsupportedDeclarationShape.WRAPPED_INITIALIZER -> "overview.hint.declaration.wrappedInitializer"
    UnsupportedDeclarationShape.REFERENCE_INITIALIZER -> "overview.hint.declaration.referenceInitializer"
    UnsupportedDeclarationShape.OTHER_INITIALIZER -> "overview.hint.declaration.otherInitializer"
}

/** Whether the project has several modules, so that a rule's paths are told apart by module in what the UI shows. */
internal fun Project.hasSeveralModules(): Boolean = ModuleManager.getInstance(this).modules.size > 1
