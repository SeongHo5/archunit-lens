package io.github.archunitlens.rules

/*
 * The DSL notation of the rule IR: the only place that turns predicates and conditions into text. The Rule Overview,
 * its search, the text of Copy diagnostics, the descriptor of member rules, and the warning detail that names a
 * condition all read it.
 *
 * A leaf is its ArchUnit DSL method name, followed by its arguments in parentheses when it has any: strings as written,
 * class literals as the JVM binary name of the class, `JavaModifier` constants by name. A call that selects classes for
 * the next call, such as `areDeclaredInClassesThat()` or `dependOnClassesThat()`, takes that call as its argument. One
 * node for several DSL methods is named after the node, such as `resideInPackages` for `resideInAPackage` and
 * `resideInAnyPackage`. Nodes are joined as `(left AND right)` and `(left OR right)` in source order.
 */

/** The DSL notation of this class predicate. A [PredicateExpr.Leaf] is the text the parser stored for it. */
internal fun PredicateExpr.dslText(): String = when (this) {
    PredicateExpr.All -> "all"
    is PredicateExpr.Leaf -> predicate
    is PredicateExpr.AreAnnotatedWith -> dslCall("areAnnotatedWith", qualifiedName)
    is PredicateExpr.AreNotAnnotatedWith -> dslCall("areNotAnnotatedWith", qualifiedName)
    is PredicateExpr.AreMetaAnnotatedWith -> dslCall(if (expected) "areMetaAnnotatedWith" else "areNotMetaAnnotatedWith", qualifiedName)
    is PredicateExpr.AreAssignableTo -> dslCall(if (expected) "areAssignableTo" else "areNotAssignableTo", qualifiedName)
    is PredicateExpr.Implement -> dslCall(if (expected) "implement" else "doNotImplement", qualifiedName)
    is PredicateExpr.ResideInPackages -> dslCall("resideInPackages", patterns)
    is PredicateExpr.ResideOutsideOfPackages -> dslCall("resideOutsideOfPackages", patterns)
    is PredicateExpr.HaveSimpleNameEndingWith -> dslCall("haveSimpleNameEndingWith", suffix)
    is PredicateExpr.HaveSimpleNameNotEndingWith -> dslCall("haveSimpleNameNotEndingWith", suffix)
    is PredicateExpr.HaveSimpleName -> dslCall(if (expected) "haveSimpleName" else "doNotHaveSimpleName", name)
    is PredicateExpr.HaveSimpleNameStartingWith ->
        dslCall(if (expected) "haveSimpleNameStartingWith" else "haveSimpleNameNotStartingWith", prefix)
    is PredicateExpr.HaveSimpleNameContaining ->
        dslCall(if (expected) "haveSimpleNameContaining" else "haveSimpleNameNotContaining", infix)
    is PredicateExpr.HaveFullyQualifiedName ->
        dslCall(if (expected) "haveFullyQualifiedName" else "doNotHaveFullyQualifiedName", name)
    is PredicateExpr.HaveNameMatching -> dslCall(if (expected) "haveNameMatching" else "haveNameNotMatching", pattern)
    is PredicateExpr.HavePosition -> ArchRuleParser.positionPredicateName(position, expected)
    is PredicateExpr.HaveVisibility -> ArchRuleParser.visibilityPredicateName(visibility, expected)
    is PredicateExpr.HaveModifier -> dslCall(if (expected) "haveModifier" else "doNotHaveModifier", modifier.name)
    is PredicateExpr.AreAnnotations -> if (expected) "areAnnotations" else "areNotAnnotations"
    is PredicateExpr.AreAssignableFrom -> dslCall(if (expected) "areAssignableFrom" else "areNotAssignableFrom", qualifiedName)
    is PredicateExpr.AreInterfaces -> if (expected) "areInterfaces" else "areNotInterfaces"
    is PredicateExpr.AreEnums -> if (expected) "areEnums" else "areNotEnums"
    is PredicateExpr.AreRecords -> if (expected) "areRecords" else "areNotRecords"
    is PredicateExpr.And -> joined(left.dslText(), DSL_AND, right.dslText())
    is PredicateExpr.Or -> joined(left.dslText(), DSL_OR, right.dslText())
}

/** The DSL notation of this class condition. A [ConditionExpr.Leaf] is the text the parser stored for it. */
internal fun ConditionExpr.dslText(): String = when (this) {
    is ConditionExpr.Leaf -> condition
    is ConditionExpr.BeAnnotatedWith -> dslCall(if (required) "beAnnotatedWith" else "notBeAnnotatedWith", qualifiedName)
    is ConditionExpr.ResideInPackages -> dslCall("resideInPackages", patterns)
    is ConditionExpr.ResideOutsideOfPackages -> dslCall("resideOutsideOfPackages", patterns)
    is ConditionExpr.HaveSimpleNameEndingWith ->
        dslCall(if (required) "haveSimpleNameEndingWith" else "haveSimpleNameNotEndingWith", suffix)
    is ConditionExpr.HaveSimpleName -> dslCall(if (required) "haveSimpleName" else "notHaveSimpleName", name)
    is ConditionExpr.HaveSimpleNameStartingWith ->
        dslCall(if (required) "haveSimpleNameStartingWith" else "haveSimpleNameNotStartingWith", prefix)
    is ConditionExpr.HaveSimpleNameContaining ->
        dslCall(if (required) "haveSimpleNameContaining" else "haveSimpleNameNotContaining", infix)
    is ConditionExpr.HaveFullyQualifiedName ->
        dslCall(if (required) "haveFullyQualifiedName" else "notHaveFullyQualifiedName", name)
    is ConditionExpr.HaveNameMatching -> dslCall(if (required) "haveNameMatching" else "haveNameNotMatching", pattern)
    is ConditionExpr.HavePosition -> ArchRuleParser.positionConditionName(position, required)
    is ConditionExpr.HaveVisibility -> ArchRuleParser.visibilityConditionName(visibility, required)
    is ConditionExpr.BeInterfaces -> if (required) "beInterfaces" else "notBeInterfaces"
    is ConditionExpr.BeEnums -> if (required) "beEnums" else "notBeEnums"
    is ConditionExpr.BeRecords -> if (required) "beRecords" else "notBeRecords"
    is ConditionExpr.HaveModifier -> dslCall(if (required) "haveModifier" else "notHaveModifier", modifier.name)
    is ConditionExpr.BeMetaAnnotatedWith -> dslCall(if (required) "beMetaAnnotatedWith" else "notBeMetaAnnotatedWith", qualifiedName)
    is ConditionExpr.BeAssignableTo -> dslCall(if (required) "beAssignableTo" else "notBeAssignableTo", qualifiedName)
    is ConditionExpr.BeAssignableFrom -> dslCall(if (required) "beAssignableFrom" else "notBeAssignableFrom", qualifiedName)
    is ConditionExpr.Implement -> dslCall(if (required) "implement" else "notImplement", qualifiedName)
    is ConditionExpr.AccessField -> dslCall("accessField", dslTarget())
    is ConditionExpr.CallMethod -> dslCall("callMethod", dslTarget())
    is ConditionExpr.CallConstructor -> dslCall("callConstructor", dslTarget())
    is ConditionExpr.Dependency -> dslCall(dslMethodName, dslCall("resideInPackages", targetPackagePatterns))
    is ConditionExpr.And -> joined(left.dslText(), DSL_AND, right.dslText())
    is ConditionExpr.Or -> joined(left.dslText(), DSL_OR, right.dslText())
}

/** The field that this leaf names, the argument of its notation: `Owner.field`. */
internal fun ConditionExpr.AccessField.dslTarget(): String = "$ownerQualifiedName.$fieldName"

/** The method that this leaf names, the argument of its notation: `Owner.method(ParameterType, ...)`. */
internal fun ConditionExpr.CallMethod.dslTarget(): String = "$ownerQualifiedName.$methodName(${parameterTypeQualifiedNames.joinToString()})"

/** The constructor that this leaf names, the argument of its notation: `Owner(ParameterType, ...)`. */
internal fun ConditionExpr.CallConstructor.dslTarget(): String = "$ownerQualifiedName(${parameterTypeQualifiedNames.joinToString()})"

/** The DSL notation of this member predicate. */
internal fun MemberPredicateExpr.dslText(): String = when (this) {
    MemberPredicateExpr.All -> "all"
    is MemberPredicateExpr.IsAnnotatedWith -> dslCall(if (metaAnnotated) "areMetaAnnotatedWith" else "areAnnotatedWith", qualifiedName)
    is MemberPredicateExpr.DeclaredInClasses -> dslCall("areDeclaredInClassesThat", predicate.dslText())
    is MemberPredicateExpr.And -> joined(left.dslText(), DSL_AND, right.dslText())
    is MemberPredicateExpr.Or -> joined(left.dslText(), DSL_OR, right.dslText())
}

/** The DSL notation of this member condition. */
internal fun MemberConditionExpr.dslText(): String = when (this) {
    MemberConditionExpr.BePrivate -> "bePrivate"
    MemberConditionExpr.BeStatic -> "beStatic"
    is MemberConditionExpr.HaveRawReturnType -> dslCall("haveRawReturnType", qualifiedName)
    is MemberConditionExpr.BeAnnotatedWith ->
        dslCall("${if (required) "be" else "notBe"}${if (metaAnnotated) "Meta" else ""}AnnotatedWith", qualifiedName)
    is MemberConditionExpr.HaveModifier -> dslMethodName
    is MemberConditionExpr.HaveName -> dslCall(if (required) "haveName" else "notHaveName", name)
    is MemberConditionExpr.HaveNameMatching -> dslCall(if (required) "haveNameMatching" else "haveNameNotMatching", pattern)
    is MemberConditionExpr.And -> joined(left.dslText(), DSL_AND, right.dslText())
    is MemberConditionExpr.Or -> joined(left.dslText(), DSL_OR, right.dslText())
}

/**
 * The notation of a call of the DSL method [methodName] with [arguments], written as they are shown: `methodName` without
 * arguments, otherwise `methodName(argument, ...)`. Also used for raw calls of a rule that is not evaluated.
 */
internal fun dslCall(
    methodName: String,
    arguments: List<String>,
): String = if (arguments.isEmpty()) methodName else "$methodName(${arguments.joinToString()})"

private fun dslCall(
    methodName: String,
    argument: String,
): String = dslCall(methodName, listOf(argument))

private fun joined(
    left: String,
    operator: String,
    right: String,
): String = "($left $operator $right)"

/** The operator that joins the two sides of an `and` node of the rule IR in its DSL notation. */
internal const val DSL_AND = "AND"

/** The operator that joins the two sides of an `or` node of the rule IR in its DSL notation. */
internal const val DSL_OR = "OR"
