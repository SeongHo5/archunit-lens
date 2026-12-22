package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMember
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import org.jetbrains.annotations.TestOnly
import java.util.concurrent.atomic.AtomicLong

/** The three-valued result of one evaluation step: the fact holds, does not hold, or cannot be decided from source. */
internal enum class StepVerdict {
    TRUE,
    FALSE,
    UNKNOWN,
    ;

    companion object {
        /** The verdict of a three-valued [value], `null` meaning unknown. */
        fun of(value: Boolean?): StepVerdict = when (value) {
            true -> TRUE
            false -> FALSE
            null -> UNKNOWN
        }
    }
}

/** What one evaluation step decides. Each kind holds the rule IR node or the input it evaluates, never PSI. */
internal sealed interface EvaluationStepKind {
    /** Whether the [scope] of the rule's execution paths includes [packageName], the package of the evaluated code. */
    data class Scope(val scope: AnalyzeScope, val packageName: String) : EvaluationStepKind

    /** Whether the member is of the [subject] kind of a member rule: a field, a method, or a constructor. */
    data class Subject(val subject: MemberSubjectKind) : EvaluationStepKind

    /** A node of the selector of a class rule. */
    data class ClassPredicate(val predicate: PredicateExpr) : EvaluationStepKind

    /** A node of the condition that a class selected by a class rule must satisfy. */
    data class ClassCondition(val condition: ConditionExpr) : EvaluationStepKind

    /** A node of the selector of a member rule. */
    data class MemberPredicate(val predicate: MemberPredicateExpr) : EvaluationStepKind

    /** A node of the condition of a member rule, as written: a negative rule, such as a `noMethods()` rule, is violated when it holds. */
    data class MemberCondition(val condition: MemberConditionExpr) : EvaluationStepKind
}

/** Why a step has its verdict. */
internal sealed interface StepReason {
    /** The fact read from the code that decided the step, such as the package or the simple name of the class. */
    data class Observed(val fact: String) : StepReason

    /** Why the step has no verdict. */
    data class Undecided(val cause: UndecidedCause) : StepReason
}

/** What keeps a step from a verdict. A verdict that is not proven gives no warning. */
internal enum class UndecidedCause {
    /** The parser kept the DSL call as text only. */
    UNPARSED_CALL,

    /** An annotation on the declaration, or a meta-annotation, does not resolve or its retention is not known. */
    UNRESOLVED_ANNOTATION,

    /** The named type does not resolve, or a type in the `extends`/`implements` hierarchy does not. */
    UNRESOLVED_TYPE_OR_HIERARCHY,

    /** The name that ArchUnit reads from the class file depends on javac, as for local and anonymous classes. */
    UNDETERMINED_NAME,

    /** The declaration fact, such as a modifier or the position of the class, is not determined from source. */
    UNDETERMINED_DECLARATION_FACT,

    /** An access or dependency leaf, which the inspection judges access by access rather than per class. */
    JUDGED_PER_ACCESS,

    /** An operand of `and` or `or` is undecided; its own step tells why. */
    UNDECIDED_OPERAND,

    /** The member has no declaring class to evaluate the class selector on. */
    NO_DECLARING_CLASS,

    /** The return type of the method does not resolve. */
    UNRESOLVED_RETURN_TYPE,

    /** The type of the field does not resolve. */
    UNRESOLVED_FIELD_TYPE,

    /**
     * A parameter type does not resolve, or javac adds parameters that the source does not show, as for a constructor of
     * an enum or of an inner, local, or anonymous class.
     */
    UNDETERMINED_PARAMETER_TYPES,
}

/** One evaluated node with its three-valued [verdict], why it has it, and the steps it was decided from. */
internal data class EvaluationStep(
    val kind: EvaluationStepKind,
    val verdict: StepVerdict,
    val reason: StepReason?,
    val children: List<EvaluationStep>,
)

/**
 * Collects the steps of one evaluation, for "Explain ArchUnit rule evaluation". The evaluators take it as an optional
 * last argument and record each node they evaluate together with the verdict they return, so the explanation shows the
 * verdict of the very evaluation the inspection runs. The inspection never passes one, so its evaluation creates no
 * step. An instance is for one thread and one explanation; it holds no PSI.
 */
internal class EvaluationTrace {
    private var open: MutableList<EvaluationStep> = ArrayList()

    init {
        CREATED_TRACES.incrementAndGet()
    }

    /** The steps recorded at the top level, in evaluation order. */
    val steps: List<EvaluationStep>
        get() = open.toList()

    /**
     * Runs [evaluate] and records its result as a step of [kind], with the steps that [evaluate] recorded as its
     * children. [verdictOf] maps the result to a verdict and [reasonOf] tells why. The result is returned unchanged.
     */
    fun <T> record(
        kind: EvaluationStepKind,
        verdictOf: (T) -> StepVerdict,
        reasonOf: (StepVerdict) -> StepReason?,
        evaluate: () -> T,
    ): T {
        val parent = open
        val children = ArrayList<EvaluationStep>()
        open = children
        val result = try {
            evaluate()
        } finally {
            open = parent
        }
        val verdict = verdictOf(result)
        parent += EvaluationStep(kind, verdict, reasonOf(verdict), children)
        return result
    }

    internal companion object {
        /** How many traces were created in this JVM, which the regular inspection must not change. */
        @TestOnly
        fun createdCount(): Long = CREATED_TRACES.get()
    }
}

private val CREATED_TRACES = AtomicLong()

/** Whether [scope] includes [packageName], recorded as the scope step in [trace] when there is one. */
internal fun scopeIncludes(
    scope: AnalyzeScope,
    packageName: String,
    trace: EvaluationTrace?,
): Boolean {
    if (trace == null) return scope.includes(packageName)
    return trace.record(EvaluationStepKind.Scope(scope, packageName), StepVerdict::of, { StepReason.Observed(packageName) }) {
        scope.includes(packageName)
    }
}

/** A class condition result is satisfied when empty, violated otherwise, and unknown when `null`. */
internal fun classConditionVerdict(violations: List<ClassConditionViolation>?): StepVerdict = when {
    violations == null -> StepVerdict.UNKNOWN
    violations.isEmpty() -> StepVerdict.TRUE
    else -> StepVerdict.FALSE
}

/** Why [predicate] has [verdict] for [aClass] of [packageName]. */
internal fun classPredicateReason(
    aClass: PsiClass,
    packageName: String,
    predicate: PredicateExpr,
    verdict: StepVerdict,
): StepReason? = if (verdict == StepVerdict.UNKNOWN) {
    StepReason.Undecided(undecidedCause(predicate))
} else {
    observedClassFact(aClass, packageName, predicate)?.let(StepReason::Observed)
}

/** Why [condition] has [verdict] for [aClass] of [packageName]. */
internal fun classConditionReason(
    aClass: PsiClass,
    packageName: String,
    condition: ConditionExpr,
    verdict: StepVerdict,
): StepReason? = if (verdict == StepVerdict.UNKNOWN) {
    StepReason.Undecided(undecidedCause(condition))
} else {
    observedClassFact(aClass, packageName, condition)?.let(StepReason::Observed)
}

/** Why [predicate] has [verdict] for [member]. */
internal fun memberPredicateReason(
    member: PsiMember,
    predicate: MemberPredicateExpr,
    verdict: StepVerdict,
): StepReason? = if (verdict != StepVerdict.UNKNOWN) {
    when (predicate) {
        is MemberPredicateExpr.HaveName,
        is MemberPredicateExpr.HaveNameMatching,
        is MemberPredicateExpr.HaveNameStartingWith,
        is MemberPredicateExpr.HaveNameContaining,
        is MemberPredicateExpr.HaveNameEndingWith,
        -> MemberDeclarationFacts.name(member)?.let(StepReason::Observed)
        is MemberPredicateExpr.DeclaredIn -> MemberDeclarationFacts.declaringClassName(member)?.let(StepReason::Observed)
        else -> null
    }
} else {
    StepReason.Undecided(
        when (predicate) {
            MemberPredicateExpr.All -> UndecidedCause.UNDECIDED_OPERAND
            is MemberPredicateExpr.IsAnnotatedWith -> UndecidedCause.UNRESOLVED_ANNOTATION
            is MemberPredicateExpr.DeclaredInClasses, is MemberPredicateExpr.DeclaredIn -> when {
                member.containingClass == null -> UndecidedCause.NO_DECLARING_CLASS
                predicate is MemberPredicateExpr.DeclaredIn -> UndecidedCause.UNDETERMINED_NAME
                else -> UndecidedCause.UNDECIDED_OPERAND
            }
            is MemberPredicateExpr.HaveModifier -> UndecidedCause.UNDETERMINED_DECLARATION_FACT
            is MemberPredicateExpr.HaveName,
            is MemberPredicateExpr.HaveNameMatching,
            is MemberPredicateExpr.HaveNameStartingWith,
            is MemberPredicateExpr.HaveNameContaining,
            is MemberPredicateExpr.HaveNameEndingWith,
            -> UndecidedCause.UNDETERMINED_NAME
            is MemberPredicateExpr.HaveRawReturnType -> UndecidedCause.UNRESOLVED_RETURN_TYPE
            is MemberPredicateExpr.HaveRawParameterTypes -> UndecidedCause.UNDETERMINED_PARAMETER_TYPES
            is MemberPredicateExpr.HaveRawType -> UndecidedCause.UNRESOLVED_FIELD_TYPE
            is MemberPredicateExpr.And, is MemberPredicateExpr.Or -> UndecidedCause.UNDECIDED_OPERAND
        },
    )
}

/** Why [condition] has [verdict] for [member]. */
internal fun memberConditionReason(
    member: PsiMember,
    condition: MemberConditionExpr,
    verdict: StepVerdict,
): StepReason? = when {
    verdict != StepVerdict.UNKNOWN -> when (condition) {
        is MemberConditionExpr.HaveName, is MemberConditionExpr.HaveNameMatching ->
            MemberDeclarationFacts.name(member)?.let(StepReason::Observed)
        else -> null
    }
    else -> StepReason.Undecided(
        when (condition) {
            MemberConditionExpr.BePrivate,
            MemberConditionExpr.BeStatic,
            is MemberConditionExpr.HaveModifier,
            -> UndecidedCause.UNDETERMINED_DECLARATION_FACT
            is MemberConditionExpr.HaveRawReturnType -> UndecidedCause.UNRESOLVED_RETURN_TYPE
            is MemberConditionExpr.BeAnnotatedWith -> UndecidedCause.UNRESOLVED_ANNOTATION
            is MemberConditionExpr.HaveName, is MemberConditionExpr.HaveNameMatching -> UndecidedCause.UNDETERMINED_NAME
            is MemberConditionExpr.And, is MemberConditionExpr.Or -> UndecidedCause.UNDECIDED_OPERAND
        },
    )
}

private fun undecidedCause(predicate: PredicateExpr): UndecidedCause = when (predicate) {
    is PredicateExpr.Leaf -> UndecidedCause.UNPARSED_CALL
    is PredicateExpr.AreAnnotatedWith,
    is PredicateExpr.AreNotAnnotatedWith,
    is PredicateExpr.AreMetaAnnotatedWith,
    -> UndecidedCause.UNRESOLVED_ANNOTATION
    is PredicateExpr.AreAssignableTo,
    is PredicateExpr.Implement,
    is PredicateExpr.AreAssignableFrom,
    -> UndecidedCause.UNRESOLVED_TYPE_OR_HIERARCHY
    is PredicateExpr.HaveSimpleNameEndingWith,
    is PredicateExpr.HaveSimpleNameNotEndingWith,
    is PredicateExpr.HaveSimpleName,
    is PredicateExpr.HaveSimpleNameStartingWith,
    is PredicateExpr.HaveSimpleNameContaining,
    is PredicateExpr.HaveFullyQualifiedName,
    is PredicateExpr.HaveNameMatching,
    -> UndecidedCause.UNDETERMINED_NAME
    PredicateExpr.All,
    is PredicateExpr.ResideInPackages,
    is PredicateExpr.ResideOutsideOfPackages,
    is PredicateExpr.HavePosition,
    is PredicateExpr.HaveVisibility,
    is PredicateExpr.HaveModifier,
    is PredicateExpr.AreAnnotations,
    is PredicateExpr.AreInterfaces,
    is PredicateExpr.AreEnums,
    is PredicateExpr.AreRecords,
    -> UndecidedCause.UNDETERMINED_DECLARATION_FACT
    is PredicateExpr.And, is PredicateExpr.Or -> UndecidedCause.UNDECIDED_OPERAND
}

private fun undecidedCause(condition: ConditionExpr): UndecidedCause = when (condition) {
    is ConditionExpr.Leaf -> UndecidedCause.UNPARSED_CALL
    is ConditionExpr.BeAnnotatedWith,
    is ConditionExpr.BeMetaAnnotatedWith,
    -> UndecidedCause.UNRESOLVED_ANNOTATION
    is ConditionExpr.BeAssignableTo,
    is ConditionExpr.BeAssignableFrom,
    is ConditionExpr.Implement,
    -> UndecidedCause.UNRESOLVED_TYPE_OR_HIERARCHY
    is ConditionExpr.HaveSimpleNameEndingWith,
    is ConditionExpr.HaveSimpleName,
    is ConditionExpr.HaveSimpleNameStartingWith,
    is ConditionExpr.HaveSimpleNameContaining,
    is ConditionExpr.HaveFullyQualifiedName,
    is ConditionExpr.HaveNameMatching,
    -> UndecidedCause.UNDETERMINED_NAME
    is ConditionExpr.ResideInPackages,
    is ConditionExpr.ResideOutsideOfPackages,
    is ConditionExpr.HavePosition,
    is ConditionExpr.HaveVisibility,
    is ConditionExpr.BeInterfaces,
    is ConditionExpr.BeEnums,
    is ConditionExpr.BeRecords,
    is ConditionExpr.HaveModifier,
    -> UndecidedCause.UNDETERMINED_DECLARATION_FACT
    is ConditionExpr.AccessField,
    is ConditionExpr.CallMethod,
    is ConditionExpr.CallConstructor,
    is ConditionExpr.Dependency,
    -> UndecidedCause.JUDGED_PER_ACCESS
    is ConditionExpr.And, is ConditionExpr.Or -> UndecidedCause.UNDECIDED_OPERAND
}

/** The package or name that a package or name leaf read, for display; `null` for the other leaves. */
private fun observedClassFact(
    aClass: PsiClass,
    packageName: String,
    node: Any,
): String? = when (node) {
    is PredicateExpr.ResideInPackages,
    is PredicateExpr.ResideOutsideOfPackages,
    is ConditionExpr.ResideInPackages,
    is ConditionExpr.ResideOutsideOfPackages,
    -> packageName
    is PredicateExpr.HaveSimpleNameEndingWith,
    is PredicateExpr.HaveSimpleNameNotEndingWith,
    is PredicateExpr.HaveSimpleName,
    is PredicateExpr.HaveSimpleNameStartingWith,
    is PredicateExpr.HaveSimpleNameContaining,
    is ConditionExpr.HaveSimpleNameEndingWith,
    is ConditionExpr.HaveSimpleName,
    is ConditionExpr.HaveSimpleNameStartingWith,
    is ConditionExpr.HaveSimpleNameContaining,
    -> ClassDeclarationFacts.simpleName(aClass) ?: aClass.name
    is PredicateExpr.HaveFullyQualifiedName,
    is PredicateExpr.HaveNameMatching,
    is ConditionExpr.HaveFullyQualifiedName,
    is ConditionExpr.HaveNameMatching,
    -> ClassDeclarationFacts.binaryName(aClass)
    else -> null
}
