package io.github.archunitlens.rules

/**
 * What the parser checks of the arguments of a DSL method before it reads the structure of the chain. The check runs
 * by method name over the whole chain, so every row of one name, at any position, must have the same check.
 */
internal enum class DslArgumentCheck {
    /** No argument. */
    NONE,

    /** Exactly one String. */
    TEXT,

    /** Exactly one String; ArchUnit compiles it as a regular expression when the rule is created. */
    REGEX,

    /** Exactly one String or class literal that names a type; a class literal must resolve. */
    TYPE_NAME,

    /** Exactly one String package identifier. */
    PACKAGE_IDENTIFIER,

    /** One or more String package identifiers; in a class rule also one same-class constant `String[]`. */
    PACKAGE_IDENTIFIERS,

    /** One `JavaModifier` constant, which only the static fact resolver of a class rule reads. */
    JAVA_MODIFIER,

    /** A class literal owner that is a class, then a String field name. */
    OWNER_AND_NAME,

    /** A class literal owner that is a class, a String method name, then class literal parameter types. */
    METHOD_TARGET,

    /** A class literal owner that is a class, then class literal parameter types. */
    CONSTRUCTOR_TARGET,

    /** One class literal per parameter that resolves, of a class, a primitive type, or an array type. */
    PARAMETER_TYPES,
}

/** How the argument of a [DslArguments.TypeName] becomes the qualified name that the IR node stores. */
internal enum class TypeLookup {
    /** A String as written when it contains a dot, or the binary name of a resolved class literal; nothing is looked up. */
    QUALIFIED_NAME,

    /** The binary name of a class that is found on the class path of the rule. */
    RESOLVED_CLASS,

    /** As [RESOLVED_CLASS], and a class literal must name an interface, since ArchUnit's `implement(Class)` rejects any other. */
    RESOLVED_INTERFACE,
}

/** The owner, name, and parameter types of a code access target; a constructor is named `<init>`. */
internal data class CodeAccessTarget(
    val owner: String,
    val name: String,
    val parameterTypes: List<String>,
)

/**
 * What a [DslArgumentReader] read from the arguments of one call: the [Value], or the [Rejected] reason that keeps the
 * rule metadata-only and names the call, the argument, and why it is not read.
 */
internal sealed interface DslRead<out V> {
    data class Value<out V>(val value: V) : DslRead<V>

    data class Rejected(val reason: UnsupportedReason) : DslRead<Nothing>
}

internal inline fun <V, R> DslRead<V>.map(transform: (V) -> R): DslRead<R> = when (this) {
    is DslRead.Value -> DslRead.Value(transform(value))
    is DslRead.Rejected -> this
}

/**
 * Reads the arguments of one call as a [DslArguments] kind describes them. Each function returns the reason as
 * [DslRead.Rejected] when the value is not statically known or not supported at that position, which keeps the rule
 * metadata-only; the reader is the single place where an argument of a row fails.
 */
internal interface DslArgumentReader {
    fun text(): DslRead<String>

    fun regex(): DslRead<String>

    fun typeName(lookup: TypeLookup): DslRead<String>

    fun packageIdentifiers(single: Boolean): DslRead<List<String>>

    fun javaModifier(): DslRead<ClassModifier>

    fun ownerAndName(): DslRead<CodeAccessTarget>

    fun methodTarget(): DslRead<CodeAccessTarget>

    fun constructorTarget(): DslRead<CodeAccessTarget>

    fun parameterTypes(): DslRead<List<String>>
}

/**
 * The arguments of a DSL method: the [check] that validates them by name, and how a [DslArgumentReader] reads them
 * into the value [V] that a row converts into its IR node.
 */
internal sealed class DslArguments<V : Any>(val check: DslArgumentCheck) {
    abstract fun read(reader: DslArgumentReader): DslRead<V>

    data object None : DslArguments<Unit>(DslArgumentCheck.NONE) {
        override fun read(reader: DslArgumentReader) = DslRead.Value(Unit)
    }

    data object Text : DslArguments<String>(DslArgumentCheck.TEXT) {
        override fun read(reader: DslArgumentReader) = reader.text()
    }

    data object RegularExpression : DslArguments<String>(DslArgumentCheck.REGEX) {
        override fun read(reader: DslArgumentReader) = reader.regex()
    }

    /** A type argument; the [lookup] may differ between positions of one name, the check does not. */
    data class TypeName(val lookup: TypeLookup) : DslArguments<String>(DslArgumentCheck.TYPE_NAME) {
        override fun read(reader: DslArgumentReader) = reader.typeName(lookup)
    }

    /** [single] takes exactly one package identifier, otherwise one or more. */
    data class PackageIdentifiers(
        val single: Boolean,
    ) : DslArguments<List<String>>(if (single) DslArgumentCheck.PACKAGE_IDENTIFIER else DslArgumentCheck.PACKAGE_IDENTIFIERS) {
        override fun read(reader: DslArgumentReader) = reader.packageIdentifiers(single)
    }

    data object JavaModifier : DslArguments<ClassModifier>(DslArgumentCheck.JAVA_MODIFIER) {
        override fun read(reader: DslArgumentReader) = reader.javaModifier()
    }

    data object OwnerAndName : DslArguments<CodeAccessTarget>(DslArgumentCheck.OWNER_AND_NAME) {
        override fun read(reader: DslArgumentReader) = reader.ownerAndName()
    }

    data object MethodTarget : DslArguments<CodeAccessTarget>(DslArgumentCheck.METHOD_TARGET) {
        override fun read(reader: DslArgumentReader) = reader.methodTarget()
    }

    data object ConstructorTarget : DslArguments<CodeAccessTarget>(DslArgumentCheck.CONSTRUCTOR_TARGET) {
        override fun read(reader: DslArgumentReader) = reader.constructorTarget()
    }

    /** Class literal parameter types, as their JVM binary names: `int`, `pkg.Outer$Nested`, `java.lang.String[]`. */
    data object ParameterTypes : DslArguments<List<String>>(DslArgumentCheck.PARAMETER_TYPES) {
        override fun read(reader: DslArgumentReader) = reader.parameterTypes()
    }
}

/**
 * One row of a DSL specification table: the ArchUnit DSL method [name] as the parser accepts it at one position of a
 * rule chain, the [arguments] it takes, the rule [polarities] in which it is accepted, and the IR node [T] it becomes.
 *
 * A row of a member position has the subject column instead of the polarity column: the member [subjects] whose rules
 * take the method there, in either polarity. [subjectNodes] builds the node of a subject that has its own, such as
 * `bePrivate` of a constructor. The subject column is empty at a class position, whose subject is always classes.
 */
internal class DslLeaf<V : Any, out T>(
    val name: String,
    val arguments: DslArguments<V>,
    val polarities: Set<RulePolarity>,
    val subjects: Set<MemberSubjectKind> = emptySet(),
    private val subjectNodes: Map<MemberSubjectKind, (V) -> T> = emptyMap(),
    private val build: (V) -> T,
) {
    init {
        require(subjects.containsAll(subjectNodes.keys)) { "$name has a node for a subject it does not list" }
        require(subjects.isEmpty() || polarities == ANY_POLARITY) { "$name is a member row that does not take rules of either polarity" }
    }

    /** The IR node of a call of this method at a class position, or why [reader] cannot read its arguments. */
    fun convert(reader: DslArgumentReader): DslRead<T> = arguments.read(reader).map(build)

    /**
     * The IR node of a call of this method in a member rule of [subject], one of [subjects], or why [reader] cannot read
     * its arguments.
     */
    fun convert(
        subject: MemberSubjectKind,
        reader: DslArgumentReader,
    ): DslRead<T> = arguments.read(reader).map(subjectNodes[subject] ?: build)
}

/**
 * Collects the rows of one table; a row takes the [polarities] and, at a member position, the [subjects] of the table
 * unless it names its own.
 */
internal class DslTable<T>(
    private val polarities: Set<RulePolarity>,
    private val subjects: Set<MemberSubjectKind>,
) {
    val rows = mutableListOf<DslLeaf<*, T>>()

    fun <V : Any> leaf(
        name: String,
        arguments: DslArguments<V>,
        polarities: Set<RulePolarity> = this.polarities,
        subjects: Set<MemberSubjectKind> = this.subjects,
        subjectNodes: Map<MemberSubjectKind, (V) -> T> = emptyMap(),
        build: (V) -> T,
    ) {
        rows += DslLeaf(name, arguments, polarities, subjects, subjectNodes, build)
    }

    fun flag(
        name: String,
        node: T,
        polarities: Set<RulePolarity> = this.polarities,
        subjects: Set<MemberSubjectKind> = this.subjects,
        subjectNodes: Map<MemberSubjectKind, T> = emptyMap(),
    ) = leaf(name, DslArguments.None, polarities, subjects, subjectNodes.mapValues { (_, node) -> { _: Unit -> node } }) { node }
}

/** The table of a class position, whose rows take [polarities] unless they name their own. */
private fun <T> dslTable(
    polarities: Set<RulePolarity>,
    rows: DslTable<T>.() -> Unit,
): List<DslLeaf<*, T>> = DslTable<T>(polarities, emptySet()).apply(rows).rows.toList()

/** The table of a member position, whose rows take rules of every member subject unless they name their own subjects. */
private fun <T> memberDslTable(rows: DslTable<T>.() -> Unit): List<DslLeaf<*, T>> = DslTable<T>(ANY_POLARITY, ALL_MEMBERS).apply(rows).rows.toList()

private val ANY_POLARITY = RulePolarity.entries.toSet()
private val POSITIVE_ONLY = setOf(RulePolarity.POSITIVE)
private val NEGATIVE_ONLY = setOf(RulePolarity.NEGATIVE)

/** Every [MemberSubjectKind], in declaration order: the subjects a member row may list. */
internal val MEMBER_SUBJECTS: List<MemberSubjectKind> = listOf(
    MemberSubjectKind.Members,
    MemberSubjectKind.Fields,
    MemberSubjectKind.CodeUnits,
    MemberSubjectKind.Methods,
    MemberSubjectKind.Constructors,
)

// ArchUnit declares a method on the type that every subject listed here continues with: `MembersThat` for all of them,
// `CodeUnitsThat` for the code units, and `FieldsThat` and `MethodsThat` apart for fields and methods, so that a
// `members()` or `codeUnits()` rule has no `areStatic()`. The conditions after `should()` are divided in the same way.
private val ALL_MEMBERS = MEMBER_SUBJECTS.toSet()
private val CODE_UNITS = setOf(MemberSubjectKind.CodeUnits, MemberSubjectKind.Methods, MemberSubjectKind.Constructors)
private val FIELDS_AND_METHODS = setOf(MemberSubjectKind.Fields, MemberSubjectKind.Methods)
private val FIELDS = setOf(MemberSubjectKind.Fields)

internal fun classPositionPredicateName(
    position: ClassPosition,
    expected: Boolean,
): String = "${if (expected) "are" else "areNot"}${position.dslName}Classes"

internal fun classPositionConditionName(
    position: ClassPosition,
    required: Boolean,
): String = "${if (required) "be" else "notBe"}${position.dslName}Classes"

internal fun classVisibilityPredicateName(
    visibility: ClassVisibility,
    expected: Boolean,
): String = "${if (expected) "are" else "areNot"}${visibility.dslName}"

internal fun classVisibilityConditionName(
    visibility: ClassVisibility,
    required: Boolean,
): String = "${if (required) "be" else "notBe"}${visibility.dslName}"

private val QUALIFIED_NAME = DslArguments.TypeName(TypeLookup.QUALIFIED_NAME)
private val RESOLVED_CLASS = DslArguments.TypeName(TypeLookup.RESOLVED_CLASS)
private val RESOLVED_INTERFACE = DslArguments.TypeName(TypeLookup.RESOLVED_INTERFACE)
private val PACKAGE = DslArguments.PackageIdentifiers(single = true)
private val PACKAGES = DslArguments.PackageIdentifiers(single = false)

/**
 * Class predicates after `classes().that()` and `noClasses().that()`, one row per DSL method. A selector serves rules
 * of either polarity.
 */
internal val CLASS_PREDICATE_LEAVES: List<DslLeaf<*, PredicateExpr>> = dslTable(ANY_POLARITY) {
    leaf("areAnnotatedWith", QUALIFIED_NAME) { PredicateExpr.AreAnnotatedWith(it) }
    leaf("areNotAnnotatedWith", QUALIFIED_NAME) { PredicateExpr.AreNotAnnotatedWith(it) }
    leaf("areMetaAnnotatedWith", RESOLVED_CLASS) { PredicateExpr.AreMetaAnnotatedWith(it, expected = true) }
    leaf("areNotMetaAnnotatedWith", RESOLVED_CLASS) { PredicateExpr.AreMetaAnnotatedWith(it, expected = false) }
    leaf("resideInAPackage", PACKAGE) { PredicateExpr.ResideInPackages(it, packageList = false) }
    leaf("resideInAnyPackage", PACKAGES) { PredicateExpr.ResideInPackages(it, packageList = true) }
    leaf("resideOutsideOfPackage", PACKAGE) { PredicateExpr.ResideOutsideOfPackages(it, packageList = false) }
    leaf("resideOutsideOfPackages", PACKAGES) { PredicateExpr.ResideOutsideOfPackages(it, packageList = true) }
    leaf("haveSimpleNameEndingWith", DslArguments.Text) { PredicateExpr.HaveSimpleNameEndingWith(it) }
    leaf("haveSimpleNameNotEndingWith", DslArguments.Text) { PredicateExpr.HaveSimpleNameNotEndingWith(it) }
    leaf("haveSimpleName", DslArguments.Text) { PredicateExpr.HaveSimpleName(it, expected = true) }
    leaf("doNotHaveSimpleName", DslArguments.Text) { PredicateExpr.HaveSimpleName(it, expected = false) }
    leaf("haveSimpleNameStartingWith", DslArguments.Text) { PredicateExpr.HaveSimpleNameStartingWith(it, expected = true) }
    leaf("haveSimpleNameNotStartingWith", DslArguments.Text) { PredicateExpr.HaveSimpleNameStartingWith(it, expected = false) }
    leaf("haveSimpleNameContaining", DslArguments.Text) { PredicateExpr.HaveSimpleNameContaining(it, expected = true) }
    leaf("haveSimpleNameNotContaining", DslArguments.Text) { PredicateExpr.HaveSimpleNameContaining(it, expected = false) }
    leaf("haveFullyQualifiedName", DslArguments.Text) { PredicateExpr.HaveFullyQualifiedName(it, expected = true) }
    leaf("doNotHaveFullyQualifiedName", DslArguments.Text) { PredicateExpr.HaveFullyQualifiedName(it, expected = false) }
    leaf("haveNameMatching", DslArguments.RegularExpression) { PredicateExpr.HaveNameMatching(it, expected = true) }
    leaf("haveNameNotMatching", DslArguments.RegularExpression) { PredicateExpr.HaveNameMatching(it, expected = false) }
    ClassPosition.entries.forEach { position ->
        flag(classPositionPredicateName(position, expected = true), PredicateExpr.HavePosition(position, expected = true))
        flag(classPositionPredicateName(position, expected = false), PredicateExpr.HavePosition(position, expected = false))
    }
    ClassVisibility.entries.forEach { visibility ->
        flag(classVisibilityPredicateName(visibility, expected = true), PredicateExpr.HaveVisibility(visibility, expected = true))
        flag(classVisibilityPredicateName(visibility, expected = false), PredicateExpr.HaveVisibility(visibility, expected = false))
    }
    leaf("haveModifier", DslArguments.JavaModifier) { PredicateExpr.HaveModifier(it, expected = true) }
    leaf("doNotHaveModifier", DslArguments.JavaModifier) { PredicateExpr.HaveModifier(it, expected = false) }
    flag("areAnnotations", PredicateExpr.AreAnnotations(expected = true))
    flag("areNotAnnotations", PredicateExpr.AreAnnotations(expected = false))
    leaf("areAssignableTo", RESOLVED_CLASS) { PredicateExpr.AreAssignableTo(it, expected = true) }
    leaf("areNotAssignableTo", RESOLVED_CLASS) { PredicateExpr.AreAssignableTo(it, expected = false) }
    leaf("areAssignableFrom", RESOLVED_CLASS) { PredicateExpr.AreAssignableFrom(it, expected = true) }
    leaf("areNotAssignableFrom", RESOLVED_CLASS) { PredicateExpr.AreAssignableFrom(it, expected = false) }
    leaf("implement", RESOLVED_INTERFACE) { PredicateExpr.Implement(it, expected = true) }
    leaf("doNotImplement", RESOLVED_INTERFACE) { PredicateExpr.Implement(it, expected = false) }
    flag("areInterfaces", PredicateExpr.AreInterfaces(expected = true))
    flag("areNotInterfaces", PredicateExpr.AreInterfaces(expected = false))
    flag("areEnums", PredicateExpr.AreEnums(expected = true))
    flag("areNotEnums", PredicateExpr.AreEnums(expected = false))
    flag("areRecords", PredicateExpr.AreRecords(expected = true))
    flag("areNotRecords", PredicateExpr.AreRecords(expected = false))
}

/**
 * Class conditions after `should()` that the class convention path evaluates, one row per DSL method. Rules of both
 * polarities take them, joined by `andShould()` and `orShould()`: each reads the declaration of the class alone, so its
 * negation is decided wherever it is.
 */
internal val CLASS_CONDITION_LEAVES: List<DslLeaf<*, ConditionExpr>> = dslTable(ANY_POLARITY) {
    leaf("beAnnotatedWith", QUALIFIED_NAME) { ConditionExpr.BeAnnotatedWith(it, required = true) }
    leaf("notBeAnnotatedWith", QUALIFIED_NAME) { ConditionExpr.BeAnnotatedWith(it, required = false) }
    leaf("beMetaAnnotatedWith", RESOLVED_CLASS) { ConditionExpr.BeMetaAnnotatedWith(it, required = true) }
    leaf("notBeMetaAnnotatedWith", RESOLVED_CLASS) { ConditionExpr.BeMetaAnnotatedWith(it, required = false) }
    leaf("resideInAPackage", PACKAGE) { ConditionExpr.ResideInPackages(it, packageList = false) }
    leaf("resideInAnyPackage", PACKAGES) { ConditionExpr.ResideInPackages(it, packageList = true) }
    leaf("resideOutsideOfPackage", PACKAGE) { ConditionExpr.ResideOutsideOfPackages(it, packageList = false) }
    leaf("resideOutsideOfPackages", PACKAGES) { ConditionExpr.ResideOutsideOfPackages(it, packageList = true) }
    leaf("haveSimpleNameEndingWith", DslArguments.Text) { ConditionExpr.HaveSimpleNameEndingWith(it, required = true) }
    leaf("haveSimpleNameNotEndingWith", DslArguments.Text) { ConditionExpr.HaveSimpleNameEndingWith(it, required = false) }
    leaf("haveSimpleName", DslArguments.Text) { ConditionExpr.HaveSimpleName(it, required = true) }
    leaf("notHaveSimpleName", DslArguments.Text) { ConditionExpr.HaveSimpleName(it, required = false) }
    leaf("haveSimpleNameStartingWith", DslArguments.Text) { ConditionExpr.HaveSimpleNameStartingWith(it, required = true) }
    leaf("haveSimpleNameNotStartingWith", DslArguments.Text) { ConditionExpr.HaveSimpleNameStartingWith(it, required = false) }
    leaf("haveSimpleNameContaining", DslArguments.Text) { ConditionExpr.HaveSimpleNameContaining(it, required = true) }
    leaf("haveSimpleNameNotContaining", DslArguments.Text) { ConditionExpr.HaveSimpleNameContaining(it, required = false) }
    leaf("haveFullyQualifiedName", DslArguments.Text) { ConditionExpr.HaveFullyQualifiedName(it, required = true) }
    leaf("notHaveFullyQualifiedName", DslArguments.Text) { ConditionExpr.HaveFullyQualifiedName(it, required = false) }
    leaf("haveNameMatching", DslArguments.RegularExpression) { ConditionExpr.HaveNameMatching(it, required = true) }
    leaf("haveNameNotMatching", DslArguments.RegularExpression) { ConditionExpr.HaveNameMatching(it, required = false) }
    flag("beInterfaces", ConditionExpr.BeInterfaces(required = true))
    flag("notBeInterfaces", ConditionExpr.BeInterfaces(required = false))
    flag("beEnums", ConditionExpr.BeEnums(required = true))
    flag("notBeEnums", ConditionExpr.BeEnums(required = false))
    ClassPosition.entries.forEach { position ->
        flag(classPositionConditionName(position, required = true), ConditionExpr.HavePosition(position, required = true))
        flag(classPositionConditionName(position, required = false), ConditionExpr.HavePosition(position, required = false))
    }
    ClassVisibility.entries.forEach { visibility ->
        flag(classVisibilityConditionName(visibility, required = true), ConditionExpr.HaveVisibility(visibility, required = true))
        flag(classVisibilityConditionName(visibility, required = false), ConditionExpr.HaveVisibility(visibility, required = false))
    }
    flag("beRecords", ConditionExpr.BeRecords(required = true))
    flag("notBeRecords", ConditionExpr.BeRecords(required = false))
    leaf("haveModifier", DslArguments.JavaModifier) { ConditionExpr.HaveModifier(it, required = true) }
    leaf("notHaveModifier", DslArguments.JavaModifier) { ConditionExpr.HaveModifier(it, required = false) }
    leaf("beAssignableTo", RESOLVED_CLASS) { ConditionExpr.BeAssignableTo(it, required = true) }
    leaf("notBeAssignableTo", RESOLVED_CLASS) { ConditionExpr.BeAssignableTo(it, required = false) }
    leaf("beAssignableFrom", RESOLVED_CLASS) { ConditionExpr.BeAssignableFrom(it, required = true) }
    leaf("notBeAssignableFrom", RESOLVED_CLASS) { ConditionExpr.BeAssignableFrom(it, required = false) }
    leaf("implement", RESOLVED_INTERFACE) { ConditionExpr.Implement(it, required = true) }
    leaf("notImplement", RESOLVED_INTERFACE) { ConditionExpr.Implement(it, required = false) }
}

/**
 * Class conditions after `should()` that the inspection matches access by access, one row per DSL method. Only a
 * negative rule takes them, joined by `andShould()` and `orShould()`: an access that matches proves that the class
 * violates it, while a positive rule needs the proof that a class has no such access, which Lens cannot give because it
 * does not see every access that javac writes. They are never joined with other class conditions, whose verdict belongs
 * to the class and not to an access.
 */
internal val CODE_ACCESS_CONDITION_LEAVES: List<DslLeaf<*, ConditionExpr>> = dslTable(NEGATIVE_ONLY) {
    leaf("accessField", DslArguments.OwnerAndName) { ConditionExpr.AccessField(it.owner, it.name) }
    leaf("callMethod", DslArguments.MethodTarget) { ConditionExpr.CallMethod(it.owner, it.name, it.parameterTypes) }
    leaf("callConstructor", DslArguments.ConstructorTarget) { ConditionExpr.CallConstructor(it.owner, it.parameterTypes) }
}

/** The relation and the counting of a dependency condition, which becomes a leaf with the class predicate that follows it. */
internal data class DependencyRelation(
    val kind: DependencyKind,
    val mode: DependencyMode,
) {
    fun condition(target: PredicateExpr): ConditionExpr.Dependency = ConditionExpr.Dependency(kind, mode, target)
}

/**
 * Class conditions after `should()` that select the target classes of a dependency for the next call, one row per DSL
 * method. The next call is one [CLASS_PREDICATE_LEAVES] row, the target. A class rule never joins them with other
 * conditions, in either polarity.
 *
 * A row takes the polarity in which one dependency alone violates the rule ([DependencyMode]). In the other one,
 * `classes().should().dependOnClassesThat()` and `noClasses().should().onlyDependOnClassesThat()`, a class violates the
 * rule by what it lacks, which the source does not prove: ArchUnit also reads dependencies that Lens does not model.
 */
internal val DEPENDENCY_CONDITION_LEAVES: List<DslLeaf<*, DependencyRelation>> = dslTable(NEGATIVE_ONLY) {
    flag("dependOnClassesThat", DependencyRelation(DependencyKind.DEPEND_ON, DependencyMode.ANY))
    flag("accessClassesThat", DependencyRelation(DependencyKind.ACCESS, DependencyMode.ANY))
    flag("onlyDependOnClassesThat", DependencyRelation(DependencyKind.DEPEND_ON, DependencyMode.ONLY), POSITIVE_ONLY)
    flag("onlyAccessClassesThat", DependencyRelation(DependencyKind.ACCESS, DependencyMode.ONLY), POSITIVE_ONLY)
}

/** The polarities in which a rule with this condition is live, those of its [DEPENDENCY_CONDITION_LEAVES] row. */
internal val ConditionExpr.Dependency.livePolarities: Set<RulePolarity>
    get() = DEPENDENCY_CONDITION_LEAVES.single { it.name == dslMethodName }.polarities

/**
 * Class predicates after `areDeclaredInClassesThat()` of a member rule, one row per DSL method. A member rule has no
 * static fact resolver, so a type must resolve and package identifiers must be String literals.
 */
internal val MEMBER_DECLARING_CLASS_PREDICATE_LEAVES: List<DslLeaf<*, PredicateExpr>> = dslTable(ANY_POLARITY) {
    leaf("areAnnotatedWith", RESOLVED_CLASS) { PredicateExpr.AreAnnotatedWith(it) }
    leaf("areNotAnnotatedWith", RESOLVED_CLASS) { PredicateExpr.AreNotAnnotatedWith(it) }
    leaf("areMetaAnnotatedWith", RESOLVED_CLASS) { PredicateExpr.AreMetaAnnotatedWith(it, expected = true) }
    leaf("areAssignableTo", RESOLVED_CLASS) { PredicateExpr.AreAssignableTo(it, expected = true) }
    leaf("implement", RESOLVED_INTERFACE) { PredicateExpr.Implement(it, expected = true) }
    leaf("resideInAPackage", PACKAGE) { PredicateExpr.ResideInPackages(it, packageList = false) }
    leaf("resideInAnyPackage", PACKAGES) { PredicateExpr.ResideInPackages(it, packageList = true) }
    leaf("haveSimpleNameEndingWith", DslArguments.Text) { PredicateExpr.HaveSimpleNameEndingWith(it) }
    leaf("haveSimpleNameNotEndingWith", DslArguments.Text) { PredicateExpr.HaveSimpleNameNotEndingWith(it) }
    flag("areInterfaces", PredicateExpr.AreInterfaces(expected = true))
    flag("areNotInterfaces", PredicateExpr.AreInterfaces(expected = false))
    flag("areEnums", PredicateExpr.AreEnums(expected = true))
    flag("areNotEnums", PredicateExpr.AreEnums(expected = false))
}

/**
 * Member predicates after `that()` of a member rule, one row per DSL method, with the member subjects that take it. A
 * member rule has no static fact resolver, so a type must resolve.
 */
internal val MEMBER_PREDICATE_LEAVES: List<DslLeaf<*, MemberPredicateExpr>> = memberDslTable {
    leaf("areAnnotatedWith", RESOLVED_CLASS) { MemberPredicateExpr.IsAnnotatedWith(it, metaAnnotated = false) }
    leaf("areMetaAnnotatedWith", RESOLVED_CLASS) { MemberPredicateExpr.IsAnnotatedWith(it, metaAnnotated = true) }
    leaf("areNotAnnotatedWith", RESOLVED_CLASS) { MemberPredicateExpr.IsAnnotatedWith(it, metaAnnotated = false, required = false) }
    leaf("areNotMetaAnnotatedWith", RESOLVED_CLASS) { MemberPredicateExpr.IsAnnotatedWith(it, metaAnnotated = true, required = false) }
    listOf("public", "protected", "package-private", "private").forEach { modifier ->
        listOf(true, false).forEach { required ->
            val node = MemberPredicateExpr.HaveModifier(modifier, required)
            flag(node.dslMethodName, node)
        }
    }
    listOf("static", "final").forEach { modifier ->
        listOf(true, false).forEach { required ->
            val node = MemberPredicateExpr.HaveModifier(modifier, required)
            flag(node.dslMethodName, node, subjects = FIELDS_AND_METHODS)
        }
    }
    leaf("haveName", DslArguments.Text) { MemberPredicateExpr.HaveName(it, required = true) }
    leaf("doNotHaveName", DslArguments.Text) { MemberPredicateExpr.HaveName(it, required = false) }
    leaf("haveNameMatching", DslArguments.RegularExpression) { MemberPredicateExpr.HaveNameMatching(it, required = true) }
    leaf("haveNameNotMatching", DslArguments.RegularExpression) { MemberPredicateExpr.HaveNameMatching(it, required = false) }
    leaf("haveNameStartingWith", DslArguments.Text) { MemberPredicateExpr.HaveNameStartingWith(it, required = true) }
    leaf("haveNameNotStartingWith", DslArguments.Text) { MemberPredicateExpr.HaveNameStartingWith(it, required = false) }
    leaf("haveNameContaining", DslArguments.Text) { MemberPredicateExpr.HaveNameContaining(it, required = true) }
    leaf("haveNameNotContaining", DslArguments.Text) { MemberPredicateExpr.HaveNameContaining(it, required = false) }
    leaf("haveNameEndingWith", DslArguments.Text) { MemberPredicateExpr.HaveNameEndingWith(it, required = true) }
    leaf("haveNameNotEndingWith", DslArguments.Text) { MemberPredicateExpr.HaveNameEndingWith(it, required = false) }
    leaf("haveRawReturnType", RESOLVED_CLASS, subjects = CODE_UNITS) { MemberPredicateExpr.HaveRawReturnType(it, required = true) }
    leaf("doNotHaveRawReturnType", RESOLVED_CLASS, subjects = CODE_UNITS) { MemberPredicateExpr.HaveRawReturnType(it, required = false) }
    leaf("haveRawParameterTypes", DslArguments.ParameterTypes, subjects = CODE_UNITS) {
        MemberPredicateExpr.HaveRawParameterTypes(it, required = true)
    }
    leaf("doNotHaveRawParameterTypes", DslArguments.ParameterTypes, subjects = CODE_UNITS) {
        MemberPredicateExpr.HaveRawParameterTypes(it, required = false)
    }
    leaf("haveRawType", RESOLVED_CLASS, subjects = FIELDS) { MemberPredicateExpr.HaveRawType(it, required = true) }
    leaf("doNotHaveRawType", RESOLVED_CLASS, subjects = FIELDS) { MemberPredicateExpr.HaveRawType(it, required = false) }
    leaf("areDeclaredIn", RESOLVED_CLASS) { MemberPredicateExpr.DeclaredIn(it, required = true) }
    leaf("areNotDeclaredIn", RESOLVED_CLASS) { MemberPredicateExpr.DeclaredIn(it, required = false) }
}

/**
 * Member conditions after `should()` of a member rule, one row per DSL method, with the member subjects that take it. A
 * member rule has no static fact resolver, so a type must resolve.
 */
internal val MEMBER_CONDITION_LEAVES: List<DslLeaf<*, MemberConditionExpr>> = memberDslTable {
    flag(
        "bePrivate",
        MemberConditionExpr.HaveModifier("private", required = true),
        subjectNodes = mapOf(MemberSubjectKind.Constructors to MemberConditionExpr.BePrivate),
    )
    flag("notBePrivate", MemberConditionExpr.HaveModifier("private", required = false))
    flag("bePublic", MemberConditionExpr.HaveModifier("public", required = true))
    flag("notBePublic", MemberConditionExpr.HaveModifier("public", required = false))
    flag("beProtected", MemberConditionExpr.HaveModifier("protected", required = true))
    flag("notBeProtected", MemberConditionExpr.HaveModifier("protected", required = false))
    flag("bePackagePrivate", MemberConditionExpr.HaveModifier("package-private", required = true))
    flag("notBePackagePrivate", MemberConditionExpr.HaveModifier("package-private", required = false))
    flag(
        "beStatic",
        MemberConditionExpr.HaveModifier("static", required = true),
        subjects = FIELDS_AND_METHODS,
        subjectNodes = mapOf(MemberSubjectKind.Methods to MemberConditionExpr.BeStatic),
    )
    flag("notBeStatic", MemberConditionExpr.HaveModifier("static", required = false), subjects = FIELDS_AND_METHODS)
    flag("beFinal", MemberConditionExpr.HaveModifier("final", required = true), subjects = FIELDS_AND_METHODS)
    flag("notBeFinal", MemberConditionExpr.HaveModifier("final", required = false), subjects = FIELDS_AND_METHODS)
    leaf("beAnnotatedWith", RESOLVED_CLASS) { MemberConditionExpr.BeAnnotatedWith(it, metaAnnotated = false, required = true) }
    leaf("notBeAnnotatedWith", RESOLVED_CLASS) { MemberConditionExpr.BeAnnotatedWith(it, metaAnnotated = false, required = false) }
    leaf("beMetaAnnotatedWith", RESOLVED_CLASS) { MemberConditionExpr.BeAnnotatedWith(it, metaAnnotated = true, required = true) }
    leaf("notBeMetaAnnotatedWith", RESOLVED_CLASS) { MemberConditionExpr.BeAnnotatedWith(it, metaAnnotated = true, required = false) }
    leaf("haveName", DslArguments.Text) { MemberConditionExpr.HaveName(it, required = true) }
    leaf("notHaveName", DslArguments.Text) { MemberConditionExpr.HaveName(it, required = false) }
    leaf("haveNameMatching", DslArguments.RegularExpression) { MemberConditionExpr.HaveNameMatching(it, required = true) }
    leaf("haveNameNotMatching", DslArguments.RegularExpression) { MemberConditionExpr.HaveNameMatching(it, required = false) }
    leaf("haveRawReturnType", RESOLVED_CLASS, subjects = CODE_UNITS) { MemberConditionExpr.HaveRawReturnType(it) }
}

/** The parser path that evaluates the rules of a [SubjectEntryPoint]. */
internal enum class EntryPointPath {
    /**
     * The class rule paths: a code access rule, a dependency rule, or a class convention. The entry point selects every
     * class, or with an [EntryPointArgument.CLASS] argument the class that it names.
     */
    CLASS_RULE,

    /** The member convention path, for the [SubjectEntryPoint.memberSubject] of the entry point. */
    MEMBER_RULE,

    /** No path: a rule of the entry point keeps its subject and polarity as metadata and is never evaluated. */
    METADATA_ONLY,
}

/** The ArchUnit class that declares an entry point as a public static method, by its [qualifiedName]. */
internal enum class EntryPointOwner(val qualifiedName: String) {
    ARCH_RULE_DEFINITION("com.tngtech.archunit.lang.syntax.ArchRuleDefinition"),
    ARCHITECTURES("com.tngtech.archunit.library.Architectures"),
}

/** The argument of an entry point, as its [EntryPointOwner] declares it. */
internal enum class EntryPointArgument {
    NONE,

    /** A `Class` or the name of a class. */
    CLASS,

    /** A `ClassesTransformer`. */
    CLASSES_TRANSFORMER,

    /** A `Priority` constant. */
    PRIORITY,
}

/**
 * One row of the entry point table: a public static method [name] of the ArchUnit class [owner], the [argument] it
 * takes, and whether `ArchRuleDefinition.Creator`, the object that `priority(...)` returns, declares a method of the same
 * name ([onCreator]). A call begins a rule only when it resolves to the method of its [owner].
 */
internal sealed class DslEntryPoint(
    val name: String,
    val owner: EntryPointOwner,
    val argument: EntryPointArgument,
    val onCreator: Boolean,
)

/**
 * An entry point that begins a rule: the [subject] its rules select, their [polarity], and the [path] that evaluates
 * them. `priority(...)` before it changes none of them.
 */
internal class SubjectEntryPoint(
    name: String,
    val subject: SubjectKind,
    val polarity: RulePolarity,
    val path: EntryPointPath,
    argument: EntryPointArgument = EntryPointArgument.NONE,
    onCreator: Boolean = true,
) : DslEntryPoint(name, EntryPointOwner.ARCH_RULE_DEFINITION, argument, onCreator) {
    init {
        require(path != EntryPointPath.MEMBER_RULE || memberSubject != null) { "$name has no member subject for the member rule path" }
    }

    /** The member subject of a member rule of this entry point; `null` for a subject that no member rule has. */
    val memberSubject: MemberSubjectKind?
        get() = when (subject) {
            SubjectKind.Members -> MemberSubjectKind.Members
            SubjectKind.Fields -> MemberSubjectKind.Fields
            SubjectKind.CodeUnits -> MemberSubjectKind.CodeUnits
            SubjectKind.Methods -> MemberSubjectKind.Methods
            SubjectKind.Constructors -> MemberSubjectKind.Constructors
            else -> null
        }
}

/**
 * `priority(...)`, which begins no rule itself: the `Creator` it returns continues with one of its own entry points,
 * whose row decides the subject, the polarity, and the path of the rule. The priority never changes the verdict.
 */
internal class PrefixEntryPoint(
    name: String,
    argument: EntryPointArgument,
) : DslEntryPoint(name, EntryPointOwner.ARCH_RULE_DEFINITION, argument, onCreator = false)

/**
 * An entry point of `Architectures`, which begins a rule about the layers of an architecture instead of a subject with a
 * selector and a condition. A field may declare the rule by its type [ruleType], a subtype of `ArchRule`, as well as by
 * `ArchRule`. [chainType] is the type that the entry point returns and [LAYER_CHAIN_METHODS] reads the next call on, or
 * `null` when ArchUnit Lens does not read the chain.
 */
internal class ArchitectureEntryPoint(
    name: String,
    val ruleType: String,
    val chainType: LayerChainType?,
) : DslEntryPoint(name, EntryPointOwner.ARCHITECTURES, EntryPointArgument.NONE, onCreator = false)

/**
 * The entry points of ArchUnit's `ArchRuleDefinition` and `Architectures`, one row per public static method name, in the
 * order of their sources. The parser derives from the rows the names it recognizes as the root of a rule chain, the entry
 * point ownership check, the subject and polarity of every rule, and the path that evaluates it.
 */
internal val ARCHUNIT_ENTRY_POINTS: List<DslEntryPoint> = listOf(
    SubjectEntryPoint(
        "all",
        SubjectKind.CustomTransformer("all"),
        RulePolarity.POSITIVE,
        EntryPointPath.METADATA_ONLY,
        EntryPointArgument.CLASSES_TRANSFORMER,
    ),
    SubjectEntryPoint(
        "no",
        SubjectKind.CustomTransformer("no"),
        RulePolarity.NEGATIVE,
        EntryPointPath.METADATA_ONLY,
        EntryPointArgument.CLASSES_TRANSFORMER,
    ),
    PrefixEntryPoint("priority", EntryPointArgument.PRIORITY),
    SubjectEntryPoint("classes", SubjectKind.Classes, RulePolarity.POSITIVE, EntryPointPath.CLASS_RULE),
    SubjectEntryPoint("noClasses", SubjectKind.Classes, RulePolarity.NEGATIVE, EntryPointPath.CLASS_RULE),
    SubjectEntryPoint("theClass", SubjectKind.SingleClass, RulePolarity.POSITIVE, EntryPointPath.CLASS_RULE, EntryPointArgument.CLASS),
    SubjectEntryPoint("noClass", SubjectKind.SingleClass, RulePolarity.NEGATIVE, EntryPointPath.CLASS_RULE, EntryPointArgument.CLASS),
    SubjectEntryPoint("members", SubjectKind.Members, RulePolarity.POSITIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("noMembers", SubjectKind.Members, RulePolarity.NEGATIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("fields", SubjectKind.Fields, RulePolarity.POSITIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("noFields", SubjectKind.Fields, RulePolarity.NEGATIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("codeUnits", SubjectKind.CodeUnits, RulePolarity.POSITIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("noCodeUnits", SubjectKind.CodeUnits, RulePolarity.NEGATIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("constructors", SubjectKind.Constructors, RulePolarity.POSITIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("noConstructors", SubjectKind.Constructors, RulePolarity.NEGATIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("methods", SubjectKind.Methods, RulePolarity.POSITIVE, EntryPointPath.MEMBER_RULE),
    SubjectEntryPoint("noMethods", SubjectKind.Methods, RulePolarity.NEGATIVE, EntryPointPath.MEMBER_RULE),
    ArchitectureEntryPoint(
        "layeredArchitecture",
        ruleType = "com.tngtech.archunit.library.Architectures.LayeredArchitecture",
        chainType = LayerChainType.DEPENDENCY_SETTINGS,
    ),
    ArchitectureEntryPoint(
        "onionArchitecture",
        ruleType = "com.tngtech.archunit.library.Architectures.OnionArchitecture",
        chainType = null,
    ),
)

/** Every specification table; the parser derives its name checks over all of them. */
internal val DSL_LEAF_TABLES: List<List<DslLeaf<*, *>>> = listOf(
    CLASS_PREDICATE_LEAVES,
    CLASS_CONDITION_LEAVES,
    CODE_ACCESS_CONDITION_LEAVES,
    DEPENDENCY_CONDITION_LEAVES,
    MEMBER_DECLARING_CLASS_PREDICATE_LEAVES,
    MEMBER_PREDICATE_LEAVES,
    MEMBER_CONDITION_LEAVES,
)
