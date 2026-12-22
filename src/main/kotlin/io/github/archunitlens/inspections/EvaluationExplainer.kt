package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.psi.PsiAnonymousClass
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiField
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.PsiTypeParameter
import com.intellij.util.concurrency.annotations.RequiresReadLock
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionEvidence
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.FileRules
import io.github.archunitlens.rules.LayerConstraint
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.appliesToPackage
import io.github.archunitlens.rules.conditionEvidence
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.rules.evaluator.ClassSubjectEvaluator
import io.github.archunitlens.rules.evaluator.ConstantConditionBranches
import io.github.archunitlens.rules.evaluator.DeclarationAnnotationCache
import io.github.archunitlens.rules.evaluator.EvaluationStep
import io.github.archunitlens.rules.evaluator.EvaluationStepKind
import io.github.archunitlens.rules.evaluator.EvaluationTrace
import io.github.archunitlens.rules.evaluator.ImplicitMembers
import io.github.archunitlens.rules.evaluator.LayerRuleEvaluator
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.rules.evaluator.StepVerdict
import io.github.archunitlens.rules.evaluator.codeOrigin
import io.github.archunitlens.rules.evaluator.includes
import io.github.archunitlens.rules.isInJavaSourceRoot
import io.github.archunitlens.rules.jvmBinaryName
import io.github.archunitlens.rules.mayMatchPackage
import io.github.archunitlens.settings.archUnitLensSettingsFor

/** Whether the `ArchUnitLens` inspection evaluates a discovered rule on a file, and if not, why not. */
internal sealed interface RuleApplicability {
    /** The inspection evaluates [rule] on the file. */
    data class Evaluated(val rule: LiveArchRule) : RuleApplicability

    /** No test class that the plugin can see runs the rule, so it is not evaluated anywhere. */
    data object ExecutionPathUnconfirmed : RuleApplicability

    /** The [scope] of the test classes that run the rule does not include the package of the file. */
    data class OutOfScope(val scope: AnalyzeScope) : RuleApplicability

    /** The rule is metadata-only: [status] holds the reason it is not evaluated. */
    data class NotEvaluated(val status: SupportStatus) : RuleApplicability

    /** The package leaves of the selector [predicate] select no class of the package of the file. */
    data class SelectorExcludesPackage(val predicate: PredicateExpr) : RuleApplicability

    /** The package of the file is in [layers] of the layer rule, by name, and no constraint concerns the dependencies of its classes. */
    data class NoLayerConstraint(val layers: Set<String>) : RuleApplicability

    /**
     * The package is in scope, but no test class that runs the rule imports the file: the file is not on the test
     * runtime classpath of the module the test class runs in, or an import option of `@AnalyzeClasses` leaves it out.
     */
    data object NotImported : RuleApplicability

    /** The settings turn off the rule family of the rule. */
    data object FamilyDisabled : RuleApplicability
}

/**
 * A discovered rule with its [applicability] to one file. [importedWithFile] tells that a test class that runs the rule
 * imports the file, so ArchUnit checks the file against it.
 */
internal class RuleApplicabilityEntry(
    val discovery: DiscoveredArchRule,
    val applicability: RuleApplicability,
    val importedWithFile: Boolean = false,
)

/** Whether the inspection runs on a file at all. */
internal enum class FileEvaluationStatus {
    /** The inspection evaluates the rules that apply to the file. */
    EVALUATED,

    /** The file is not under a Java source root, so the inspection reports nothing in it. */
    NOT_IN_JAVA_SOURCE_ROOT,

    /**
     * The editor does not run the inspection on the file: the inspection profile turns it off for the file or the
     * highlighting level of the file skips inspections.
     */
    INSPECTION_OFF,
}

/**
 * Every discovered rule of the project with its applicability to one file of [packageName], the rules the inspection
 * evaluates first, each group in discovery order. It holds no PSI besides the smart pointers of the discoveries.
 */
internal class FileRuleApplicability(
    val packageName: String,
    val status: FileEvaluationStatus,
    val rules: List<RuleApplicabilityEntry>,
)

/** What the inspection does with a rule on a class or a member, as the explanation shows it. */
internal sealed interface ExplanationOutcome {
    /** The scope of the rule does not include the package. */
    data object OutOfScope : ExplanationOutcome

    /** The selector is definitely false: the rule does not apply, so it gives no warning. */
    data object NotSelected : ExplanationOutcome

    /** The selector cannot be decided, so the verdict is withheld and no warning is shown. */
    data object SelectorUndecided : ExplanationOutcome

    /** The condition cannot be decided, so the verdict is withheld and no warning is shown. */
    data object ConditionUndecided : ExplanationOutcome

    /** The selector selects the class or member and it satisfies the rule. */
    data object Satisfied : ExplanationOutcome

    /** The condition is violated with [violations] details, reported unless the warning is [suppressed]. */
    data class Reported(val violations: Int, val suppressed: Boolean) : ExplanationOutcome

    /**
     * The condition is judged per access or dependency of the [evidence] kind: [warnings] are shown in the own code of
     * the class, and [suppressed] more are suppressed.
     */
    data class ReportedPerAccess(
        val evidence: ConditionEvidence,
        val warnings: Int,
        val suppressed: Int,
    ) : ExplanationOutcome

    /**
     * The condition is violated with [violations] details, but the class has no element to report them on, such as a
     * class whose name is still missing while it is typed, so the inspection shows no warning.
     */
    data class NoAnchor(val violations: Int) : ExplanationOutcome

    /**
     * The class or member would be reported or withheld, but javac writes no class file for the class, which is declared
     * in code that a constant condition removes or in the `catch` clause of an empty `try` block, so the inspection shows
     * no warning.
     */
    data object RemovedCode : ExplanationOutcome

    /** The condition mixes leaves that nothing evaluates together; the inspection skips the rule. */
    data object NotEvaluable : ExplanationOutcome
}

/** The steps and outcome of a class rule on one class. [negated] tells that the steps show the negated condition. */
internal class ClassRuleExplanation(
    val steps: List<EvaluationStep>,
    val evidence: ConditionEvidence?,
    val negated: Boolean,
    val outcome: ExplanationOutcome,
)

/**
 * The [layers] of a layer rule that a class is in, by name, the [constraints] that its dependencies can violate, in the
 * order of the rule, and what the inspection reports on them.
 */
internal class LayerRuleExplanation(
    val layers: Set<String>,
    val constraints: List<LayerConstraint>,
    val outcome: ExplanationOutcome,
)

/** The steps and outcome of a member rule on one member, named by [label]; [implicit] for a member without a declaration. */
internal class MemberExplanation(
    val label: String,
    val implicit: Boolean,
    val steps: List<EvaluationStep>,
    val outcome: ExplanationOutcome,
)

/**
 * One rule in an explanation: [classRule], [layerRule], or [subject] and [members], are set when the inspection evaluates
 * the rule.
 * [negativeMembers] tells that the member rule is a negative rule, such as a `noFields()` rule, whose condition is
 * violated when it holds. [predefinedRule] is the predefined rule of ArchUnit that the rule field is assigned, if any.
 */
internal class RuleExplanation(
    val id: RuleId,
    val applicability: RuleApplicability,
    val classRule: ClassRuleExplanation? = null,
    val layerRule: LayerRuleExplanation? = null,
    val subject: MemberSubjectKind? = null,
    val members: List<MemberExplanation> = emptyList(),
    val negativeMembers: Boolean = false,
    val predefinedRule: String? = null,
)

/** Why the inspection reports or does not report each rule on the class [className] of [packageName]. Holds no PSI. */
internal class ClassEvaluationExplanation(
    val className: String,
    val packageName: String,
    val fileStatus: FileEvaluationStatus,
    val rules: List<RuleExplanation>,
)

/**
 * Explains the verdicts of the `ArchUnitLens` inspection on a class step by step. It reads the rules from the same
 * lookup as the inspection and runs the same evaluation functions with an [EvaluationTrace], so the explanation cannot
 * disagree with the editor. Code access, dependency, and layer rules are judged per access by the inspection visitor itself,
 * restricted to the rule, and the explanation counts its warnings. Everything here needs a read action in smart mode.
 */
internal object EvaluationExplainer {
    /** The applicability of every discovered rule to [file], as the inspection decides it. */
    @RequiresReadLock
    fun fileApplicability(project: Project, file: PsiJavaFile): FileRuleApplicability = applicability(project, file).first

    /** The explanation of every discovered rule on [aClass]. */
    @RequiresReadLock
    fun explainClass(project: Project, aClass: PsiClass): ClassEvaluationExplanation {
        val javaFile = aClass.containingFile as? PsiJavaFile
        val className = classLabel(aClass)
        if (javaFile == null) return ClassEvaluationExplanation(className, "", FileEvaluationStatus.NOT_IN_JAVA_SOURCE_ROOT, emptyList())
        val (applicability, fileRules) = applicability(project, javaFile)
        val packageName = javaFile.packageName
        val context = ClassContext(project, javaFile, aClass, packageName, fileRules)
        val rules = applicability.rules.map { entry ->
            ProgressManager.checkCanceled()
            val predefinedRule = entry.discovery.descriptor.predefinedRule
            when (val applies = entry.applicability) {
                is RuleApplicability.Evaluated -> when (val rule = applies.rule) {
                    is ClassConventionRule -> RuleExplanation(
                        entry.discovery.id,
                        applies,
                        classRule = context.explain(rule),
                        predefinedRule = predefinedRule,
                    )
                    is MemberConventionRule -> RuleExplanation(
                        entry.discovery.id,
                        applies,
                        subject = rule.subject,
                        members = context.explain(rule),
                        negativeMembers = rule.polarity == RulePolarity.NEGATIVE,
                        predefinedRule = predefinedRule,
                    )
                    is LayerConventionRule -> RuleExplanation(entry.discovery.id, applies, layerRule = context.explain(rule))
                }
                else -> RuleExplanation(entry.discovery.id, applies, predefinedRule = predefinedRule)
            }
        }
        return ClassEvaluationExplanation(className, packageName, applicability.status, rules)
    }

    private fun applicability(project: Project, file: PsiJavaFile): Pair<FileRuleApplicability, FileRules?> {
        val packageName = file.packageName
        val virtualFile = file.virtualFile
        if (virtualFile == null || !ProjectFileIndex.getInstance(project).isInJavaSourceRoot(virtualFile)) {
            return FileRuleApplicability(packageName, FileEvaluationStatus.NOT_IN_JAVA_SOURCE_ROOT, emptyList()) to null
        }
        if (!isInspectedByEditor(project, file, ArchUnitLensInspection().shortName)) {
            return FileRuleApplicability(packageName, FileEvaluationStatus.INSPECTION_OFF, emptyList()) to null
        }
        val service = project.service<ArchRuleProjectService>()
        // The rules that apply to the file, the instances that FileRules.importedClasses identifies, come from one
        // snapshot; the other rules of the project are read after it only to list them with the reason they are skipped.
        val fileRules = service.fileRules(virtualFile, packageName)
        // The same declaration can differ between them: a file that only an older ArchUnit checks does not evaluate the rule.
        val imported = fileRules.discoveries.mapTo(HashSet()) { it.descriptor.sourcePointer }
        val settings = archUnitLensSettingsFor(project)

        fun applicabilityOf(discovery: DiscoveredArchRule): RuleApplicability {
            val rule = discovery.liveRule
            return when {
                discovery.executionPathUnconfirmed -> RuleApplicability.ExecutionPathUnconfirmed
                !(rule?.analyzeScope ?: discovery.descriptor.scope).includes(packageName) ->
                    RuleApplicability.OutOfScope(rule?.analyzeScope ?: discovery.descriptor.scope)
                rule == null -> RuleApplicability.NotEvaluated(discovery.descriptor.supportStatus)
                rule is ClassConventionRule && !rule.predicate.mayMatchPackage(packageName) ->
                    RuleApplicability.SelectorExcludesPackage(rule.predicate)
                rule is LayerConventionRule && !rule.appliesToPackage(packageName) ->
                    RuleApplicability.NoLayerConstraint(LayerRuleEvaluator.placeOf(rule.layerRule, packageName).layers)
                discovery.descriptor.sourcePointer !in imported -> RuleApplicability.NotImported
                !rule.isEnabledBy(settings) -> RuleApplicability.FamilyDisabled
                else -> RuleApplicability.Evaluated(rule)
            }
        }
        val entries = (fileRules.discoveries + service.discoveries().filterNot { it.descriptor.sourcePointer in imported })
            .map { RuleApplicabilityEntry(it, applicabilityOf(it), importedWithFile = it.descriptor.sourcePointer in imported) }
        val (evaluated, skipped) = entries.partition { it.applicability is RuleApplicability.Evaluated }
        return FileRuleApplicability(packageName, FileEvaluationStatus.EVALUATED, evaluated + skipped) to fileRules
    }

    private fun classLabel(aClass: PsiClass): String = aClass.jvmBinaryName
        ?: aClass.qualifiedName
        ?: (aClass as? PsiAnonymousClass)?.let { "new ${it.baseClassType.presentableText}() { ... }" }
        ?: aClass.name
        ?: ""

    /** One class of an explanation, with what its rules share: the file's rules, the inspection, and per-pass caches. */
    private class ClassContext(
        private val project: Project,
        private val file: PsiJavaFile,
        private val aClass: PsiClass,
        private val packageName: String,
        private val fileRules: FileRules?,
    ) {
        private val inspection = ArchUnitLensInspection()
        private val session = ClassHierarchySession()
        private val annotations = DeclarationAnnotationCache()
        private val classRemoved by lazy(LazyThreadSafetyMode.NONE) { ConstantConditionBranches().isClassRemoved(aClass) }

        fun explain(rule: ClassConventionRule): ClassRuleExplanation {
            val trace = EvaluationTrace()
            val imports = fileRules?.importedClasses(rule) ?: return ClassRuleExplanation(emptyList(), null, false, ExplanationOutcome.NotEvaluable)
            val evidence = rule.conditionEvidence
            val selected = ClassSubjectEvaluator.matches(rule, aClass, packageName, session, imports, trace)
            val outcome = when {
                !selected -> unselectedOutcome(trace.steps)
                evidence == null -> ExplanationOutcome.NotEvaluable
                evidence == ConditionEvidence.DECLARATION -> {
                    val violations = ClassSubjectEvaluator.violations(rule, aClass, packageName, session, imports, trace)
                    conditionOutcome(violations.size, trace.steps.conditionVerdict(), classAnchor())
                }
                else -> perAccessOutcome(rule, evidence)
            }
            return ClassRuleExplanation(trace.steps, evidence, rule.polarity == RulePolarity.NEGATIVE, outcome.unlessRemoved())
        }

        fun explain(rule: LayerConventionRule): LayerRuleExplanation {
            val place = LayerRuleEvaluator.placeOf(rule.layerRule, packageName)
            return LayerRuleExplanation(
                place.layers,
                LayerRuleEvaluator.constraintsOn(rule.layerRule, place),
                perAccessOutcome(rule, ConditionEvidence.DEPENDENCY),
            )
        }

        fun explain(rule: MemberConventionRule): List<MemberExplanation> = membersOf(rule.subject).map { member ->
            ProgressManager.checkCanceled()
            val trace = EvaluationTrace()
            val selected = MemberSubjectEvaluator.matches(
                rule,
                member.member,
                packageName,
                { declaringClass, classPackageName, predicate ->
                    ClassSubjectEvaluator.matchesPredicate(declaringClass, classPackageName, predicate, session, trace)
                },
                annotations,
                trace,
            )
            val evaluated = if (selected) {
                val violations = MemberSubjectEvaluator.violations(rule, member.member, annotations, trace)
                conditionOutcome(violations.size, trace.steps.conditionVerdict(), member.anchor)
            } else {
                unselectedOutcome(trace.steps)
            }
            MemberExplanation(member.label, member.implicit, trace.steps, evaluated.unlessRemoved())
        }

        /** This outcome of the class or of a member of it, which the inspection drops when javac removes the class. */
        private fun ExplanationOutcome.unlessRemoved(): ExplanationOutcome {
            val dropped = this is ExplanationOutcome.Reported ||
                this is ExplanationOutcome.NoAnchor ||
                this == ExplanationOutcome.SelectorUndecided ||
                this == ExplanationOutcome.ConditionUndecided
            return if (dropped && classRemoved) ExplanationOutcome.RemovedCode else this
        }

        private fun unselectedOutcome(steps: List<EvaluationStep>): ExplanationOutcome = when {
            steps.any { it.kind is EvaluationStepKind.Scope && it.verdict != StepVerdict.TRUE } -> ExplanationOutcome.OutOfScope
            steps.last().verdict == StepVerdict.UNKNOWN -> ExplanationOutcome.SelectorUndecided
            else -> ExplanationOutcome.NotSelected
        }

        /** [anchor] is the element the inspection reports a violation on, or `null` when it has none and reports nothing. */
        private fun conditionOutcome(
            violations: Int,
            conditionVerdict: StepVerdict,
            anchor: PsiElement?,
        ): ExplanationOutcome = when {
            violations > 0 && anchor == null -> ExplanationOutcome.NoAnchor(violations)
            violations > 0 -> ExplanationOutcome.Reported(violations, anchor != null && inspection.isSuppressedFor(anchor))
            conditionVerdict == StepVerdict.UNKNOWN -> ExplanationOutcome.ConditionUndecided
            else -> ExplanationOutcome.Satisfied
        }

        /**
         * The element the inspection reports a class violation on: the anchor of an anonymous class and the name of any
         * other class. Without one, as for a class whose name is still missing while it is typed, it reports nothing.
         */
        private fun classAnchor(): PsiElement? = when (aClass) {
            is PsiAnonymousClass -> ImplicitMembers.anonymousClassAnchor(aClass)
            else -> aClass.nameIdentifier
        }

        /**
         * Runs the inspection visitor on the file for [rule] only and counts the warnings in the own code of the class,
         * where the inspection judges [rule] access by access or dependency by dependency.
         */
        private fun perAccessOutcome(rule: LiveArchRule, evidence: ConditionEvidence): ExplanationOutcome {
            val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
            val visitor = inspection.buildVisitor(holder, ClassHierarchySession(), ruleFilter = { it == rule })
            if (visitor !== PsiElementVisitor.EMPTY_VISITOR) {
                file.accept(
                    object : PsiRecursiveElementWalkingVisitor() {
                        override fun visitElement(element: PsiElement) {
                            ProgressManager.checkCanceled()
                            element.accept(visitor)
                            super.visitElement(element)
                        }
                    },
                )
            }
            val anchors = holder.results.mapNotNull { it.psiElement }.filter { it.codeOrigin() == aClass }
            val suppressed = anchors.count { inspection.isSuppressedFor(it) }
            return ExplanationOutcome.ReportedPerAccess(evidence, anchors.size - suppressed, suppressed)
        }

        /** The members the inspection visits in the class, declared ones first, then the members the language mandates. */
        private fun membersOf(subject: MemberSubjectKind): List<ExplainedMember> {
            if (aClass is PsiTypeParameter) return emptyList()
            val declared = (aClass.fields.asList<PsiMember>() + aClass.methods).filter(subject::includes)
            val implicit = ImplicitMembers.of(aClass).filter { subject.includes(it.member) }
            return declared.filter { it.isPhysical && it.containingClass == aClass }.map { member ->
                ExplainedMember(member, memberLabel(member), member.nameAnchor(), implicit = false)
            } + implicit.map { ExplainedMember(it.member, it.signature, it.anchor, implicit = true) }
        }
    }
}

private class ExplainedMember(
    val member: PsiMember,
    val label: String,
    val anchor: PsiElement,
    val implicit: Boolean,
)

/** The verdict of the condition, the last condition step; unknown when the condition was not evaluated. */
private fun List<EvaluationStep>.conditionVerdict(): StepVerdict = lastOrNull {
    it.kind is EvaluationStepKind.ClassCondition || it.kind is EvaluationStepKind.MemberCondition
}?.verdict ?: StepVerdict.UNKNOWN

/** The element a warning on this declared member is reported on, as the inspection does. */
private fun PsiMember.nameAnchor(): PsiElement = when (this) {
    is PsiField -> nameIdentifier
    is PsiMethod -> nameIdentifier ?: this
    else -> this
}

private fun memberLabel(member: PsiMember): String = when (member) {
    is PsiMethod -> "${member.name}(${member.parameterList.parameters.joinToString { it.type.presentableText }})"
    else -> member.name.orEmpty()
}
