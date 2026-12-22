package io.github.archunitlens.rules

import com.intellij.psi.PsiElement
import com.intellij.psi.SmartPsiElementPointer

/**
 * Top-level ArchUnit DSL subject inferred from the entry points of [ARCHUNIT_ENTRY_POINTS].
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

    /** The layers of a `layeredArchitecture()` or `onionArchitecture()` rule, which has no selector, condition, or polarity. */
    data object Layers : SubjectKind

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

    /**
     * `resideInAPackage(pattern)`, or `resideInAnyPackage(patterns)` when [packageList] is set. [patterns] must be package
     * identifiers that [PackagePattern.of] accepts; they are compiled once here. The two methods select the same classes
     * and differ in ArchUnit's rule description only.
     */
    data class ResideInPackages(
        val patterns: List<String>,
        val packageList: Boolean = patterns.size != 1,
    ) : PredicateExpr {
        internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
    }

    /**
     * `resideOutsideOfPackage(pattern)`, or `resideOutsideOfPackages(patterns)` when [packageList] is set: the package
     * matches none of [patterns], which [PackagePattern.of] accepts.
     */
    data class ResideOutsideOfPackages(
        val patterns: List<String>,
        val packageList: Boolean = patterns.size != 1,
    ) : PredicateExpr {
        internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
    }
    data class HaveSimpleNameEndingWith(val suffix: String) : PredicateExpr
    data class HaveSimpleNameNotEndingWith(val suffix: String) : PredicateExpr

    /** `haveSimpleName(name)`, or `doNotHaveSimpleName(name)` when [expected] is `false`. */
    data class HaveSimpleName(val name: String, val expected: Boolean) : PredicateExpr

    /** `haveSimpleNameStartingWith(prefix)`, or `haveSimpleNameNotStartingWith(prefix)` when [expected] is `false`. */
    data class HaveSimpleNameStartingWith(val prefix: String, val expected: Boolean) : PredicateExpr

    /** `haveSimpleNameContaining(infix)`, or `haveSimpleNameNotContaining(infix)` when [expected] is `false`. */
    data class HaveSimpleNameContaining(val infix: String, val expected: Boolean) : PredicateExpr

    /** `haveFullyQualifiedName(name)`, or `doNotHaveFullyQualifiedName(name)` when [expected] is `false`; [name] is a JVM binary name. */
    data class HaveFullyQualifiedName(val name: String, val expected: Boolean) : PredicateExpr

    /** `haveNameMatching(pattern)`, or `haveNameNotMatching(pattern)` when [expected] is `false`; matched against the JVM binary name. */
    data class HaveNameMatching(val pattern: String, val expected: Boolean) : PredicateExpr {
        internal val compiledPattern = Regex(pattern)
    }

    /** `are<Position>Classes()`, or `areNot<Position>Classes()` when [expected] is `false`. */
    data class HavePosition(val position: ClassPosition, val expected: Boolean) : PredicateExpr

    /** `are<Visibility>()`, or `areNot<Visibility>()` when [expected] is `false`. */
    data class HaveVisibility(val visibility: ClassVisibility, val expected: Boolean) : PredicateExpr

    /** `haveModifier(JavaModifier.X)`, or `doNotHaveModifier(JavaModifier.X)` when [expected] is `false`. */
    data class HaveModifier(val modifier: ClassModifier, val expected: Boolean) : PredicateExpr

    /** `areAnnotations()`, or `areNotAnnotations()` when [expected] is `false`. */
    data class AreAnnotations(val expected: Boolean) : PredicateExpr

    /** `areAssignableFrom(type)`, or `areNotAssignableFrom(type)` when [expected] is `false`; [qualifiedName] is a JVM binary name. */
    data class AreAssignableFrom(val qualifiedName: String, val expected: Boolean) : PredicateExpr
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

    /**
     * `resideInAPackage(pattern)`, or `resideInAnyPackage(patterns)` when [packageList] is set. [patterns] must be package
     * identifiers that [PackagePattern.of] accepts; they are compiled once here.
     */
    data class ResideInPackages(
        val patterns: List<String>,
        val packageList: Boolean = patterns.size != 1,
    ) : ConditionExpr {
        internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
    }

    /**
     * `resideOutsideOfPackage(pattern)`, or `resideOutsideOfPackages(patterns)` when [packageList] is set: the package
     * must match none of [patterns], which [PackagePattern.of] accepts.
     */
    data class ResideOutsideOfPackages(
        val patterns: List<String>,
        val packageList: Boolean = patterns.size != 1,
    ) : ConditionExpr {
        internal val compiledPatterns = patterns.map { PackagePattern.of(it) }
    }
    data class HaveSimpleNameEndingWith(val suffix: String, val required: Boolean) : ConditionExpr

    /** `haveSimpleName(name)`, or `notHaveSimpleName(name)` when [required] is `false`. */
    data class HaveSimpleName(val name: String, val required: Boolean) : ConditionExpr

    /** `haveSimpleNameStartingWith(prefix)`, or `haveSimpleNameNotStartingWith(prefix)` when [required] is `false`. */
    data class HaveSimpleNameStartingWith(val prefix: String, val required: Boolean) : ConditionExpr

    /** `haveSimpleNameContaining(infix)`, or `haveSimpleNameNotContaining(infix)` when [required] is `false`. */
    data class HaveSimpleNameContaining(val infix: String, val required: Boolean) : ConditionExpr

    /** `haveFullyQualifiedName(name)`, or `notHaveFullyQualifiedName(name)` when [required] is `false`; [name] is a JVM binary name. */
    data class HaveFullyQualifiedName(val name: String, val required: Boolean) : ConditionExpr

    /** `haveNameMatching(pattern)`, or `haveNameNotMatching(pattern)` when [required] is `false`; matched against the JVM binary name. */
    data class HaveNameMatching(val pattern: String, val required: Boolean) : ConditionExpr {
        internal val compiledPattern = Regex(pattern)
    }

    /** `be<Position>Classes()`, or `notBe<Position>Classes()` when [required] is `false`. */
    data class HavePosition(val position: ClassPosition, val required: Boolean) : ConditionExpr

    /** `be<Visibility>()`, or `notBe<Visibility>()` when [required] is `false`. */
    data class HaveVisibility(val visibility: ClassVisibility, val required: Boolean) : ConditionExpr
    data class BeInterfaces(val required: Boolean) : ConditionExpr
    data class BeEnums(val required: Boolean) : ConditionExpr
    data class BeRecords(val required: Boolean) : ConditionExpr
    data class HaveModifier(val modifier: ClassModifier, val required: Boolean) : ConditionExpr
    data class BeMetaAnnotatedWith(val qualifiedName: String, val required: Boolean) : ConditionExpr

    /** `beAssignableTo(type)`, or `notBeAssignableTo(type)` when [required] is `false`. */
    data class BeAssignableTo(val qualifiedName: String, val required: Boolean) : ConditionExpr

    /** `beAssignableFrom(type)`, or `notBeAssignableFrom(type)` when [required] is `false`. */
    data class BeAssignableFrom(val qualifiedName: String, val required: Boolean) : ConditionExpr

    /** `implement(type)`, or `notImplement(type)` when [required] is `false`. */
    data class Implement(val qualifiedName: String, val required: Boolean) : ConditionExpr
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

    /**
     * A dependency condition, such as `dependOnClassesThat().resideInAnyPackage(...)`: which of the dependencies of
     * [kind] of a class, by [mode], must have a target class that [target] selects. In a rule that is written with the
     * DSL, [target] is the single class predicate leaf that follows the DSL method, the same leaf a selector after
     * `that()` would be. A predefined rule of [PredefinedRuleCatalog] may join several leaves with [PredicateExpr.Or], for
     * conditions of [DependencyMode.ANY] that `orShould()` joins: a class depends on a class of one of the targets exactly
     * when it depends on a class of their union. The inspection decides this leaf dependency by dependency, so it has no
     * negation as a class fact.
     */
    data class Dependency(
        val kind: DependencyKind,
        val mode: DependencyMode,
        val target: PredicateExpr,
    ) : ConditionExpr {
        /** The DSL method that selects the target classes, such as `dependOnClassesThat`. */
        val dslMethodName: String
            get() = when (kind) {
                DependencyKind.DEPEND_ON -> when (mode) {
                    DependencyMode.ANY -> "dependOnClassesThat"
                    DependencyMode.ONLY -> "onlyDependOnClassesThat"
                }
                DependencyKind.ACCESS -> when (mode) {
                    DependencyMode.ANY -> "accessClassesThat"
                    DependencyMode.ONLY -> "onlyAccessClassesThat"
                }
            }
    }

    data class And(val left: ConditionExpr, val right: ConditionExpr) : ConditionExpr
    data class Or(val left: ConditionExpr, val right: ConditionExpr) : ConditionExpr
}

/**
 * Which relation between a class and other classes a [ConditionExpr.Dependency] leaf reads. Only the relations that the
 * parser accepts today are listed; a new one must be handled wherever a `when` over this type decides a dependency.
 */
enum class DependencyKind {
    /** The dependencies of the class on other classes, as ArchUnit reads them from its class file (`dependOnClassesThat`). */
    DEPEND_ON,

    /**
     * The accesses of the class (`JavaClass.getAccessesFromSelf()`, `accessClassesThat`): field accesses, method and
     * constructor calls, and method and constructor references, each to the class that javac records as the owner of the
     * accessed member, the class itself included. A type that the class only names, such as the type of a field or a
     * supertype, is no access.
     */
    ACCESS,
}

/**
 * How many of the dependencies that a [ConditionExpr.Dependency] leaf reads must have a matching target. A mode decides
 * which single dependency violates a rule, and so in which polarity the rule can be judged dependency by dependency
 * (the polarities of its `DEPENDENCY_CONDITION_LEAVES` row): the opposite polarity asks whether the class has such a
 * dependency at all, which also depends on those that ArchUnit reads and Lens does not.
 */
enum class DependencyMode {
    /** At least one; a `noClasses()` rule is violated by each dependency whose target matches. */
    ANY,

    /**
     * Every one, which a class without dependencies satisfies; a `classes()` rule is violated by each dependency whose
     * target does not match.
     */
    ONLY,
}

/**
 * The condition a class satisfies exactly when it does not satisfy this one: every leaf flips its requirement and
 * `And` and `Or` swap. `null` when a leaf has no negation as a class fact: an unparsed [ConditionExpr.Leaf], or an
 * access or dependency leaf, which is evaluated per access or dependency rather than per class.
 */
internal fun ConditionExpr.negated(): ConditionExpr? = when (this) {
    is ConditionExpr.Leaf,
    is ConditionExpr.AccessField,
    is ConditionExpr.CallMethod,
    is ConditionExpr.CallConstructor,
    is ConditionExpr.Dependency,
    -> null
    is ConditionExpr.BeAnnotatedWith -> copy(required = !required)
    is ConditionExpr.ResideInPackages -> ConditionExpr.ResideOutsideOfPackages(patterns, packageList)
    is ConditionExpr.ResideOutsideOfPackages -> ConditionExpr.ResideInPackages(patterns, packageList)
    is ConditionExpr.HaveSimpleNameEndingWith -> copy(required = !required)
    is ConditionExpr.HaveSimpleName -> copy(required = !required)
    is ConditionExpr.HaveSimpleNameStartingWith -> copy(required = !required)
    is ConditionExpr.HaveSimpleNameContaining -> copy(required = !required)
    is ConditionExpr.HaveFullyQualifiedName -> copy(required = !required)
    is ConditionExpr.HaveNameMatching -> copy(required = !required)
    is ConditionExpr.HavePosition -> copy(required = !required)
    is ConditionExpr.HaveVisibility -> copy(required = !required)
    is ConditionExpr.BeInterfaces -> copy(required = !required)
    is ConditionExpr.BeEnums -> copy(required = !required)
    is ConditionExpr.BeRecords -> copy(required = !required)
    is ConditionExpr.HaveModifier -> copy(required = !required)
    is ConditionExpr.BeMetaAnnotatedWith -> copy(required = !required)
    is ConditionExpr.BeAssignableTo -> copy(required = !required)
    is ConditionExpr.BeAssignableFrom -> copy(required = !required)
    is ConditionExpr.Implement -> copy(required = !required)
    is ConditionExpr.And -> ConditionExpr.Or(left.negated() ?: return null, right.negated() ?: return null)
    is ConditionExpr.Or -> ConditionExpr.And(left.negated() ?: return null, right.negated() ?: return null)
}

/** The leaves of this condition tree, from left to right. */
internal fun ConditionExpr.leaves(): List<ConditionExpr> = when (this) {
    is ConditionExpr.And -> left.leaves() + right.leaves()
    is ConditionExpr.Or -> left.leaves() + right.leaves()
    else -> listOf(this)
}

/** Whether this is an `accessField`, `callMethod`, or `callConstructor` leaf, which is decided access by access. */
internal val ConditionExpr.isCodeAccessLeaf: Boolean
    get() = this is ConditionExpr.AccessField || this is ConditionExpr.CallMethod || this is ConditionExpr.CallConstructor

/**
 * Statically evaluable selector facts of a member rule: facts of the declaration of the member itself, and the class
 * predicates of its declaring class. A flag named `required` is `false` for the negated DSL method, such as
 * `areNotPublic()` or `doNotHaveName(...)`. Type names are JVM binary names; a raw type is the erasure of the declared
 * type, as ArchUnit reads it from the class file.
 */
sealed interface MemberPredicateExpr {
    data object All : MemberPredicateExpr
    data class IsAnnotatedWith(
        val qualifiedName: String,
        val metaAnnotated: Boolean,
        val required: Boolean = true,
    ) : MemberPredicateExpr

    data class DeclaredInClasses(val predicate: PredicateExpr) : MemberPredicateExpr

    /** `areDeclaredIn(...)`: the declaring class of the member is [qualifiedName]. */
    data class DeclaredIn(val qualifiedName: String, val required: Boolean) : MemberPredicateExpr

    /**
     * `arePublic()`, `areStatic()`, `areNotFinal()`, and the like: [modifier] is a Java keyword or `package-private`, the
     * absence of `public`, `protected`, and `private`.
     */
    data class HaveModifier(val modifier: String, val required: Boolean) : MemberPredicateExpr {
        /** The DSL method, such as `arePackagePrivate` or `areNotStatic`. */
        val dslMethodName: String
            get() = (if (required) "are" else "areNot") + modifier.split('-').joinToString("") { it.replaceFirstChar(Char::uppercase) }
    }

    /** `haveName(...)`: the name ArchUnit reads, which is `<init>` for every constructor. */
    data class HaveName(val name: String, val required: Boolean) : MemberPredicateExpr

    data class HaveNameMatching(val pattern: String, val required: Boolean) : MemberPredicateExpr {
        internal val compiledPattern = Regex(pattern)
    }

    data class HaveNameStartingWith(val prefix: String, val required: Boolean) : MemberPredicateExpr

    data class HaveNameContaining(val infix: String, val required: Boolean) : MemberPredicateExpr

    data class HaveNameEndingWith(val suffix: String, val required: Boolean) : MemberPredicateExpr

    /** `haveRawReturnType(...)` of a method or constructor; the raw return type of a constructor is `void`. */
    data class HaveRawReturnType(val qualifiedName: String, val required: Boolean) : MemberPredicateExpr

    /**
     * `haveRawParameterTypes(...)` of a method or constructor, as the JVM descriptor lists them; [qualifiedNames] are
     * primitive keywords, binary names, or an element name followed by `[]` per array dimension.
     */
    data class HaveRawParameterTypes(val qualifiedNames: List<String>, val required: Boolean) : MemberPredicateExpr

    /** `haveRawType(...)` of a field. */
    data class HaveRawType(val qualifiedName: String, val required: Boolean) : MemberPredicateExpr
    data class And(val left: MemberPredicateExpr, val right: MemberPredicateExpr) : MemberPredicateExpr
    data class Or(val left: MemberPredicateExpr, val right: MemberPredicateExpr) : MemberPredicateExpr
}

/**
 * Statically evaluable declaration conditions of a member rule. [MemberPredicateExpr] reads the same declaration facts.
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

    data class HaveModifier(val modifier: String, val required: Boolean) : MemberConditionExpr {
        /** The DSL method, such as `bePackagePrivate` or `notBeFinal`; [modifier] is a Java keyword or `package-private`. */
        val dslMethodName: String
            get() = (if (required) "be" else "notBe") + modifier.split('-').joinToString("") { it.replaceFirstChar(Char::uppercase) }
    }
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

/** The leaves of this condition tree, from left to right. */
internal fun MemberConditionExpr.leaves(): List<MemberConditionExpr> = when (this) {
    is MemberConditionExpr.And -> left.leaves() + right.leaves()
    is MemberConditionExpr.Or -> left.leaves() + right.leaves()
    else -> listOf(this)
}

/**
 * The members that a member rule selects from, in rules of either [RulePolarity]; their declarations are evaluated
 * without visiting method bodies.
 */
sealed interface MemberSubjectKind {
    /** `members()`: the fields, methods, and constructors of a class; ArchUnit counts no static initializer as a member. */
    data object Members : MemberSubjectKind
    data object Fields : MemberSubjectKind

    /** `codeUnits()`: the methods, the constructors, and the static initializer of a class. */
    data object CodeUnits : MemberSubjectKind
    data object Methods : MemberSubjectKind
    data object Constructors : MemberSubjectKind
}

/**
 * Where a class is declared, as ArchUnit 1.4.1 derives it from the class file: a nested class has an enclosing class
 * (a member, local, or anonymous class), a member class has an `InnerClasses` entry naming its outer class, and an inner
 * class is a nested class without the `STATIC` modifier. [dslName] is the part of the DSL method name, as in
 * `areMemberClasses()`.
 */
enum class ClassPosition(val dslName: String) {
    TOP_LEVEL("TopLevel"),
    NESTED("Nested"),
    MEMBER("Member"),
    INNER("Inner"),
    ANONYMOUS("Anonymous"),
    LOCAL("Local"),
}

/**
 * The ArchUnit `JavaModifier` constants that ArchUnit 1.4.1 reads for a class (`JavaModifier.getModifiersForClass`).
 * The other constants apply to fields or methods only and are not supported as class arguments. Lens derives these
 * class-level facts from Java PSI without loading bytecode-only metadata or interpreting user code.
 */
enum class ClassModifier {
    PUBLIC,
    PROTECTED,
    PRIVATE,
    STATIC,
    FINAL,
    ABSTRACT,
    SYNTHETIC,
}

/** ArchUnit's class visibility: package-private means none of `PUBLIC`, `PROTECTED`, and `PRIVATE`. */
enum class ClassVisibility(val dslName: String) {
    PUBLIC("Public"),
    PROTECTED("Protected"),
    PACKAGE_PRIVATE("PackagePrivate"),
    PRIVATE("Private"),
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
 * ArchUnit's `Priority` of a rule, which a `priority(...)` call before the entry point sets and ArchUnit writes into
 * the report of a failed rule. It never changes which elements violate the rule; a rule without the call has [MEDIUM].
 */
enum class RulePriority {
    HIGH,
    MEDIUM,
    LOW,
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
 *
 * The parser records the call that blocks evaluation where it fails: an argument that it cannot read as
 * [InvalidArity], [UnsupportedArgument], or [UnresolvedSymbol], the entry point as [UnsupportedEntryPoint], and any
 * other call as [UnsupportedCall]. [UnsupportedOrAmbiguousRuleChain] is left for a chain in which no call can be named.
 *
 * The `callIndex` of an argument reason is the index of its call as [UnsupportedCall.callIndex] counts it, or `null` when
 * the parser names the call by its method only. The reasons of `LayerRuleParser` always have it, because the chain of a
 * layer rule repeats the same methods; the reasons that every rule shares, such as the arity of a rule modifier or an
 * unknown import scope, have none in a layer rule either.
 */
sealed interface UnsupportedReason {
    data object HelperBackedCustomCondition : UnsupportedReason

    /**
     * The first call [entryPoint] is not an ArchUnit entry point, such as a project method that has the name of one; after
     * a `priority(...)` prefix, [entryPoint] is the call that follows it.
     */
    data class UnsupportedEntryPoint(val entryPoint: String) : UnsupportedReason
    data class InvalidArity(
        val methodName: String,
        val expected: String,
        val actual: Int,
        val callIndex: Int? = null,
    ) : UnsupportedReason

    data class UnsupportedArgument(
        val methodName: String,
        val position: Int,
        val kind: String,
        val callIndex: Int? = null,
    ) : UnsupportedReason

    data class UnresolvedSymbol(
        val methodName: String,
        val symbol: String,
        val callIndex: Int? = null,
    ) : UnsupportedReason

    /**
     * The call [methodName] at [callIndex] of the rule chain, counted from the entry point at 0, keeps the rule
     * metadata-only for [kind]. The trailing rule modifiers count, so the index is that of the call in the source.
     */
    data class UnsupportedCall(
        val methodName: String,
        val callIndex: Int,
        val kind: UnsupportedCallKind,
    ) : UnsupportedReason

    data object UnsupportedOrAmbiguousRuleChain : UnsupportedReason

    /**
     * The dependency, access, or layer rule is readable, but the test classes that run it, or for one checked file those that
     * import it, all use an ArchUnit older than [VersionBehaviorTable.ArchUnitBehavior.DEPENDENCIES_AS_EVALUATED];
     * [archUnit] is the newest of these releases.
     */
    data class DependenciesOfOlderArchUnit(val archUnit: ArchUnitVersion) : UnsupportedReason

    /** The `@ArchTest` member itself has a [shape] that ArchUnit runs but ArchUnit Lens does not evaluate. */
    data class UnsupportedDeclaration(val shape: UnsupportedDeclarationShape) : UnsupportedReason

    /**
     * The initializer refers to [constant] (`pkg.Class.FIELD`), a predefined rule of ArchUnit that [PredefinedRuleCatalog]
     * does not evaluate: [unknownDefinitionIn] is the ArchUnit release it resolves into, whose verdicts of it the table
     * does not know, or [gap] is what the rule model lacks for its definition. Both are `null` for a constant that is not in
     * the table.
     */
    data class PredefinedRule(
        val constant: String,
        val unknownDefinitionIn: ArchUnitVersion? = null,
        val gap: PredefinedRuleGap? = null,
    ) : UnsupportedReason
}

/**
 * What a predefined rule of ArchUnit reads that the rule model cannot express, so that [PredefinedRuleCatalog] lists the
 * rule as not evaluated instead of evaluating an approximation of it.
 */
enum class PredefinedRuleGap {
    /** The called method is selected by a supertype of the class that it is called on, not by that class. */
    SUPERTYPE_OF_CALLED_CLASS,

    /** Whether a constructor call is allowed depends on the supertypes of the class that calls it. */
    SUPERTYPE_OF_CALLING_CLASS,

    /** A field write is selected by the type of the field. */
    TYPE_OF_WRITTEN_FIELD,

    /** An access is selected by the annotations of the accessed member. */
    ANNOTATION_OF_ACCESSED_MEMBER,

    /** The forbidden targets depend on the package of the class that depends on them. */
    PACKAGE_OF_DEPENDENT_CLASS,

    /** The rule is about the `AssertionError` that javac creates for an `assert` statement without a message (#139). */
    GENERATED_ASSERTION_ERROR,
}

/**
 * Why a call keeps a rule metadata-only, for [UnsupportedReason.UnsupportedCall]. The parser takes the kind from the
 * rows of the DSL specification tables in `DslSpec.kt` and the chain grammar at the position of the call.
 */
enum class UnsupportedCallKind {
    /** The method does not resolve to a method of ArchUnit, and no position of the parser takes its name. */
    UNKNOWN_METHOD,

    /** An ArchUnit method that ArchUnit Lens evaluates at no position. */
    UNSUPPORTED_METHOD,

    /** A method that ArchUnit Lens evaluates at another position of a rule chain or in another rule shape, not at this one. */
    UNSUPPORTED_AT_POSITION,

    /** A method that ArchUnit Lens evaluates at this position only for other member subjects, such as `beStatic()` after `constructors().should()`. */
    UNSUPPORTED_FOR_SUBJECT,

    /**
     * A method that ArchUnit Lens evaluates at this position only in rules of the other polarity, such as `callMethod(...)`
     * after `classes().should()`. Only a class rule has such a position.
     */
    UNSUPPORTED_POLARITY,

    /** A connective or a second part that joins the rule in a way ArchUnit Lens does not evaluate, such as `orShould()` after a dependency condition. */
    UNSUPPORTED_COMBINATION,

    /** A rule modifier (`because`, `as`, `allowEmptyShould`) that another call follows; ArchUnit Lens reads it only at the end of the chain. */
    MISPLACED_RULE_MODIFIER,

    /** The chain ends after this call, before the predicate or condition that the call begins. */
    INCOMPLETE_CHAIN,
}

/**
 * Shapes of `@ArchTest` declarations that ArchUnit runs but ArchUnit Lens only lists. ArchUnit Lens evaluates only
 * `static final` fields declared as `ArchRule` whose initializer is a rule call chain or a predefined rule of ArchUnit. A
 * `LayeredArchitecture` or `OnionArchitecture` field counts as one when its chain begins with the entry point of that type
 * and no other code can change the rule through the field ([SHARED_ARCHITECTURE]).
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

    /**
     * Field declared as a subtype of `ArchRule`, such as `ClassesShouldConjunction` or `SliceRule`, or as a rule type of
     * `Architectures` ([ArchitectureEntryPoint.ruleType]) that is not the type of its initializer.
     */
    ARCH_RULE_SUBTYPE,

    /**
     * Field declared as the rule type of `Architectures` that its initializer has, which is not `private`, which other code of
     * its file uses, or which has an annotation that may generate such code, such as Lombok's `@Getter`. The calls of that
     * type, such as `ignoreDependency(...)` and `layer(...)`, change the rule of the field, also when another field makes them,
     * so the initializer does not tell the rule that ArchUnit evaluates.
     */
    SHARED_ARCHITECTURE,

    /** Field without an initializer. */
    NO_INITIALIZER,

    /** Initializer wrapped in a cast or a conditional expression. */
    WRAPPED_INITIALIZER,

    /**
     * Initializer that refers to another field or constant. A predefined rule of ArchUnit, such as a `GeneralCodingRules`
     * constant, is read through [PredefinedRuleCatalog] instead.
     */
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
 * beyond requiring a well-formed run. [priority] is the priority of the rule: [RulePriority.MEDIUM] unless a
 * `priority(...)` call before the entry point names another constant, and `null` when the argument of that call is no
 * `Priority` constant; it never affects [supportStatus]. [layerRule] is the content of a `layeredArchitecture()` or
 * `onionArchitecture()` rule whose every call is read, whatever keeps it from being evaluated; [predicate], [condition], and
 * [polarity] say nothing about a rule of [SubjectKind.Layers]. [predefinedRule] is the predefined rule of ArchUnit
 * (`pkg.Class.FIELD`) that the initializer refers to, whether [PredefinedRuleCatalog] evaluates it or not: for an evaluated
 * one, [predicate] and [condition] are those of the rule it stands for.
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
    val priority: RulePriority? = RulePriority.MEDIUM,
    val layerRule: LayerRule? = null,
    val predefinedRule: String? = null,
)

/**
 * One discovered ArchUnit rule source with retained normalized metadata.
 *
 * [liveRule] is the rule the inspection evaluates. It stays null for unsupported shapes and for rules with an
 * unconfirmed execution path, so current inspections keep reporting only the rules they can evaluate safely.
 *
 * [id] identifies the rule by its declaration. [executionPaths] lists the test classes that run it, in discovery order;
 * the scope in [descriptor] and [liveRule] is the [AnalyzeScope.union] of their scopes. [executionPathUnconfirmed] is
 * set when no test class that the plugin can see runs the rule: ArchUnit runs an `@ArchTest` member only from a class
 * that has `@AnalyzeClasses` and declares, inherits, or includes it. Such a rule is not evaluated, and its
 * [descriptor] keeps the scope its own class declares for display only.
 */
data class DiscoveredArchRule(
    val id: RuleId,
    val descriptor: RuleDescriptor,
    val liveRule: LiveArchRule?,
    val executionPaths: List<ExecutionPath> = emptyList(),
    val executionPathUnconfirmed: Boolean = false,
) {
    /** Name of the field or method the rule is declared in. */
    val ruleName: String
        get() = id.name
}
