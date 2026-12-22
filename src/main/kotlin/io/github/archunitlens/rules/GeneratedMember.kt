package io.github.archunitlens.rules

import com.intellij.psi.PsiModifier

/** What a [GeneratedMember] is in the class file. */
internal enum class GeneratedMemberKind {
    FIELD,
    METHOD,
    CONSTRUCTOR,
    STATIC_INITIALIZER,
}

/**
 * The name of a [GeneratedMember]: [text], followed by a rest that depends on the code when it [isPrefix], as the name of
 * a captured variable in `val$x`.
 */
internal data class GeneratedName(val text: String, val isPrefix: Boolean = false)

/**
 * A member that javac writes into a class file without a source element, so ArchUnit checks it and ArchUnit Lens does not
 * evaluate it, described by the declaration facts that member leaves read. `null` for [name], [type], and
 * [parameterTypes], and a modifier that is neither in [modifiers] nor in [absentModifiers], stand for a fact that depends
 * on the code. No generated member carries an annotation unless it [isBridge].
 *
 * [type] is the raw type of a field or the raw return type of a code unit, or [ARRAY] for an array of a type that depends
 * on the code. A bridge method has the name, the access, and the annotations of the method it calls, which ArchUnit Lens
 * reports itself, so it matters only to a rule that reads a fact in which the two differ.
 */
internal data class GeneratedMember(
    val kind: GeneratedMemberKind,
    val name: GeneratedName? = null,
    val modifiers: Set<String> = emptySet(),
    val absentModifiers: Set<String> = MODIFIERS - modifiers,
    val type: String? = null,
    val parameterTypes: List<String>? = null,
    val isBridge: Boolean = false,
) {
    /**
     * Whether ArchUnit may report this member for [rule]: the subject has members of this kind, and the facts exclude
     * neither that the selector selects it nor that it violates the condition.
     */
    fun mayViolate(rule: MemberConventionRule): Boolean {
        if (!rule.subject.hasMembersOf(kind)) return false
        if (isBridge && !rule.predicate.readsBridgeFact() && !rule.condition.readsBridgeFact()) return false
        if (holds(rule.predicate) == false) return false
        val satisfied = holds(rule.condition)
        return when (rule.polarity) {
            RulePolarity.POSITIVE -> satisfied != true
            RulePolarity.NEGATIVE -> satisfied != false
        }
    }

    private fun holds(predicate: MemberPredicateExpr): Boolean? = when (predicate) {
        MemberPredicateExpr.All -> true
        is MemberPredicateExpr.IsAnnotatedWith -> isAnnotated().holds(predicate.required)
        // The class that holds a generated member depends on the code.
        is MemberPredicateExpr.DeclaredInClasses, is MemberPredicateExpr.DeclaredIn -> null
        is MemberPredicateExpr.HaveModifier -> hasModifier(predicate.modifier).holds(predicate.required)
        is MemberPredicateExpr.HaveName -> hasName(predicate.name).holds(predicate.required)
        is MemberPredicateExpr.HaveNameMatching -> matches(predicate.compiledPattern).holds(predicate.required)
        is MemberPredicateExpr.HaveNameStartingWith -> nameStartsWith(predicate.prefix).holds(predicate.required)
        is MemberPredicateExpr.HaveNameContaining -> nameHas { it.contains(predicate.infix) }.holds(predicate.required)
        is MemberPredicateExpr.HaveNameEndingWith -> fixedName()?.endsWith(predicate.suffix).holds(predicate.required)
        is MemberPredicateExpr.HaveRawReturnType -> hasType(predicate.qualifiedName).holds(predicate.required)
        is MemberPredicateExpr.HaveRawParameterTypes -> parameterTypes?.let { it == predicate.qualifiedNames }.holds(predicate.required)
        is MemberPredicateExpr.HaveRawType -> hasType(predicate.qualifiedName).holds(predicate.required)
        is MemberPredicateExpr.And -> and(holds(predicate.left), holds(predicate.right))
        is MemberPredicateExpr.Or -> or(holds(predicate.left), holds(predicate.right))
    }

    private fun holds(condition: MemberConditionExpr): Boolean? = when (condition) {
        MemberConditionExpr.BePrivate -> hasModifier(PsiModifier.PRIVATE)
        MemberConditionExpr.BeStatic -> hasModifier(PsiModifier.STATIC)
        is MemberConditionExpr.HaveRawReturnType -> hasType(condition.qualifiedName)
        is MemberConditionExpr.BeAnnotatedWith -> isAnnotated().holds(condition.required)
        is MemberConditionExpr.HaveModifier -> hasModifier(condition.modifier).holds(condition.required)
        is MemberConditionExpr.HaveName -> hasName(condition.name).holds(condition.required)
        is MemberConditionExpr.HaveNameMatching -> matches(condition.compiledPattern).holds(condition.required)
        is MemberConditionExpr.And -> and(holds(condition.left), holds(condition.right))
        is MemberConditionExpr.Or -> or(holds(condition.left), holds(condition.right))
    }

    private fun isAnnotated(): Boolean? = if (isBridge) null else false

    private fun hasModifier(modifier: String): Boolean? = when (modifier) {
        in modifiers -> true
        in absentModifiers -> false
        else -> null
    }

    private fun hasType(qualifiedName: String): Boolean? = when (type) {
        null -> null
        ARRAY -> if (qualifiedName.endsWith(ARRAY)) null else false
        else -> type == qualifiedName
    }

    private fun fixedName(): String? = name?.takeUnless { it.isPrefix }?.text

    private fun hasName(expected: String): Boolean? = when {
        name == null -> null
        name.isPrefix -> if (expected.startsWith(name.text)) null else false
        else -> name.text == expected
    }

    private fun matches(pattern: Regex): Boolean? = fixedName()?.let(pattern::matches)

    private fun nameStartsWith(prefix: String): Boolean? = when {
        name == null -> null
        name.text.startsWith(prefix) -> true
        name.isPrefix && prefix.startsWith(name.text) -> null
        else -> false
    }

    /** Whether the name has a property that a longer name with the same start keeps. */
    private fun nameHas(property: (String) -> Boolean): Boolean? = when {
        name == null -> null
        property(name.text) -> true
        name.isPrefix -> null
        else -> false
    }

    companion object {
        /** The [type] of an array whose element type depends on the code. */
        const val ARRAY = "[]"

        private const val PACKAGE_PRIVATE = "package-private"

        private const val VOID = "void"

        private val MODIFIERS = setOf(
            PsiModifier.PUBLIC,
            PsiModifier.PROTECTED,
            PACKAGE_PRIVATE,
            PsiModifier.PRIVATE,
            PsiModifier.STATIC,
            PsiModifier.FINAL,
        )

        /** `$VALUES`, the constants of an enum. */
        val ENUM_VALUES_FIELD = field(GeneratedName("\$VALUES"), ARRAY, PsiModifier.PRIVATE, PsiModifier.STATIC, PsiModifier.FINAL)

        /** `$values()`, which creates the array of [ENUM_VALUES_FIELD]. */
        val ENUM_VALUES_METHOD = GeneratedMember(
            GeneratedMemberKind.METHOD,
            GeneratedName("\$values"),
            setOf(PsiModifier.PRIVATE, PsiModifier.STATIC),
            type = ARRAY,
            parameterTypes = emptyList(),
        )

        /** The constructor of the class body of an enum constant: private from bytecode target 11, else package-private. */
        val ENUM_CONSTANT_BODY_CONSTRUCTOR = GeneratedMember(
            GeneratedMemberKind.CONSTRUCTOR,
            GeneratedName("<init>"),
            absentModifiers = MODIFIERS - setOf(PsiModifier.PRIVATE, PACKAGE_PRIVATE),
            type = VOID,
        )

        /** `<clinit>` of a class without a `static` block. */
        val STATIC_INITIALIZER = GeneratedMember(
            GeneratedMemberKind.STATIC_INITIALIZER,
            GeneratedName("<clinit>"),
            setOf(PACKAGE_PRIVATE, PsiModifier.STATIC),
            type = VOID,
            parameterTypes = emptyList(),
        )

        /** `this$0`, the enclosing instance of an inner, local, or anonymous class. */
        val ENCLOSING_INSTANCE_FIELD = field(GeneratedName("this\$", isPrefix = true), null, PACKAGE_PRIVATE, PsiModifier.FINAL)

        /** `val$x`, a variable that a local or anonymous class captures. */
        val CAPTURED_VARIABLE_FIELD = field(GeneratedName("val\$", isPrefix = true), null, PACKAGE_PRIVATE, PsiModifier.FINAL)

        /** `$assertionsDisabled` of a class with an `assert` statement. */
        val ASSERTIONS_DISABLED_FIELD =
            field(GeneratedName("\$assertionsDisabled"), "boolean", PACKAGE_PRIVATE, PsiModifier.STATIC, PsiModifier.FINAL)

        /** `$SwitchMap$...` of the class that javac generates for the case labels of an enum `switch`. */
        val SWITCH_MAP_FIELD =
            field(GeneratedName("\$SwitchMap\$", isPrefix = true), "int[]", PACKAGE_PRIVATE, PsiModifier.STATIC, PsiModifier.FINAL)

        /** `$deserializeLambda$` of a class with a serializable lambda. */
        val DESERIALIZE_LAMBDA_METHOD = GeneratedMember(
            GeneratedMemberKind.METHOD,
            GeneratedName("\$deserializeLambda\$"),
            setOf(PsiModifier.PRIVATE, PsiModifier.STATIC),
            type = "java.lang.Object",
            parameterTypes = listOf("java.lang.invoke.SerializedLambda"),
        )

        /** The bridge method of a method that overrides one with another erased signature. */
        val BRIDGE_METHOD = GeneratedMember(
            GeneratedMemberKind.METHOD,
            absentModifiers = setOf(PsiModifier.PRIVATE, PsiModifier.STATIC, PsiModifier.FINAL),
            isBridge = true,
        )

        private fun field(name: GeneratedName, type: String?, vararg modifiers: String) = GeneratedMember(GeneratedMemberKind.FIELD, name, modifiers.toSet(), type = type)
    }
}

/** Whether a rule of this subject selects from members of [kind], as `MemberSubjectKind.includes` decides for PSI. */
private fun MemberSubjectKind.hasMembersOf(kind: GeneratedMemberKind): Boolean = when (this) {
    MemberSubjectKind.Members -> kind != GeneratedMemberKind.STATIC_INITIALIZER
    MemberSubjectKind.Fields -> kind == GeneratedMemberKind.FIELD
    MemberSubjectKind.CodeUnits -> kind != GeneratedMemberKind.FIELD
    MemberSubjectKind.Methods -> kind == GeneratedMemberKind.METHOD
    MemberSubjectKind.Constructors -> kind == GeneratedMemberKind.CONSTRUCTOR
}

/**
 * Whether this selector reads `final` or a raw type of the signature, in which a bridge method differs from its method.
 * Both have no parameter when either has none.
 */
private fun MemberPredicateExpr.readsBridgeFact(): Boolean = when (this) {
    is MemberPredicateExpr.HaveModifier -> modifier == PsiModifier.FINAL
    is MemberPredicateExpr.HaveRawReturnType -> true
    is MemberPredicateExpr.HaveRawParameterTypes -> qualifiedNames.isNotEmpty()
    is MemberPredicateExpr.And -> left.readsBridgeFact() || right.readsBridgeFact()
    is MemberPredicateExpr.Or -> left.readsBridgeFact() || right.readsBridgeFact()
    else -> false
}

/** Whether this condition reads `final` or the raw return type, in which a bridge method differs from its method. */
private fun MemberConditionExpr.readsBridgeFact(): Boolean = leaves().any {
    it is MemberConditionExpr.HaveRawReturnType || (it is MemberConditionExpr.HaveModifier && it.modifier == PsiModifier.FINAL)
}

private fun Boolean?.holds(required: Boolean): Boolean? = this?.let { it == required }

/** Three-valued `and`: `false` as soon as one side is. */
private fun and(left: Boolean?, right: Boolean?): Boolean? = when {
    left == false || right == false -> false
    left == null || right == null -> null
    else -> true
}

/** Three-valued `or`: `true` as soon as one side is. */
private fun or(left: Boolean?, right: Boolean?): Boolean? = and(left?.not(), right?.not())?.not()
