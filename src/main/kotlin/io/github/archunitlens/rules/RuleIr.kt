package io.github.archunitlens.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer

/**
 * Top-level ArchUnit DSL subject inferred from `ArchRuleDefinition` entry points.
 */
sealed interface SubjectKind {
    data object Classes : SubjectKind
    data object SingleClass : SubjectKind
    data object Members : SubjectKind
    data object Fields : SubjectKind
    data object CodeUnits : SubjectKind
    data object Constructors : SubjectKind
    data object Methods : SubjectKind
    data class CustomTransformer(val description: String?) : SubjectKind

    /** The declaration has no rule call chain to read the subject from, such as an `@ArchTest` method. */
    data object NotDetermined : SubjectKind
}

/**
 * Boolean predicate tree retained for normalized rule metadata.
 */
sealed interface PredicateExpr {
    data object All : PredicateExpr
    data class Leaf(val predicate: String) : PredicateExpr
    data class AreAnnotatedWith(val qualifiedName: String) : PredicateExpr
    data class AreNotAnnotatedWith(val qualifiedName: String) : PredicateExpr
    data class AreMetaAnnotatedWith(val qualifiedName: String, val expected: Boolean) : PredicateExpr
    data class AreAssignableTo(val qualifiedName: String, val expected: Boolean) : PredicateExpr
    data class Implement(val qualifiedName: String, val expected: Boolean) : PredicateExpr

    /** [patterns] must be package identifiers that [PackagePattern.of] accepts; they are compiled once here. */
    data class ResideInPackages(val patterns: List<String>) : PredicateExpr {
        internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
    }
    data class HaveSimpleNameEndingWith(val suffix: String) : PredicateExpr
    data class HaveSimpleNameNotEndingWith(val suffix: String) : PredicateExpr
    data class AreInterfaces(val expected: Boolean) : PredicateExpr
    data class AreEnums(val expected: Boolean) : PredicateExpr
    data class AreRecords(val expected: Boolean) : PredicateExpr
    data class And(val left: PredicateExpr, val right: PredicateExpr) : PredicateExpr
    data class Or(val left: PredicateExpr, val right: PredicateExpr) : PredicateExpr
}

/**
 * Boolean condition tree used by future subject-specific handlers.
 */
sealed interface ConditionExpr {
    data class Leaf(val condition: String) : ConditionExpr
    data class BeAnnotatedWith(val qualifiedName: String, val required: Boolean) : ConditionExpr

    /** [patterns] must be package identifiers that [PackagePattern.of] accepts; they are compiled once here. */
    data class ResideInPackages(val patterns: List<String>) : ConditionExpr {
        internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
    }
    data class HaveSimpleNameEndingWith(val suffix: String, val required: Boolean) : ConditionExpr
    data class BeInterfaces(val required: Boolean) : ConditionExpr
    data class BeEnums(val required: Boolean) : ConditionExpr
    data class BeRecords(val required: Boolean) : ConditionExpr
    data class HaveModifier(val modifier: ClassModifier, val required: Boolean) : ConditionExpr
    data class BeMetaAnnotatedWith(val qualifiedName: String, val required: Boolean) : ConditionExpr
    data class BeAssignableTo(val qualifiedName: String) : ConditionExpr
    data class AccessField(val ownerQualifiedName: String, val fieldName: String) : ConditionExpr
    data class CallMethod(
        val ownerQualifiedName: String,
        val methodName: String,
        val parameterTypeQualifiedNames: List<String>,
    ) : ConditionExpr
    data class CallConstructor(
        val ownerQualifiedName: String,
        val parameterTypeQualifiedNames: List<String>,
    ) : ConditionExpr
    data class And(val left: ConditionExpr, val right: ConditionExpr) : ConditionExpr
    data class Or(val left: ConditionExpr, val right: ConditionExpr) : ConditionExpr
}

/**
 * Statically evaluable selector facts for positive method and constructor subjects.
 */
sealed interface MemberPredicateExpr {
    data object All : MemberPredicateExpr
    data class IsAnnotatedWith(
        val qualifiedName: String,
        val metaAnnotated: Boolean,
    ) : MemberPredicateExpr

    data class DeclaredInClasses(val predicate: PredicateExpr) : MemberPredicateExpr
    data class And(val left: MemberPredicateExpr, val right: MemberPredicateExpr) : MemberPredicateExpr
    data class Or(val left: MemberPredicateExpr, val right: MemberPredicateExpr) : MemberPredicateExpr
}

/**
 * Statically evaluable declaration conditions for positive member subjects.
 */
sealed interface MemberConditionExpr {
    data object BePrivate : MemberConditionExpr
    data object BeStatic : MemberConditionExpr
    data class HaveRawReturnType(val qualifiedName: String) : MemberConditionExpr
    data class BeAnnotatedWith(
        val qualifiedName: String,
        val metaAnnotated: Boolean,
        val required: Boolean,
    ) : MemberConditionExpr

    data class HaveModifier(val modifier: String, val required: Boolean) : MemberConditionExpr
    data class HaveName(val name: String, val required: Boolean) : MemberConditionExpr
    data class HaveNameMatching(
        val pattern: String,
        val required: Boolean,
    ) : MemberConditionExpr {
        internal val compiledPattern = Regex(pattern)
    }
    data class And(val left: MemberConditionExpr, val right: MemberConditionExpr) : MemberConditionExpr
    data class Or(val left: MemberConditionExpr, val right: MemberConditionExpr) : MemberConditionExpr
}

/**
 * Positive declaration subjects that can be evaluated without visiting method bodies.
 */
sealed interface MemberSubjectKind {
    data object Fields : MemberSubjectKind
    data object Methods : MemberSubjectKind
    data object Constructors : MemberSubjectKind
}

/**
 * Class-level ArchUnit modifier facts that Java PSI can prove without loading
 * bytecode-only metadata or interpreting user code.
 */
enum class ClassModifier {
    FINAL,
}

/**
 * Determines whether a supported rule requires or forbids declarations that satisfy its condition.
 * [POSITIVE] reports selected declarations whose condition is not satisfied; [NEGATIVE] reports
 * selected declarations whose condition is satisfied.
 */
enum class RulePolarity {
    POSITIVE,
    NEGATIVE,
}

/**
 * Parser support state for a discovered ArchUnit rule or call chain.
 */
sealed interface SupportStatus {
    data object Supported : SupportStatus
    data class Unsupported(val reason: UnsupportedReason) : SupportStatus
}

/**
 * Stable reason why a discovered rule cannot safely produce live diagnostics.
 */
sealed interface UnsupportedReason {
    data object UnsupportedMultiPackageRuleShape : UnsupportedReason
    data object CustomOrMetaAnnotationPredicates : UnsupportedReason
    data object HelperBackedCustomCondition : UnsupportedReason
    data class UnsupportedEntryPoint(val entryPoint: String) : UnsupportedReason
    data class InvalidArity(
        val methodName: String,
        val expected: String,
        val actual: Int,
    ) : UnsupportedReason

    data class UnsupportedArgument(
        val methodName: String,
        val position: Int,
        val kind: String,
    ) : UnsupportedReason

    data class UnresolvedSymbol(
        val methodName: String,
        val symbol: String,
    ) : UnsupportedReason

    data object UnsupportedOrAmbiguousRuleChain : UnsupportedReason

    /** The `@ArchTest` member itself has a [shape] that ArchUnit runs but ArchUnit Lens does not evaluate. */
    data class UnsupportedDeclaration(val shape: UnsupportedDeclarationShape) : UnsupportedReason
}

/**
 * Shapes of `@ArchTest` declarations that ArchUnit runs but ArchUnit Lens only lists. ArchUnit Lens evaluates only
 * `static final` fields declared as `ArchRule` whose initializer is a rule call chain.
 *
 * The declaration order is the reporting priority: a declaration with several of these shapes is reported with the
 * first one, so the shape that decides what the member is (a method, a rule library, a field of another type) comes
 * before the modifiers, and the modifiers come before the initializer.
 */
enum class UnsupportedDeclarationShape {
    /** `@ArchTest` method, which ArchUnit calls with the imported `JavaClasses`. */
    ARCH_TEST_METHOD,

    /**
     * `@ArchTest ArchTests` field that includes the `@ArchTest` members of another class through `ArchTests.in(X.class)`;
     * those members run with the scope of the including test class and are listed where they are declared.
     */
    RULE_LIBRARY_INCLUSION,

    /** `@ArchTest ArchTests` field whose included class is not a class literal of a resolvable class. */
    UNRESOLVED_RULE_LIBRARY_INCLUSION,

    /** Field whose declared type is neither `ArchRule` nor a subtype of it, or does not resolve. */
    NOT_AN_ARCH_RULE_TYPE,

    /** Field that is not `static`; ArchUnit reads it from a new instance of the declaring class. */
    NOT_STATIC,

    /** Field that is `static` but not `final`. */
    NOT_FINAL,

    /** Field declared as a subtype of `ArchRule`, such as `ClassesShouldConjunction`, `SliceRule`, or `LayeredArchitecture`. */
    ARCH_RULE_SUBTYPE,

    /** Field without an initializer. */
    NO_INITIALIZER,

    /** Initializer wrapped in a cast or a conditional expression. */
    WRAPPED_INITIALIZER,

    /** Initializer that refers to another field or constant, such as a `GeneralCodingRules` constant. */
    REFERENCE_INITIALIZER,

    /** Any other initializer that is not a method call chain, such as an object creation or a lambda. */
    OTHER_INITIALIZER,
}

/**
 * One call from the trailing run of `ArchRule` modifiers. These calls change only the rule text or
 * how ArchUnit treats an empty selection, never which elements violate the rule.
 *
 * A `null` value means the call is present but its argument is not statically known.
 */
sealed interface RuleModifier {
    /** `because(reason)` with the literal or constant-folded [reason]. */
    data class Because(val reason: String?) : RuleModifier

    /** `as(description)` with the literal replacement [description]. */
    data class As(val description: String?) : RuleModifier

    /** `allowEmptyShould(allowed)` with the literal [allowed] flag. */
    data class AllowEmptyShould(val allowed: Boolean?) : RuleModifier
}

/**
 * Normalized rule descriptor for engine metadata.
 *
 * [ruleModifiers] keeps the trailing modifier run in source order; it never affects [supportStatus]
 * beyond requiring a well-formed run.
 */
data class RuleDescriptor(
    val subject: SubjectKind,
    val sourcePointer: SmartPsiElementPointer<out PsiElement>,
    val scope: AnalyzeScope,
    val predicate: PredicateExpr,
    val condition: ConditionExpr,
    val reason: String?,
    val supportStatus: SupportStatus,
    val polarity: RulePolarity = RulePolarity.POSITIVE,
    val ruleModifiers: List<RuleModifier> = emptyList(),
)

/**
 * One discovered ArchUnit rule source with retained normalized metadata.
 *
 * [liveRule] stays null for unsupported shapes so current inspections keep
 * reporting only the rules they can evaluate safely.
 *
 * The rule is identified by its declaration. [executionPaths] lists the test classes that run it, in discovery order;
 * the scope in [descriptor] and [liveRule] is the [AnalyzeScope.union] of their scopes. Without any path the rule keeps
 * the scope of the `@AnalyzeClasses` placed directly on its class, or all packages.
 */
data class DiscoveredArchRule(
    val ruleName: String,
    val descriptor: RuleDescriptor,
    val liveRule: LiveArchRule?,
    val executionPaths: List<ExecutionPath> = emptyList(),
)
