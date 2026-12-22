package io.github.archunitlens.ui

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.assertSamplesCoverSealedLeaves
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DependencyKind
import io.github.archunitlens.rules.DependencyMode
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.PredefinedRuleGap
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleDescriptor
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.SubjectKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedCallKind
import io.github.archunitlens.rules.UnsupportedDeclarationShape
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.unresolvedSourcePointer

/**
 * Pins that every rule IR node the Rule Overview renders has a display string. Concrete node types are
 * enumerated from the sealed hierarchies, so a new node without a sample fails the coverage check, and a node
 * whose bundle key is missing fails the rendering check.
 */
class ArchUnitLensRuleIrDisplayContractTest : BasePlatformTestCase() {
    fun testEverySubjectKindHasADistinctBundleBackedLabel() {
        val subjects = listOf(
            SubjectKind.Classes,
            SubjectKind.SingleClass,
            SubjectKind.Members,
            SubjectKind.Fields,
            SubjectKind.CodeUnits,
            SubjectKind.Constructors,
            SubjectKind.Methods,
            SubjectKind.CustomTransformer("custom description"),
            SubjectKind.CustomTransformer(null),
            SubjectKind.Layers,
            SubjectKind.NotDetermined,
        )
        assertSamplesCoverSealedLeaves(SubjectKind::class.java, subjects)

        assertDistinctDisplayedLines(subjects, "subject") { descriptor(subject = it) }
    }

    fun testEveryUnsupportedReasonHasADistinctBundleBackedLabel() {
        val reasons = listOf(
            UnsupportedReason.HelperBackedCustomCondition,
            UnsupportedReason.UnsupportedEntryPoint("entry"),
            UnsupportedReason.InvalidArity("method", "1", 2),
            UnsupportedReason.UnsupportedArgument("method", 0, "kind"),
            UnsupportedReason.UnresolvedSymbol("method", "symbol"),
            UnsupportedReason.UnsupportedOrAmbiguousRuleChain,
            UnsupportedReason.LayerRuleNotEvaluated,
            UnsupportedReason.DependenciesOfOlderArchUnit(ArchUnitVersion(1, 0, 0)),
            UnsupportedReason.PredefinedRule("com.example.Rules.RULE"),
            UnsupportedReason.PredefinedRule("com.example.Rules.RULE", ArchUnitVersion(1, 2, 0)),
        ) + PredefinedRuleGap.entries.map { UnsupportedReason.PredefinedRule("com.example.Rules.RULE", gap = it) } +
            UnsupportedDeclarationShape.entries.map(UnsupportedReason::UnsupportedDeclaration) +
            UnsupportedCallKind.entries.map { UnsupportedReason.UnsupportedCall("method", 1, it) }
        assertSamplesCoverSealedLeaves(UnsupportedReason::class.java, reasons)

        assertDistinctDisplayedLines(reasons, "status") { descriptor(supportStatus = SupportStatus.Unsupported(it)) }
    }

    fun testEveryAnalyzeScopeSupportStatusAndPolarityHasADistinctBundleBackedLabel() {
        val scopes = listOf(AnalyzeScope.All, AnalyzeScope.Unknown, AnalyzeScope.Packages(listOf("com.example")))
        assertSamplesCoverSealedLeaves(AnalyzeScope::class.java, scopes)
        assertDistinctDisplayedLines(scopes, "scope") { descriptor(scope = it) }

        val statuses = listOf(
            SupportStatus.Supported,
            SupportStatus.Unsupported(UnsupportedReason.HelperBackedCustomCondition),
        )
        assertSamplesCoverSealedLeaves(SupportStatus::class.java, statuses)
        assertDistinctDisplayedLines(statuses, "status") { descriptor(supportStatus = it) }

        assertDistinctDisplayedLines(RulePolarity.entries, "polarity") { descriptor(polarity = it) }
    }

    fun testEveryPredicateNodeHasADistinctDisplayString() {
        val leaf = PredicateExpr.Leaf("leafPredicate")
        val predicates = listOf(
            PredicateExpr.All,
            leaf,
            PredicateExpr.AreAnnotatedWith("com.example.A"),
            PredicateExpr.AreNotAnnotatedWith("com.example.A"),
            PredicateExpr.AreMetaAnnotatedWith("com.example.A", true),
            PredicateExpr.AreAssignableTo("com.example.A", true),
            PredicateExpr.Implement("com.example.A", true),
            PredicateExpr.ResideInPackages(listOf("..p..")),
            PredicateExpr.ResideOutsideOfPackages(listOf("..p..", "com.(*)")),
            PredicateExpr.HaveSimpleNameEndingWith("Suffix"),
            PredicateExpr.HaveSimpleNameNotEndingWith("Suffix"),
            PredicateExpr.HaveSimpleName("Name", true),
            PredicateExpr.HaveSimpleName("Name", false),
            PredicateExpr.HaveSimpleNameStartingWith("Prefix", true),
            PredicateExpr.HaveSimpleNameStartingWith("Prefix", false),
            PredicateExpr.HaveSimpleNameContaining("Infix", true),
            PredicateExpr.HaveSimpleNameContaining("Infix", false),
            PredicateExpr.HaveFullyQualifiedName("a.B", true),
            PredicateExpr.HaveFullyQualifiedName("a.B", false),
            PredicateExpr.HaveNameMatching(".*B", true),
            PredicateExpr.HaveNameMatching(".*B", false),
            PredicateExpr.HavePosition(ClassPosition.TOP_LEVEL, true),
            PredicateExpr.HavePosition(ClassPosition.TOP_LEVEL, false),
            PredicateExpr.HavePosition(ClassPosition.NESTED, true),
            PredicateExpr.HavePosition(ClassPosition.NESTED, false),
            PredicateExpr.HavePosition(ClassPosition.MEMBER, true),
            PredicateExpr.HavePosition(ClassPosition.MEMBER, false),
            PredicateExpr.HavePosition(ClassPosition.INNER, true),
            PredicateExpr.HavePosition(ClassPosition.INNER, false),
            PredicateExpr.HavePosition(ClassPosition.ANONYMOUS, true),
            PredicateExpr.HavePosition(ClassPosition.ANONYMOUS, false),
            PredicateExpr.HavePosition(ClassPosition.LOCAL, true),
            PredicateExpr.HavePosition(ClassPosition.LOCAL, false),
            PredicateExpr.HaveVisibility(ClassVisibility.PUBLIC, true),
            PredicateExpr.HaveVisibility(ClassVisibility.PUBLIC, false),
            PredicateExpr.HaveVisibility(ClassVisibility.PROTECTED, true),
            PredicateExpr.HaveVisibility(ClassVisibility.PROTECTED, false),
            PredicateExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, true),
            PredicateExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, false),
            PredicateExpr.HaveVisibility(ClassVisibility.PRIVATE, true),
            PredicateExpr.HaveVisibility(ClassVisibility.PRIVATE, false),
            PredicateExpr.HaveModifier(ClassModifier.PUBLIC, true),
            PredicateExpr.HaveModifier(ClassModifier.PUBLIC, false),
            PredicateExpr.HaveModifier(ClassModifier.PROTECTED, true),
            PredicateExpr.HaveModifier(ClassModifier.PROTECTED, false),
            PredicateExpr.HaveModifier(ClassModifier.PRIVATE, true),
            PredicateExpr.HaveModifier(ClassModifier.PRIVATE, false),
            PredicateExpr.HaveModifier(ClassModifier.STATIC, true),
            PredicateExpr.HaveModifier(ClassModifier.STATIC, false),
            PredicateExpr.HaveModifier(ClassModifier.FINAL, true),
            PredicateExpr.HaveModifier(ClassModifier.FINAL, false),
            PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, true),
            PredicateExpr.HaveModifier(ClassModifier.ABSTRACT, false),
            PredicateExpr.HaveModifier(ClassModifier.SYNTHETIC, true),
            PredicateExpr.HaveModifier(ClassModifier.SYNTHETIC, false),
            PredicateExpr.AreInterfaces(true),
            PredicateExpr.AreAnnotations(true),
            PredicateExpr.AreAnnotations(false),
            PredicateExpr.AreAssignableTo("com.example.A", false),
            PredicateExpr.AreAssignableFrom("com.example.A", true),
            PredicateExpr.AreAssignableFrom("com.example.A", false),
            PredicateExpr.Implement("com.example.A", false),
            PredicateExpr.AreEnums(true),
            PredicateExpr.AreRecords(true),
            PredicateExpr.And(leaf, PredicateExpr.All),
            PredicateExpr.Or(leaf, PredicateExpr.All),
        )
        assertSamplesCoverSealedLeaves(PredicateExpr::class.java, predicates)

        assertDistinctDisplayedLines(predicates, "predicate") { descriptor(predicate = it) }
    }

    fun testEveryConditionNodeHasADistinctDisplayString() {
        val leaf = ConditionExpr.Leaf("leafCondition")
        val conditions = listOf(
            leaf,
            ConditionExpr.BeAnnotatedWith("com.example.A", true),
            ConditionExpr.ResideInPackages(listOf("..p..")),
            ConditionExpr.ResideOutsideOfPackages(listOf("..p..", "com.(*)")),
            ConditionExpr.HaveSimpleNameEndingWith("Suffix", true),
            ConditionExpr.HaveSimpleName("Name", true),
            ConditionExpr.HaveSimpleName("Name", false),
            ConditionExpr.HaveSimpleNameStartingWith("Prefix", true),
            ConditionExpr.HaveSimpleNameStartingWith("Prefix", false),
            ConditionExpr.HaveSimpleNameContaining("Infix", true),
            ConditionExpr.HaveSimpleNameContaining("Infix", false),
            ConditionExpr.HaveFullyQualifiedName("a.B", true),
            ConditionExpr.HaveFullyQualifiedName("a.B", false),
            ConditionExpr.HaveNameMatching(".*B", true),
            ConditionExpr.HaveNameMatching(".*B", false),
            ConditionExpr.HavePosition(ClassPosition.TOP_LEVEL, true),
            ConditionExpr.HavePosition(ClassPosition.TOP_LEVEL, false),
            ConditionExpr.HavePosition(ClassPosition.NESTED, true),
            ConditionExpr.HavePosition(ClassPosition.NESTED, false),
            ConditionExpr.HavePosition(ClassPosition.MEMBER, true),
            ConditionExpr.HavePosition(ClassPosition.MEMBER, false),
            ConditionExpr.HavePosition(ClassPosition.INNER, true),
            ConditionExpr.HavePosition(ClassPosition.INNER, false),
            ConditionExpr.HavePosition(ClassPosition.ANONYMOUS, true),
            ConditionExpr.HavePosition(ClassPosition.ANONYMOUS, false),
            ConditionExpr.HavePosition(ClassPosition.LOCAL, true),
            ConditionExpr.HavePosition(ClassPosition.LOCAL, false),
            ConditionExpr.HaveVisibility(ClassVisibility.PUBLIC, true),
            ConditionExpr.HaveVisibility(ClassVisibility.PUBLIC, false),
            ConditionExpr.HaveVisibility(ClassVisibility.PROTECTED, true),
            ConditionExpr.HaveVisibility(ClassVisibility.PROTECTED, false),
            ConditionExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, true),
            ConditionExpr.HaveVisibility(ClassVisibility.PACKAGE_PRIVATE, false),
            ConditionExpr.HaveVisibility(ClassVisibility.PRIVATE, true),
            ConditionExpr.HaveVisibility(ClassVisibility.PRIVATE, false),
            ConditionExpr.BeInterfaces(true),
            ConditionExpr.BeEnums(true),
            ConditionExpr.BeRecords(true),
            ConditionExpr.HaveModifier(ClassModifier.FINAL, true),
            ConditionExpr.BeMetaAnnotatedWith("com.example.A", true),
            ConditionExpr.BeAssignableTo("com.example.A", required = true),
            ConditionExpr.BeAssignableTo("com.example.A", required = false),
            ConditionExpr.BeAssignableFrom("com.example.A", true),
            ConditionExpr.BeAssignableFrom("com.example.A", false),
            ConditionExpr.Implement("com.example.A", true),
            ConditionExpr.Implement("com.example.A", false),
            ConditionExpr.AccessField("com.example.A", "field"),
            ConditionExpr.CallMethod("com.example.A", "method", listOf("java.lang.String")),
            ConditionExpr.CallConstructor("com.example.A", listOf("java.lang.String")),
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..p..", "..q.."))),
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ONLY, PredicateExpr.ResideInPackages(listOf("..p..", "..q.."))),
            ConditionExpr.And(leaf, ConditionExpr.BeEnums(true)),
            ConditionExpr.Or(leaf, ConditionExpr.BeEnums(true)),
        )
        assertSamplesCoverSealedLeaves(ConditionExpr::class.java, conditions)

        assertDistinctDisplayedLines(conditions, "condition") { descriptor(condition = it) }
    }

    private fun <T : Any> assertDistinctDisplayedLines(
        samples: Collection<T>,
        labelKey: String,
        descriptorFor: (T) -> RuleDescriptor,
    ) {
        val displayed = samples.associateWith { sample -> renderedLine(descriptorFor(sample), labelKey) }

        displayed.forEach { (sample, line) ->
            val value = line.substringAfter(':', "").trim()
            assertFalse("No display string for $sample: '$line'", value.isBlank())
            assertFalse("Unresolved bundle key while rendering $sample: '$line'", value.contains("!overview."))
        }
        val duplicates = displayed.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }
        assertTrue("Distinct IR nodes share a display string: $duplicates", duplicates.isEmpty())
    }

    private fun renderedLine(descriptor: RuleDescriptor, labelKey: String): String {
        val output = ArchUnitLensRuleOverviewFormatter.render(
            discoveries = listOf(RuleOverviewItem(DiscoveredArchRule(RuleId(null, RuleMemberKind.FIELD, "rule"), descriptor, liveRule = null), "Rules.java")),
            metrics = ArchRuleScanMetrics(),
        )
        val labelPrefix = ArchUnitLensBundle.message("overview.$labelKey", "").trim()
        return output.lines().map { it.trim() }.firstOrNull { it.startsWith(labelPrefix) }
            ?: error("Rule overview has no '$labelPrefix' line:\n$output")
    }

    private fun descriptor(
        subject: SubjectKind = SubjectKind.Classes,
        scope: AnalyzeScope = AnalyzeScope.All,
        predicate: PredicateExpr = PredicateExpr.All,
        condition: ConditionExpr = ConditionExpr.Leaf("condition"),
        supportStatus: SupportStatus = SupportStatus.Supported,
        polarity: RulePolarity = RulePolarity.POSITIVE,
    ) = RuleDescriptor(
        subject = subject,
        sourcePointer = unresolvedSourcePointer(),
        scope = scope,
        predicate = predicate,
        condition = condition,
        reason = null,
        supportStatus = supportStatus,
        polarity = polarity,
    )
}
