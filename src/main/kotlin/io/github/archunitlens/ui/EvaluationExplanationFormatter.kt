package io.github.archunitlens.ui

import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ClassEvaluationExplanation
import io.github.archunitlens.inspections.ClassRuleExplanation
import io.github.archunitlens.inspections.ExplanationOutcome
import io.github.archunitlens.inspections.FileEvaluationStatus
import io.github.archunitlens.inspections.LayerRuleExplanation
import io.github.archunitlens.inspections.MemberExplanation
import io.github.archunitlens.inspections.RuleApplicability
import io.github.archunitlens.inspections.RuleExplanation
import io.github.archunitlens.inspections.layersText
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionEvidence
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DSL_AND
import io.github.archunitlens.rules.DSL_OR
import io.github.archunitlens.rules.DependencyEnd
import io.github.archunitlens.rules.DependencyMode
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.dslText
import io.github.archunitlens.rules.evaluator.EvaluationStep
import io.github.archunitlens.rules.evaluator.EvaluationStepKind
import io.github.archunitlens.rules.evaluator.StepReason
import io.github.archunitlens.rules.evaluator.StepVerdict
import io.github.archunitlens.rules.evaluator.UndecidedCause

/**
 * Writes a [ClassEvaluationExplanation] as a monospace tree: per rule the scope, selector, and condition steps with their
 * verdict (`✔` true, `✘` false, `?` undecided) and reason, then what the inspection does. Rule IR nodes are written with
 * the DSL notation of `RuleDslText.kt`. It reads no PSI.
 */
internal object EvaluationExplanationFormatter {
    fun render(explanation: ClassEvaluationExplanation): String {
        val out = Lines()
        out.text(ArchUnitLensBundle.message("explain.header", explanation.className, explanation.packageName))
        when (explanation.fileStatus) {
            FileEvaluationStatus.EVALUATED -> Unit
            FileEvaluationStatus.NOT_IN_JAVA_SOURCE_ROOT -> {
                out.text(ArchUnitLensBundle.message("explain.file.notInJavaSourceRoot"))
                return out.render()
            }
            FileEvaluationStatus.INSPECTION_OFF -> {
                out.text(ArchUnitLensBundle.message("explain.file.inspectionOff"))
                return out.render()
            }
        }
        val (evaluated, skipped) = explanation.rules.partition { it.applicability is RuleApplicability.Evaluated }
        if (explanation.rules.isEmpty()) out.text(ArchUnitLensBundle.message("explain.noRules"))
        if (evaluated.isNotEmpty()) {
            out.blank()
            out.text(ArchUnitLensBundle.message("explain.section.evaluated", evaluated.size))
            evaluated.forEach { rule -> renderEvaluated(out, rule) }
        }
        if (skipped.isNotEmpty()) {
            out.blank()
            out.text(ArchUnitLensBundle.message("explain.section.skipped", skipped.size))
            skipped.forEach { rule ->
                out.text("${rule.id.label}  ${ARROW}${skippedReason(rule.applicability, explanation.packageName)}", INDENT)
                renderPredefinedRule(out, rule, INDENT * 2)
            }
        }
        return out.render()
    }

    /** The predefined rule of ArchUnit that the field is assigned; the steps of the rule then show what it stands for. */
    private fun renderPredefinedRule(out: Lines, rule: RuleExplanation, indent: Int) {
        rule.predefinedRule?.let { out.text(ArchUnitLensBundle.message("explain.predefinedRule", it), indent) }
    }

    private fun renderEvaluated(out: Lines, rule: RuleExplanation) {
        out.blank()
        out.text(rule.id.label)
        renderPredefinedRule(out, rule, INDENT)
        rule.layerRule?.let { renderLayerRule(out, it) }
        rule.classRule?.let { renderClassRule(out, it, (rule.applicability as RuleApplicability.Evaluated).rule as? ClassConventionRule) }
        val subject = rule.subject ?: return
        out.text(ArchUnitLensBundle.message("explain.subject", subjectName(subject)), INDENT)
        if (rule.members.isEmpty()) {
            out.text("$ARROW${ArchUnitLensBundle.message("explain.members.none")}", INDENT)
            return
        }
        rule.members.first().steps.firstOrNull { it.kind is EvaluationStepKind.Scope }?.let { renderStep(out, it, INDENT) }
        rule.members.forEach { member -> renderMember(out, member, rule.negativeMembers) }
    }

    private fun renderClassRule(out: Lines, explanation: ClassRuleExplanation, rule: ClassConventionRule?) {
        explanation.steps.forEach { step ->
            if (explanation.negated && step.kind is EvaluationStepKind.ClassCondition) {
                out.text(ArchUnitLensBundle.message("explain.negatedCondition"), INDENT)
            }
            renderStep(out, step, INDENT)
        }
        val evidence = explanation.evidence
        val perAccess = explanation.outcome as? ExplanationOutcome.ReportedPerAccess
        if (perAccess != null && rule != null && evidence != null) {
            out.step(
                "${label("explain.step.should")}${rule.condition.dslText()}",
                INDENT,
                ArchUnitLensBundle.message(
                    when {
                        evidence != ConditionEvidence.DEPENDENCY -> "explain.perAccess"
                        (rule.condition as? ConditionExpr.Dependency)?.mode == DependencyMode.ONLY -> "explain.perDependency.only"
                        else -> "explain.perDependency"
                    },
                ),
            )
        }
        out.text("$ARROW${outcomeText(explanation.outcome)}", INDENT)
    }

    private fun renderLayerRule(out: Lines, explanation: LayerRuleExplanation) {
        out.text("${label("explain.step.layers")}${layersText(explanation.layers)}", INDENT)
        explanation.constraints.forEach { constraint ->
            out.step(
                "${label("explain.step.should")}${constraint.dslText()}",
                INDENT,
                ArchUnitLensBundle.message(
                    when (constraint.restrictedEnd) {
                        DependencyEnd.ORIGIN -> "explain.perDependency.layerOrigin"
                        DependencyEnd.TARGET -> "explain.perDependency.layerTarget"
                    },
                ),
            )
        }
        out.text("$ARROW${outcomeText(explanation.outcome)}", INDENT)
    }

    private fun renderMember(out: Lines, member: MemberExplanation, negative: Boolean) {
        val name = if (member.implicit) ArchUnitLensBundle.message("explain.member.implicit", member.label) else member.label
        out.text(name, INDENT)
        member.steps.filter { it.kind !is EvaluationStepKind.Scope && it.kind !is EvaluationStepKind.Subject }
            .forEach { renderStep(out, it, INDENT * 2, negated = negative) }
        out.text("$ARROW${outcomeText(member.outcome)}", INDENT * 2)
    }

    private fun renderStep(
        out: Lines,
        step: EvaluationStep,
        indent: Int,
        negated: Boolean = false,
        root: Boolean = true,
    ) {
        val prefix = if (!root) "" else stepLabel(step.kind, negated)
        out.step("$prefix${nodeText(step.kind)}", indent, "${symbol(step.verdict)}${reasonText(step)}")
        step.children.forEach { renderStep(out, it, indent + prefix.length.coerceAtLeast(INDENT), root = false) }
    }

    private fun stepLabel(kind: EvaluationStepKind, negated: Boolean): String = when (kind) {
        is EvaluationStepKind.Scope -> label("explain.step.scope")
        is EvaluationStepKind.Subject -> label("explain.step.subject")
        is EvaluationStepKind.ClassPredicate, is EvaluationStepKind.MemberPredicate -> label("explain.step.that")
        is EvaluationStepKind.ClassCondition -> label("explain.step.should")
        is EvaluationStepKind.MemberCondition -> label(if (negated) "explain.step.shouldNot" else "explain.step.should")
    }

    /** The text of the node of a step: the DSL notation of a leaf, and the operator of `and` and `or`. */
    private fun nodeText(kind: EvaluationStepKind): String = when (kind) {
        is EvaluationStepKind.Scope -> kind.scope.label()
        is EvaluationStepKind.Subject -> subjectName(kind.subject)
        is EvaluationStepKind.ClassPredicate -> when (val predicate = kind.predicate) {
            is PredicateExpr.And -> DSL_AND
            is PredicateExpr.Or -> DSL_OR
            else -> predicate.dslText()
        }
        is EvaluationStepKind.ClassCondition -> when (val condition = kind.condition) {
            is ConditionExpr.And -> DSL_AND
            is ConditionExpr.Or -> DSL_OR
            else -> condition.dslText()
        }
        is EvaluationStepKind.MemberPredicate -> when (val predicate = kind.predicate) {
            is MemberPredicateExpr.And -> DSL_AND
            is MemberPredicateExpr.Or -> DSL_OR
            else -> predicate.dslText()
        }
        is EvaluationStepKind.MemberCondition -> when (val condition = kind.condition) {
            is MemberConditionExpr.And -> DSL_AND
            is MemberConditionExpr.Or -> DSL_OR
            else -> condition.dslText()
        }
    }

    private fun reasonText(step: EvaluationStep): String {
        val text = when (val reason = step.reason) {
            null -> return ""
            is StepReason.Observed -> when (step.kind) {
                is EvaluationStepKind.Scope -> ArchUnitLensBundle.message(
                    if (step.verdict == StepVerdict.TRUE) "explain.scope.includes" else "explain.scope.excludes",
                    reason.fact,
                )
                else -> reason.fact.ifEmpty { "\"\"" }
            }
            is StepReason.Undecided -> undecidedText(reason.cause)
        }
        return " $text"
    }

    private fun undecidedText(cause: UndecidedCause): String = ArchUnitLensBundle.message(
        when (cause) {
            UndecidedCause.UNPARSED_CALL -> "explain.undecided.unparsedCall"
            UndecidedCause.UNRESOLVED_ANNOTATION -> "explain.undecided.unresolvedAnnotation"
            UndecidedCause.UNRESOLVED_TYPE_OR_HIERARCHY -> "explain.undecided.unresolvedTypeOrHierarchy"
            UndecidedCause.UNDETERMINED_NAME -> "explain.undecided.undeterminedName"
            UndecidedCause.UNDETERMINED_DECLARATION_FACT -> "explain.undecided.undeterminedDeclarationFact"
            UndecidedCause.JUDGED_PER_ACCESS -> "explain.undecided.judgedPerAccess"
            UndecidedCause.UNDECIDED_OPERAND -> "explain.undecided.undecidedOperand"
            UndecidedCause.NO_DECLARING_CLASS -> "explain.undecided.noDeclaringClass"
            UndecidedCause.UNRESOLVED_RETURN_TYPE -> "explain.undecided.unresolvedReturnType"
            UndecidedCause.UNRESOLVED_FIELD_TYPE -> "explain.undecided.unresolvedFieldType"
            UndecidedCause.UNDETERMINED_PARAMETER_TYPES -> "explain.undecided.undeterminedParameterTypes"
        },
    )

    private fun outcomeText(outcome: ExplanationOutcome): String = when (outcome) {
        ExplanationOutcome.OutOfScope -> ArchUnitLensBundle.message("explain.outcome.outOfScope")
        ExplanationOutcome.NotSelected -> ArchUnitLensBundle.message("explain.outcome.notSelected")
        ExplanationOutcome.SelectorUndecided -> ArchUnitLensBundle.message("explain.outcome.selectorUndecided")
        ExplanationOutcome.ConditionUndecided -> ArchUnitLensBundle.message("explain.outcome.conditionUndecided")
        ExplanationOutcome.Satisfied -> ArchUnitLensBundle.message("explain.outcome.satisfied")
        is ExplanationOutcome.Reported -> if (outcome.suppressed) {
            ArchUnitLensBundle.message("explain.outcome.reportedSuppressed", outcome.violations)
        } else {
            ArchUnitLensBundle.message("explain.outcome.reported", outcome.violations)
        }
        is ExplanationOutcome.ReportedPerAccess -> ArchUnitLensBundle.message(
            if (outcome.evidence == ConditionEvidence.DEPENDENCY) "explain.outcome.perDependency" else "explain.outcome.perAccess",
            outcome.warnings,
            outcome.suppressed,
        )
        is ExplanationOutcome.NoAnchor -> ArchUnitLensBundle.message("explain.outcome.noAnchor", outcome.violations)
        ExplanationOutcome.RemovedCode -> ArchUnitLensBundle.message("explain.outcome.removedCode")
        ExplanationOutcome.NotEvaluable -> ArchUnitLensBundle.message("explain.outcome.notEvaluable")
    }

    private fun skippedReason(applicability: RuleApplicability, packageName: String): String = when (applicability) {
        is RuleApplicability.Evaluated -> ""
        RuleApplicability.ExecutionPathUnconfirmed -> ArchUnitLensBundle.message("explain.skipped.unconfirmed")
        is RuleApplicability.OutOfScope -> ArchUnitLensBundle.message("explain.skipped.outOfScope", applicability.scope.label(), packageName)
        is RuleApplicability.NotEvaluated -> when (val status = applicability.status) {
            SupportStatus.Supported -> ArchUnitLensBundle.message("explain.skipped.notEvaluated")
            is SupportStatus.Unsupported -> ArchUnitLensBundle.message("explain.skipped.unsupported", status.reason.label())
        }
        is RuleApplicability.SelectorExcludesPackage ->
            ArchUnitLensBundle.message("explain.skipped.selectorExcludesPackage", applicability.predicate.dslText(), packageName)
        is RuleApplicability.NoLayerConstraint ->
            ArchUnitLensBundle.message("explain.skipped.noLayerConstraint", packageName, layersText(applicability.layers))
        RuleApplicability.NotImported -> ArchUnitLensBundle.message("explain.skipped.notImported")
        RuleApplicability.FamilyDisabled -> ArchUnitLensBundle.message("explain.skipped.familyDisabled")
    }

    private fun subjectName(subject: MemberSubjectKind): String = when (subject) {
        MemberSubjectKind.Members -> ArchUnitLensBundle.message("overview.subject.members")
        MemberSubjectKind.Fields -> ArchUnitLensBundle.message("overview.subject.fields")
        MemberSubjectKind.CodeUnits -> ArchUnitLensBundle.message("overview.subject.codeUnits")
        MemberSubjectKind.Methods -> ArchUnitLensBundle.message("overview.subject.methods")
        MemberSubjectKind.Constructors -> ArchUnitLensBundle.message("overview.subject.constructors")
    }

    private fun symbol(verdict: StepVerdict): String = when (verdict) {
        StepVerdict.TRUE -> "✔"
        StepVerdict.FALSE -> "✘"
        StepVerdict.UNKNOWN -> "?"
    }

    /** A step label padded to one width, so the nodes of the steps of a rule start in one column. */
    private fun label(key: String): String = ArchUnitLensBundle.message(key).padEnd(LABEL_WIDTH)

    /** Text lines, of which step lines put their verdict in one column after the widest step text. */
    private class Lines {
        private val lines = ArrayList<Pair<String, String?>>()

        fun text(text: String, indent: Int = 0) {
            lines += " ".repeat(indent) + text to null
        }

        fun step(text: String, indent: Int, verdict: String) {
            lines += " ".repeat(indent) + text to verdict
        }

        fun blank() {
            lines += "" to null
        }

        fun render(): String {
            val column = lines.filter { it.second != null }.maxOfOrNull { it.first.length }?.coerceAtMost(MAX_VERDICT_COLUMN) ?: 0
            return lines.joinToString("\n") { (text, verdict) ->
                if (verdict == null) text else "${text.padEnd(column)}  $verdict"
            }
        }
    }

    private const val INDENT = 2
    private const val LABEL_WIDTH = 11
    private const val MAX_VERDICT_COLUMN = 72
    private const val ARROW = "→ "
}
