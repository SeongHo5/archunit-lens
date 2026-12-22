package io.github.archunitlens.inspections

import com.intellij.codeInspection.LocalQuickFix
import com.intellij.codeInspection.util.InspectionMessage
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.quickfix.AppendClassSuffixQuickFix
import io.github.archunitlens.inspections.quickfix.GoToArchRuleQuickFix
import io.github.archunitlens.inspections.quickfix.RemoveAnnotationQuickFix
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DependencyKind
import io.github.archunitlens.rules.LayerConstraint
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.archUnitDescription
import io.github.archunitlens.rules.archUnitHeadline
import io.github.archunitlens.rules.declaringModuleName
import io.github.archunitlens.rules.dslTarget
import io.github.archunitlens.rules.dslText
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.evaluator.DependencyCategory
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.rules.leaves
import io.github.archunitlens.rules.shownRuleNames

/**
 * Semantic reason why a supported ArchUnit rule was violated.
 *
 * The inspection visitor should report these condition-level violations instead
 * of hard-coding quick fixes per PSI branch.
 */
internal sealed interface ArchUnitViolation {
    val rule: LiveArchRule

    /**
     * [targetName] is the JVM binary name, or the array type name, of the class the source depends on, and [target]
     * tells why the dependency condition of the rule forbids that class. [kind] is the kind of that condition: an access
     * of a class to itself violates an access rule, but is no dependency.
     */
    data class ForbiddenDependency(
        override val rule: LiveArchRule,
        val targetName: String,
        val target: DependencyTargetMatch,
        val category: DependencyCategory,
        val kind: DependencyKind,
    ) : ArchUnitViolation

    /**
     * [targetName] names the class the source depends on, as for a [ForbiddenDependency]. The class that has the dependency
     * is in [originLayers] and the target in [targetLayers], either of which can be empty, and the dependency violates each
     * of [constraints]. [switchMapClassOf] is the simple name of the top-level class for a dependency that only the class
     * has that javac writes for the enum `switch` statements of it, because the rule ignores the one of the class around.
     */
    data class ForbiddenLayerDependency(
        override val rule: LiveArchRule,
        val targetName: String,
        val category: DependencyCategory,
        val originLayers: Set<String>,
        val targetLayers: Set<String>,
        val constraints: List<LayerConstraint>,
        val switchMapClassOf: String? = null,
    ) : ArchUnitViolation

    /**
     * [removableAnnotation] is the annotation the warning is reported on when removing it alone resolves [detail];
     * the removal quick fix is offered for it unless another condition of the rule requires an annotation.
     * [canAppendSuffix] states, for a [ClassConditionViolation.MissingSuffix], that the reported class's name with the
     * suffix appended is a Java identifier at the class's language level.
     */
    data class ClassConvention(
        override val rule: LiveArchRule,
        val detail: ClassConditionViolation,
        val removableAnnotation: String? = null,
        val canAppendSuffix: Boolean = false,
    ) : ArchUnitViolation

    data class ForbiddenFieldAccess(
        override val rule: LiveArchRule,
        val condition: ConditionExpr.AccessField,
    ) : ArchUnitViolation

    data class ForbiddenMethodCall(
        override val rule: LiveArchRule,
        val condition: ConditionExpr.CallMethod,
    ) : ArchUnitViolation

    data class ForbiddenConstructorCall(
        override val rule: LiveArchRule,
        val condition: ConditionExpr.CallConstructor,
    ) : ArchUnitViolation

    /**
     * [removableAnnotation] is the annotation the warning is reported on when removing it alone resolves [detail]; the
     * removal quick fix is offered for it.
     */
    data class MemberConvention(
        override val rule: LiveArchRule,
        val detail: MemberConditionViolation,
        val removableAnnotation: String? = null,
    ) : ArchUnitViolation

    /**
     * [violation] of a class or member that has no declaration of its own in the source, reported on a nearby
     * element; [target] names what ArchUnit evaluates there.
     */
    data class UndeclaredTarget(
        val violation: ArchUnitViolation,
        val target: ViolationTarget,
    ) : ArchUnitViolation {
        override val rule: LiveArchRule
            get() = violation.rule
    }
}

/** Why the dependency condition of a rule forbids the class that a dependency points to. */
internal sealed interface DependencyTargetMatch {
    /** The target is a package leaf, and [pattern] is the first of its patterns that the package of the class matches. */
    data class Package(val pattern: String) : DependencyTargetMatch

    /** The target is any other class predicate, [predicate], and selects the class. */
    data class Classes(val predicate: PredicateExpr) : DependencyTargetMatch

    /** The rule allows only the classes that its target, [predicate], selects, and the class is none of them. */
    data class NotAllowed(val predicate: PredicateExpr) : DependencyTargetMatch
}

/**
 * A class or member that javac compiles without a source declaration, which ArchUnit evaluates like any other.
 */
internal sealed interface ViolationTarget {
    /** An anonymous class of type [typeName], declared in [enclosingName]; ArchUnit's simple name for it is empty. */
    data class AnonymousClass(val typeName: String, val enclosingName: String) : ViolationTarget

    /** The implicitly declared constructor of an anonymous class of type [typeName], declared in [enclosingName]. */
    data class AnonymousClassConstructor(val typeName: String, val enclosingName: String) : ViolationTarget

    /** The `package-info` class of [packageName], compiled because the package declaration is annotated. */
    data class PackageInfo(val packageName: String) : ViolationTarget

    /** A member that the language mandates without a declaration, such as a record accessor; [signature] names it. */
    data class ImplicitMember(val signature: String) : ViolationTarget

    /** The static initializer `<clinit>()`, the code unit into which javac compiles the `static` blocks of a class. */
    data object StaticInitializer : ViolationTarget
}

/** The name under which warnings and their quick fixes show [this] rule, see [io.github.archunitlens.rules.RuleId.label]. */
internal val LiveArchRule.label: String
    get() = id.label

/**
 * Builds quick fixes from condition semantics: the fixes that correct the violation, then the navigation to the rule. A
 * missing suffix offers the rename only when the violation states that the suffix can be appended, so a violation built
 * without that fact gets navigation only.
 */
internal fun ArchUnitViolation.quickFixes(): Array<LocalQuickFix> = (correctiveFixes() + navigationFix()).toTypedArray()

/**
 * Quick fixes of one warning that reports the same detail on the same element for every violation in [this]: with a
 * single rule those of [ArchUnitViolation.quickFixes]; with several, each corrective fix that every violation offers,
 * once, then the navigation to every rule in the order of [problemMessage].
 */
internal fun List<ArchUnitViolation>.quickFixes(): Array<LocalQuickFix> {
    val rules = reportedRules()
    if (rules.size == 1) return first().quickFixes()
    val fixesPerViolation = map { it.correctiveFixes().map(::FixIdentity) }
    val sharedFixes = fixesPerViolation.first().distinct().filter { fix -> fixesPerViolation.all { fix in it } }
    return (sharedFixes.map { it.fix } + rules.map { (rule, name) -> GoToArchRuleQuickFix(name, rule.sourcePointer) }).toTypedArray()
}

/** Quick fixes of the same type and text change the code in the same way. */
private class FixIdentity(val fix: LocalQuickFix) {
    private val key = fix.javaClass to fix.name

    override fun equals(other: Any?): Boolean = other is FixIdentity && other.key == key

    override fun hashCode(): Int = key.hashCode()
}

/**
 * Fixes that change the code so that this violation is gone. A fix of a convention rule is derived from the condition
 * that failed, and only when applying it cannot make another condition of the same rule fail.
 */
private fun ArchUnitViolation.correctiveFixes(): List<LocalQuickFix> = when (this) {
    is ArchUnitViolation.ClassConvention -> classConventionFixes()
    is ArchUnitViolation.MemberConvention -> listOfNotNull(
        removableAnnotation?.takeUnless { (rule as? MemberConventionRule)?.requiresAnnotation() == true }?.let(::RemoveAnnotationQuickFix),
    )
    is ArchUnitViolation.ForbiddenDependency,
    is ArchUnitViolation.ForbiddenLayerDependency,
    is ArchUnitViolation.ForbiddenFieldAccess,
    is ArchUnitViolation.ForbiddenMethodCall,
    is ArchUnitViolation.ForbiddenConstructorCall,
    -> emptyList()
    // A rename or annotation removal on the reported element would change a different declaration.
    is ArchUnitViolation.UndeclaredTarget -> emptyList()
}

private fun ArchUnitViolation.ClassConvention.classConventionFixes(): List<LocalQuickFix> {
    val classRule = rule as? ClassConventionRule ?: return emptyList()
    val leaves = classRule.effectiveCondition?.leaves() ?: return emptyList()
    return when (detail) {
        is ClassConditionViolation.MissingSuffix -> listOfNotNull(
            AppendClassSuffixQuickFix(detail.suffix).takeIf {
                canAppendSuffix && !classRule.isSingleClassNamedByString && leaves.none { it.readsNameOtherThan(detail.suffix) }
            },
        )
        is ClassConditionViolation.ForbiddenAnnotation,
        is ClassConditionViolation.ForbiddenMetaAnnotation,
        -> listOfNotNull(
            removableAnnotation?.takeIf { leaves.none { it.requiresAnnotation() } }?.let(::RemoveAnnotationQuickFix),
        )
        else -> emptyList()
    }
}

/** Whether appending [suffix] to the simple name may change the verdict of this leaf other than by satisfying it. */
private fun ConditionExpr.readsNameOtherThan(suffix: String): Boolean = when (this) {
    is ConditionExpr.HaveSimpleNameEndingWith -> !(required && this.suffix == suffix)
    is ConditionExpr.HaveSimpleName,
    is ConditionExpr.HaveSimpleNameStartingWith,
    is ConditionExpr.HaveSimpleNameContaining,
    is ConditionExpr.HaveFullyQualifiedName,
    is ConditionExpr.HaveNameMatching,
    -> true
    else -> false
}

/**
 * Whether a leaf of this positive rule requires an annotation, which the annotation a removal would delete may satisfy.
 * The leaf of a negative rule forbids the annotation instead.
 */
private fun MemberConventionRule.requiresAnnotation(): Boolean = polarity == RulePolarity.POSITIVE &&
    condition.leaves().any { it is MemberConditionExpr.BeAnnotatedWith && it.required }

/** A leaf that requires an annotation may be satisfied by the annotation a removal would delete. */
private fun ConditionExpr.requiresAnnotation(): Boolean = (this is ConditionExpr.BeAnnotatedWith && required) ||
    (this is ConditionExpr.BeMetaAnnotatedWith && required)

/**
 * Builds the description template passed to `ProblemsHolder.registerProblem`, one line per part: the rule and what it
 * requires ([ruleLines]), the violation ([detailMessage], with one more line for an [ArchUnitViolation.UndeclaredTarget]),
 * and the `because` reason when the rule has one. The message embeds user-written text (rule name, reason, patterns,
 * type names), so it is escaped with [literalProblemDescriptionTemplate] to be displayed verbatim instead of being read
 * as platform template markup.
 */
@InspectionMessage
internal fun ArchUnitViolation.problemMessage(): String = literalProblemDescriptionTemplate(
    (
        rule.ruleLines(rule.label) +
            listOfNotNull(
                detailMessage(),
                rule.reason?.let { ArchUnitLensBundle.message("inspection.problem.reason", it) },
            )
        ).joinToString(separator = "\n"),
)

/**
 * Description of one warning for the violations in [this], which all report the same [detailMessage] on the same
 * element: with a single rule that of [ArchUnitViolation.problemMessage]; with several, the [ruleLines] of every rule
 * under the name the warning shows it by, the violation once, and the reason of each rule that has one, named after
 * its rule.
 */
@InspectionMessage
internal fun List<ArchUnitViolation>.problemMessage(): String {
    val rules = reportedRules()
    if (rules.size == 1) return first().problemMessage()
    val lines = rules.flatMap { (rule, name) -> rule.ruleLines(name) } +
        first().detailMessage() +
        rules.mapNotNull { (rule, name) -> rule.reason?.let { ArchUnitLensBundle.message("inspection.problem.reason.named", name, it) } }
    return literalProblemDescriptionTemplate(lines.joinToString(separator = "\n"))
}

/**
 * The lines of a warning that name [this] rule as [name] and state what it requires: the rule line with
 * [requirementMessage], then, when that is ArchUnit's English rule description and the language of the IDE asks for it
 * (`inspection.problem.requirement.localizedLine`), the requirement in that language, [lensRequirementMessage]. The
 * English bundle does not repeat the requirement: ArchUnit's description already states it in English.
 */
internal fun LiveArchRule.ruleLines(
    name: String,
    localizedLine: Boolean = ArchUnitLensBundle.message("inspection.problem.requirement.localizedLine").toBoolean(),
): List<String> {
    val ruleLine = ArchUnitLensBundle.message("inspection.problem.rule", name, requirementMessage())
    val localized = lensRequirementMessage().takeIf { localizedLine && archUnitDescription() != null }
    return listOfNotNull(ruleLine, localized)
}

/**
 * What [this] rule requires, as the rule line of a warning states it: ArchUnit's rule description without its reason
 * ([archUnitDescription]) when every node of the rule has ArchUnit wording that the oracle pins, otherwise
 * [lensRequirementMessage]. Of the description of a layer rule it is only the start ([archUnitHeadline]), because the
 * violation names the constraints that matter out of its many lines.
 */
internal fun LiveArchRule.requirementMessage(): String = when {
    this is LayerConventionRule && describedAs == null -> layerRule.archUnitHeadline()
    else -> archUnitDescription() ?: lensRequirementMessage()
}

/**
 * What [this] rule requires in the words of the bundle, in the frame of ArchUnit's rule description, `classes that
 * <predicate> should <condition>` or `no classes ...` for a [RulePolarity.NEGATIVE] rule, without `that` when the rule
 * selects every class or member, or `the class <name> should <condition>` when it names one class. The predicate and the
 * condition are written in the DSL notation of `RuleDslText.kt`, as the Rule Overview shows them. A layered architecture is
 * named by the dependencies that it considers, and an onion architecture always considers all of them.
 */
internal fun LiveArchRule.lensRequirementMessage(): String = when (this) {
    is ClassConventionRule -> when (singleClassName) {
        null -> requirementMessage(
            subjectKey = "inspection.problem.requirement.subject.classes",
            polarity = polarity,
            predicate = predicate.takeUnless { it == PredicateExpr.All }?.dslText(),
            condition = condition.dslText(),
        )
        else -> when (polarity) {
            RulePolarity.POSITIVE -> ArchUnitLensBundle.message("inspection.problem.requirement.theClass", singleClassName, condition.dslText())
            RulePolarity.NEGATIVE -> ArchUnitLensBundle.message("inspection.problem.requirement.noClass", singleClassName, condition.dslText())
        }
    }
    is MemberConventionRule -> requirementMessage(
        subjectKey = when (subject) {
            MemberSubjectKind.Members -> "inspection.problem.requirement.subject.members"
            MemberSubjectKind.Fields -> "inspection.problem.requirement.subject.fields"
            MemberSubjectKind.CodeUnits -> "inspection.problem.requirement.subject.codeUnits"
            MemberSubjectKind.Methods -> "inspection.problem.requirement.subject.methods"
            MemberSubjectKind.Constructors -> "inspection.problem.requirement.subject.constructors"
        },
        polarity = polarity,
        predicate = predicate.takeUnless { it == MemberPredicateExpr.All }?.dslText(),
        condition = condition.dslText(),
    )
    is LayerConventionRule -> when (layerRule.onionParts) {
        null -> ArchUnitLensBundle.message("inspection.problem.requirement.layers", layerRule.dependencies.dslText())
        else -> ArchUnitLensBundle.message("inspection.problem.requirement.onion")
    }
}

private fun requirementMessage(
    subjectKey: String,
    polarity: RulePolarity,
    predicate: String?,
    condition: String,
): String {
    val subject = ArchUnitLensBundle.message(subjectKey)
    return when (polarity) {
        RulePolarity.POSITIVE -> if (predicate == null) {
            ArchUnitLensBundle.message("inspection.problem.requirement.all", subject, condition)
        } else {
            ArchUnitLensBundle.message("inspection.problem.requirement.selected", subject, predicate, condition)
        }
        RulePolarity.NEGATIVE -> if (predicate == null) {
            ArchUnitLensBundle.message("inspection.problem.requirement.none", subject, condition)
        } else {
            ArchUnitLensBundle.message("inspection.problem.requirement.noneSelected", subject, predicate, condition)
        }
    }
}

/** One rule of a warning that names several rules, with the name the warning shows it under. */
private data class ReportedRule(val rule: LiveArchRule, val name: String)

/**
 * The distinct rules of [this], each named by [shownRuleNames] among them, ordered by that name and then by where they
 * are declared, so the order is stable.
 */
private fun List<ArchUnitViolation>.reportedRules(): List<ReportedRule> {
    val rules = map { it.rule }.distinct()
    val names = shownRuleNames(rules, LiveArchRule::id) { it.sourcePointer.declaringModuleName() }
    return rules.map { ReportedRule(it, names.getValue(it)) }.sortedWith(
        compareBy<ReportedRule>(
            { it.name },
            { it.rule.sourcePointer.virtualFile?.path.orEmpty() },
            { it.rule.sourcePointer.range?.startOffset ?: -1 },
        ),
    )
}

/**
 * Escapes the renderer markers in [text] so that `ProblemDescriptorUtil.renderDescriptionMessage` renders it
 * unchanged, and returns text without such markers as is.
 *
 * The escape mirrors the renderer order, which is the same in IntelliJ Platform 2025.2.6.2, 2025.3.6.3, and
 * 2026.1.5.2. The renderer first replaces `<code>` and `</code>` with `'`, takes a separate path for `<xml-code>`,
 * skips the rest of this step for text wrapped in `<html>`, and otherwise decodes the XML entities that
 * `StringUtil.unescapeXmlEntities` knows. It then removes `#loc`, cuts the text at `#treeend` in the inspection
 * results tree, replaces `#ref` with the highlighted element text, and finally removes `#end` and `#treeend`.
 * The platform has no escape for these markers. So a marker `#` gets an `#end` marker that the last step removes
 * after `#ref` and `#loc` were looked up. `#treeend` is rebuilt from parts that only the final `#treeend` removal
 * joins. A tag or entity start is entity-escaped, and the first step decodes it before any `#` marker lookup.
 *
 * Consumers that read the raw template without this renderer, such as the XML and HTML inspection result
 * exports, show the escapes literally. This happens only when [text] contains a marker.
 */
internal fun literalProblemDescriptionTemplate(text: String): String = buildString(text.length) {
    var index = 0
    while (index < text.length) {
        val char = text[index]
        when {
            char == '&' && RENDERER_DECODED_ENTITIES.any { text.startsWith(it, index) } -> append("&amp;")
            char == '<' && startsRendererTag(text, index) -> append("&lt;")
            char == '#' && text.startsWith(TREE_END_MARKER, index) -> {
                append("#tree##endtreeendend")
                index += TREE_END_MARKER.length
                continue
            }
            char == '#' && HASH_MARKER_SUFFIXES.any { text.startsWith(it, index + 1) } -> append("##end")
            else -> append(char)
        }
        index++
    }
}

private const val TREE_END_MARKER = "#treeend"

private val HASH_MARKER_SUFFIXES = listOf("ref", "loc", "end")

private val RENDERER_DECODED_ENTITIES = listOf("&lt;", "&gt;", "&amp;", "&#39;", "&quot;")

private val RENDERER_TAGS = listOf("<code>", "</code>", "<xml-code>")

private fun startsRendererTag(text: String, index: Int): Boolean = RENDERER_TAGS.any { text.startsWith(it, index) } ||
    (index == 0 && text.startsWith("<html>", ignoreCase = true))

private fun ArchUnitViolation.navigationFix(): LocalQuickFix = GoToArchRuleQuickFix(rule.label, rule.sourcePointer)

/** The requirement that [this] violates, without the rule; violations of several rules with the same detail are reported together. */
internal fun ArchUnitViolation.detailMessage(): String = when (this) {
    is ArchUnitViolation.ForbiddenDependency -> when (target) {
        is DependencyTargetMatch.Package -> when (kind) {
            DependencyKind.DEPEND_ON -> ArchUnitLensBundle.message("inspection.problem.dependency", category.label(), targetName, target.pattern)
            DependencyKind.ACCESS -> ArchUnitLensBundle.message("inspection.problem.access", category.label(), targetName, target.pattern)
        }
        is DependencyTargetMatch.Classes -> when (kind) {
            DependencyKind.DEPEND_ON ->
                ArchUnitLensBundle.message("inspection.problem.dependencyOnClasses", category.label(), targetName, target.predicate.dslText())
            DependencyKind.ACCESS ->
                ArchUnitLensBundle.message("inspection.problem.accessToClasses", category.label(), targetName, target.predicate.dslText())
        }
        is DependencyTargetMatch.NotAllowed -> when (kind) {
            DependencyKind.DEPEND_ON ->
                ArchUnitLensBundle.message("inspection.problem.dependencyNotAllowed", category.label(), targetName, target.predicate.dslText())
            DependencyKind.ACCESS ->
                ArchUnitLensBundle.message("inspection.problem.accessNotAllowed", category.label(), targetName, target.predicate.dslText())
        }
    }
    is ArchUnitViolation.ForbiddenLayerDependency -> listOfNotNull(
        ArchUnitLensBundle.message(
            "inspection.problem.layerDependency",
            category.label(),
            targetName,
            layersText(originLayers),
            layersText(targetLayers),
            constraints.joinToString { "'${it.dslText()}'" },
        ),
        switchMapClassOf?.let { ArchUnitLensBundle.message("inspection.problem.layerDependency.switchMapClass", it) },
    ).joinToString(separator = "\n")
    is ArchUnitViolation.ClassConvention -> detail.message()
    is ArchUnitViolation.ForbiddenFieldAccess -> ArchUnitLensBundle.message("inspection.problem.fieldAccess", condition.dslTarget())
    is ArchUnitViolation.ForbiddenMethodCall -> ArchUnitLensBundle.message("inspection.problem.methodCall", condition.dslTarget())
    is ArchUnitViolation.ForbiddenConstructorCall -> ArchUnitLensBundle.message("inspection.problem.constructorCall", condition.dslTarget())
    is ArchUnitViolation.MemberConvention -> detail.message()
    is ArchUnitViolation.UndeclaredTarget -> listOf(violation.detailMessage(), target.message()).joinToString(separator = "\n")
}

/** The layers of one class of a dependency, by name, as a sentence names them. */
internal fun layersText(layers: Set<String>): String = when (layers.size) {
    0 -> ArchUnitLensBundle.message("layers.none")
    1 -> ArchUnitLensBundle.message("layers.one", layers.single())
    else -> ArchUnitLensBundle.message("layers.several", layers.joinToString { "'$it'" })
}

private fun ViolationTarget.message(): String = when (this) {
    is ViolationTarget.AnonymousClass -> ArchUnitLensBundle.message("inspection.problem.target.anonymousClass", typeName, enclosingName)
    is ViolationTarget.AnonymousClassConstructor -> ArchUnitLensBundle.message("inspection.problem.target.anonymousClassConstructor", typeName, enclosingName)
    is ViolationTarget.PackageInfo -> ArchUnitLensBundle.message("inspection.problem.target.packageInfo", packageName)
    is ViolationTarget.ImplicitMember -> ArchUnitLensBundle.message("inspection.problem.target.implicitMember", signature)
    ViolationTarget.StaticInitializer -> ArchUnitLensBundle.message("inspection.problem.target.staticInitializer")
}

private fun MemberConditionViolation.message(): String = when (this) {
    MemberConditionViolation.MustBePrivate -> ArchUnitLensBundle.message("inspection.problem.member.mustBePrivate")
    MemberConditionViolation.MustBeStatic -> ArchUnitLensBundle.message("inspection.problem.member.mustBeStatic")
    is MemberConditionViolation.WrongRawReturnType -> ArchUnitLensBundle.message(
        "inspection.problem.member.rawReturnType",
        qualifiedName,
    )
    is MemberConditionViolation.MissingAnnotation -> ArchUnitLensBundle.message("inspection.problem.member.missingAnnotation", qualifiedName)
    is MemberConditionViolation.ForbiddenAnnotation -> ArchUnitLensBundle.message("inspection.problem.member.forbiddenAnnotation", qualifiedName)
    is MemberConditionViolation.ForbiddenMetaAnnotation -> ArchUnitLensBundle.message("inspection.problem.member.forbiddenMetaAnnotation", qualifiedName)
    is MemberConditionViolation.RequiredModifier -> ArchUnitLensBundle.message("inspection.problem.member.requiredModifier", modifier)
    is MemberConditionViolation.ForbiddenModifier -> ArchUnitLensBundle.message("inspection.problem.member.forbiddenModifier", modifier)
    is MemberConditionViolation.RequiredName -> ArchUnitLensBundle.message("inspection.problem.member.requiredName", name)
    is MemberConditionViolation.ForbiddenName -> ArchUnitLensBundle.message("inspection.problem.member.forbiddenName", name)
    is MemberConditionViolation.RequiredNamePattern -> ArchUnitLensBundle.message("inspection.problem.member.requiredNamePattern", pattern)
    is MemberConditionViolation.ForbiddenNamePattern -> ArchUnitLensBundle.message("inspection.problem.member.forbiddenNamePattern", pattern)
    is MemberConditionViolation.UnmetAlternatives -> ArchUnitLensBundle.message("inspection.problem.member.unmetAlternatives", condition.dslText())
    is MemberConditionViolation.ForbiddenCondition -> ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", condition.dslText())
}

private fun ClassPosition.message(): String = ArchUnitLensBundle.message(
    when (this) {
        ClassPosition.TOP_LEVEL -> "inspection.problem.class.position.topLevel"
        ClassPosition.NESTED -> "inspection.problem.class.position.nested"
        ClassPosition.MEMBER -> "inspection.problem.class.position.member"
        ClassPosition.INNER -> "inspection.problem.class.position.inner"
        ClassPosition.ANONYMOUS -> "inspection.problem.class.position.anonymous"
        ClassPosition.LOCAL -> "inspection.problem.class.position.local"
    },
)

private fun ClassVisibility.message(): String = ArchUnitLensBundle.message(
    when (this) {
        ClassVisibility.PUBLIC -> "inspection.problem.class.visibility.public"
        ClassVisibility.PROTECTED -> "inspection.problem.class.visibility.protected"
        ClassVisibility.PACKAGE_PRIVATE -> "inspection.problem.class.visibility.packagePrivate"
        ClassVisibility.PRIVATE -> "inspection.problem.class.visibility.private"
    },
)

private fun ClassConditionViolation.message(): String = when (this) {
    is ClassConditionViolation.MissingAnnotation -> ArchUnitLensBundle.message("inspection.problem.class.missingAnnotation", qualifiedName)
    is ClassConditionViolation.ForbiddenAnnotation -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", qualifiedName)
    is ClassConditionViolation.OutsidePackages -> ArchUnitLensBundle.message(
        "inspection.problem.class.outsidePackages",
        patterns.joinToString(),
    )
    is ClassConditionViolation.InsidePackages -> ArchUnitLensBundle.message(
        "inspection.problem.class.insidePackages",
        patterns.joinToString(),
    )
    is ClassConditionViolation.MissingSuffix -> ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", suffix)
    is ClassConditionViolation.ForbiddenSuffix -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenSuffix", suffix)
    is ClassConditionViolation.MissingSimpleName -> ArchUnitLensBundle.message("inspection.problem.class.missingSimpleName", name)
    is ClassConditionViolation.ForbiddenSimpleName -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenSimpleName", name)
    is ClassConditionViolation.MissingPrefix -> ArchUnitLensBundle.message("inspection.problem.class.missingPrefix", prefix)
    is ClassConditionViolation.ForbiddenPrefix -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenPrefix", prefix)
    is ClassConditionViolation.MissingInfix -> ArchUnitLensBundle.message("inspection.problem.class.missingInfix", infix)
    is ClassConditionViolation.ForbiddenInfix -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenInfix", infix)
    is ClassConditionViolation.MissingFullyQualifiedName -> ArchUnitLensBundle.message("inspection.problem.class.missingFullyQualifiedName", name)
    is ClassConditionViolation.ForbiddenFullyQualifiedName -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenFullyQualifiedName", name)
    is ClassConditionViolation.MissingNamePattern -> ArchUnitLensBundle.message("inspection.problem.class.missingNamePattern", pattern)
    is ClassConditionViolation.ForbiddenNamePattern -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenNamePattern", pattern)
    is ClassConditionViolation.MissingPosition -> ArchUnitLensBundle.message("inspection.problem.class.missingPosition", position.message())
    is ClassConditionViolation.ForbiddenPosition -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenPosition", position.message())
    is ClassConditionViolation.ForbiddenAssignableType -> ArchUnitLensBundle.message("inspection.problem.class.notAssignableTo", qualifiedName)
    is ClassConditionViolation.MissingAssignableFrom -> ArchUnitLensBundle.message("inspection.problem.class.assignableFrom", qualifiedName)
    is ClassConditionViolation.ForbiddenAssignableFrom -> ArchUnitLensBundle.message("inspection.problem.class.notAssignableFrom", qualifiedName)
    is ClassConditionViolation.MissingImplementation -> ArchUnitLensBundle.message("inspection.problem.class.implement", qualifiedName)
    is ClassConditionViolation.ForbiddenImplementation -> ArchUnitLensBundle.message("inspection.problem.class.notImplement", qualifiedName)
    is ClassConditionViolation.MissingVisibility -> ArchUnitLensBundle.message("inspection.problem.class.missingVisibility", visibility.message())
    is ClassConditionViolation.ForbiddenVisibility -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenVisibility", visibility.message())
    ClassConditionViolation.MustBeInterface -> ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")
    ClassConditionViolation.MustNotBeInterface -> ArchUnitLensBundle.message("inspection.problem.class.mustNotBeInterface")
    ClassConditionViolation.MustBeEnum -> ArchUnitLensBundle.message("inspection.problem.class.mustBeEnum")
    ClassConditionViolation.MustNotBeEnum -> ArchUnitLensBundle.message("inspection.problem.class.mustNotBeEnum")
    ClassConditionViolation.MustBeRecord -> ArchUnitLensBundle.message("inspection.problem.class.mustBeRecord")
    ClassConditionViolation.MustNotBeRecord -> ArchUnitLensBundle.message("inspection.problem.class.mustNotBeRecord")
    is ClassConditionViolation.MissingModifier -> ArchUnitLensBundle.message("inspection.problem.class.missingModifier", modifier.name)
    is ClassConditionViolation.ForbiddenModifier -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenModifier", modifier.name)
    is ClassConditionViolation.MissingMetaAnnotation -> ArchUnitLensBundle.message(
        "inspection.problem.class.missingMetaAnnotation",
        qualifiedName,
    )
    is ClassConditionViolation.ForbiddenMetaAnnotation -> ArchUnitLensBundle.message(
        "inspection.problem.class.forbiddenMetaAnnotation",
        qualifiedName,
    )
    is ClassConditionViolation.MissingAssignableType -> ArchUnitLensBundle.message("inspection.problem.class.assignableTo", qualifiedName)
    is ClassConditionViolation.UnmetAlternatives -> ArchUnitLensBundle.message("inspection.problem.class.unmetAlternatives", condition.dslText())
    is ClassConditionViolation.ForbiddenCondition -> ArchUnitLensBundle.message("inspection.problem.class.forbiddenCondition", condition.dslText())
}

private fun DependencyCategory.label(): String = when (this) {
    DependencyCategory.FIELD_ACCESS -> ArchUnitLensBundle.message("inspection.problem.dependency.fieldAccess")
    DependencyCategory.METHOD_CALL -> ArchUnitLensBundle.message("inspection.problem.dependency.methodCall")
    DependencyCategory.CONSTRUCTOR_CALL -> ArchUnitLensBundle.message("inspection.problem.dependency.constructorCall")
    DependencyCategory.METHOD_REFERENCE -> ArchUnitLensBundle.message("inspection.problem.dependency.methodReference")
    DependencyCategory.CONSTRUCTOR_REFERENCE -> ArchUnitLensBundle.message("inspection.problem.dependency.constructorReference")
    DependencyCategory.INHERITANCE -> ArchUnitLensBundle.message("inspection.problem.dependency.inheritance")
    DependencyCategory.FIELD_TYPE -> ArchUnitLensBundle.message("inspection.problem.dependency.fieldType")
    DependencyCategory.RETURN_TYPE -> ArchUnitLensBundle.message("inspection.problem.dependency.returnType")
    DependencyCategory.PARAMETER_TYPE -> ArchUnitLensBundle.message("inspection.problem.dependency.parameterType")
    DependencyCategory.THROWS_CLAUSE -> ArchUnitLensBundle.message("inspection.problem.dependency.throwsClause")
    DependencyCategory.TYPE_PARAMETER_BOUND -> ArchUnitLensBundle.message("inspection.problem.dependency.typeParameterBound")
    DependencyCategory.ANNOTATION -> ArchUnitLensBundle.message("inspection.problem.dependency.annotation")
    DependencyCategory.ANNOTATION_MEMBER -> ArchUnitLensBundle.message("inspection.problem.dependency.annotationMember")
    DependencyCategory.INSTANCEOF_CHECK -> ArchUnitLensBundle.message("inspection.problem.dependency.instanceofCheck")
    DependencyCategory.CLASS_LITERAL -> ArchUnitLensBundle.message("inspection.problem.dependency.classLiteral")
    DependencyCategory.CATCH_CLAUSE -> ArchUnitLensBundle.message("inspection.problem.dependency.catchClause")
}
