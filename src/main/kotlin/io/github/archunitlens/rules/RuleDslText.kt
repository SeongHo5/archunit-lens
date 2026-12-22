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
 *
 * The same nodes also have ArchUnit's own wording, `archUnitText()`, the words ArchUnit writes into its rule
 * description, such as `reside in a package '..svc..'`. It is defined only for the leaves whose wording the ArchUnit
 * oracle pins (`generateArchUnitOracleVerdicts` records `ArchRule.getDescription()` of every corpus rule, and
 * `ArchUnitOracleDifferentialTest` compares this text with it); any other leaf returns `null`, and so does every node above
 * it.
 * [archUnitDescription] puts the wording of a rule together as ArchUnit does.
 *
 * A layer rule is not one node tree but a list of calls, so its notation is one line per layer, constraint, and setting
 * ([dslLines]), each the calls as the DSL writes them, such as `layer(Service).definedBy(..service..)`.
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
    is ConditionExpr.Dependency -> dslCall(dslMethodName, target.dslText())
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
    is MemberPredicateExpr.IsAnnotatedWith ->
        dslCall((if (required) "are" else "areNot") + (if (metaAnnotated) "MetaAnnotatedWith" else "AnnotatedWith"), qualifiedName)
    is MemberPredicateExpr.DeclaredInClasses -> dslCall("areDeclaredInClassesThat", predicate.dslText())
    is MemberPredicateExpr.DeclaredIn -> dslCall(if (required) "areDeclaredIn" else "areNotDeclaredIn", qualifiedName)
    is MemberPredicateExpr.HaveModifier -> dslMethodName
    is MemberPredicateExpr.HaveName -> dslCall(if (required) "haveName" else "doNotHaveName", name)
    is MemberPredicateExpr.HaveNameMatching -> dslCall(if (required) "haveNameMatching" else "haveNameNotMatching", pattern)
    is MemberPredicateExpr.HaveNameStartingWith -> dslCall(if (required) "haveNameStartingWith" else "haveNameNotStartingWith", prefix)
    is MemberPredicateExpr.HaveNameContaining -> dslCall(if (required) "haveNameContaining" else "haveNameNotContaining", infix)
    is MemberPredicateExpr.HaveNameEndingWith -> dslCall(if (required) "haveNameEndingWith" else "haveNameNotEndingWith", suffix)
    is MemberPredicateExpr.HaveRawReturnType -> dslCall(if (required) "haveRawReturnType" else "doNotHaveRawReturnType", qualifiedName)
    is MemberPredicateExpr.HaveRawParameterTypes ->
        dslCall(if (required) "haveRawParameterTypes" else "doNotHaveRawParameterTypes", qualifiedNames)
    is MemberPredicateExpr.HaveRawType -> dslCall(if (required) "haveRawType" else "doNotHaveRawType", qualifiedName)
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
 * The DSL notation of this layer rule: the considered dependencies, the layers, the constraints, then the other settings. An
 * onion rule has the calls that define its parts, and then the constraints that ArchUnit derives from them, as if the rule
 * wrote them, because a warning names them.
 */
internal fun LayerRule.dslLines(): List<String> = buildList {
    if (onionParts == null) {
        add(dependencies.dslText())
        layers.mapTo(this) { it.dslText() }
    } else {
        addAll(onionParts.dslLines())
    }
    constraints.mapTo(this) { it.dslText() }
    ignoredDependencies.mapTo(this) { dslCall("ignoreDependency", listOf(it.origin, it.target)) }
    if (optionalLayers) add(dslCall("withOptionalLayers", "true"))
}

/** The DSL notation of the calls that define these onion parts, in ArchUnit's order. */
internal fun OnionParts.dslLines(): List<String> = listOfNotNull(
    domainModels?.let { dslCall("domainModels", it) },
    domainServices?.let { dslCall("domainServices", it) },
    applicationServices?.let { dslCall("applicationServices", it) },
) + adapters.map { (name, patterns) -> dslCall("adapter", listOf(name) + patterns) }

/** The DSL notation of the call that selects the dependencies a layer rule considers. */
internal fun LayerDependencyScope.dslText(): String = when (this) {
    LayerDependencyScope.All -> "consideringAllDependencies"
    LayerDependencyScope.InLayers -> "consideringOnlyDependenciesInLayers"
    is LayerDependencyScope.InAnyPackage -> dslCall("consideringOnlyDependenciesInAnyPackage", patterns)
}

/** The DSL notation of the two calls that define this layer. */
internal fun LayerDefinition.dslText(): String = "${dslCall(if (optional) "optionalLayer" else "layer", name)}.${dslCall("definedBy", patterns)}"

/** The DSL notation of the two calls that constrain a layer. */
internal fun LayerConstraint.dslText(): String = "${dslCall("whereLayer", layer)}.${dslCall(dslMethodName, allowedLayers)}"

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

/**
 * ArchUnit's rule description of this rule without the `, because <reason>` that `because(...)` appends, as ArchUnit
 * prints it: the text of the last `as(...)`, or `<subject> [that <predicate>] should <condition>`, such as `no classes that
 * reside in a package '..domain..' should be annotated with @Entity` or `the class com.example.Order should be public`. A
 * layer rule has the lines of [LayerRule.archUnitDescription]. `null` when a node of the rule has no [archUnitText], or when
 * the text of `as(...)` is not a literal.
 */
internal fun LiveArchRule.archUnitDescription(): String? {
    describedAs?.let { return it.description }
    return when (this) {
        is ClassConventionRule -> when (singleClassName) {
            null -> archUnitDescription(
                subject = "classes",
                polarity = polarity,
                predicate = if (predicate == PredicateExpr.All) "" else predicate.archUnitText() ?: return null,
                condition = condition.archUnitText() ?: return null,
            )
            else -> {
                val subject = if (polarity == RulePolarity.POSITIVE) "the class" else "no class"
                "$subject $singleClassName should ${condition.archUnitText() ?: return null}"
            }
        }
        is MemberConventionRule -> archUnitDescription(
            subject = when (subject) {
                MemberSubjectKind.Members -> "members"
                MemberSubjectKind.Fields -> "fields"
                MemberSubjectKind.CodeUnits -> "code units"
                MemberSubjectKind.Methods -> "methods"
                MemberSubjectKind.Constructors -> "constructors"
            },
            polarity = polarity,
            predicate = if (predicate == MemberPredicateExpr.All) "" else predicate.archUnitText() ?: return null,
            condition = condition.archUnitText() ?: return null,
        )
        is LayerConventionRule -> layerRule.archUnitDescription()
    }
}

/** [predicate] is empty for a rule that selects every class or member. */
private fun archUnitDescription(
    subject: String,
    polarity: RulePolarity,
    predicate: String,
    condition: String,
): String {
    val subjects = when (polarity) {
        RulePolarity.POSITIVE -> subject
        RulePolarity.NEGATIVE -> "no $subject"
    }
    return if (predicate.isEmpty()) "$subjects should $condition" else "$subjects that $predicate should $condition"
}

/**
 * ArchUnit's rule description of this layer rule without the texts of `as(...)` and `because(...)`. Its lines are separated
 * by `\n`, where ArchUnit writes the line separator of the platform that runs it.
 */
internal fun LayerRule.archUnitDescription(): String = buildList {
    val optional = if (describedAsOptional) " (optional)" else ""
    if (onionParts == null) {
        add("${archUnitHeadline()}, consisting of$optional")
        layers.mapTo(this) { it.archUnitText() }
        constraints.mapTo(this) { it.archUnitText() }
    } else {
        add("${archUnitHeadline()} consisting of$optional")
        addAll(onionParts.archUnitLines())
    }
}.joinToString("\n")

/** The start of [LayerRule.archUnitDescription], which names the rule without its layers, parts, and constraints. */
internal fun LayerRule.archUnitHeadline(): String = if (onionParts == null) "Layered architecture ${dependencies.archUnitText()}" else "Onion architecture"

/** ArchUnit's wording of these onion parts, one line of the rule description for each part that a call defines. */
private fun OnionParts.archUnitLines(): List<String> {
    fun line(
        part: String,
        patterns: List<String>,
    ) = "$part (${patterns.joinToString { quoted(it) }})"

    return listOfNotNull(
        domainModels?.let { line("domain models", it) },
        domainServices?.let { line("domain services", it) },
        applicationServices?.let { line("application services", it) },
    ) + adapters.map { (name, patterns) -> line("adapter ${quoted(name)}", patterns) }
}

/** ArchUnit's wording of the dependencies that a layer rule considers, as it follows `Layered architecture`. */
internal fun LayerDependencyScope.archUnitText(): String = when (this) {
    LayerDependencyScope.All -> "considering all dependencies"
    LayerDependencyScope.InLayers -> "considering only dependencies in layers"
    is LayerDependencyScope.InAnyPackage -> "considering only dependencies in any package ${quotedList(patterns)}"
}

/** ArchUnit's wording of this layer, a line of the rule description. */
internal fun LayerDefinition.archUnitText(): String = "${if (optional) "optional " else ""}layer ${quoted(name)} (${patterns.joinToString { quoted(it) }})"

/** ArchUnit's wording of this constraint, a line of the rule description. */
internal fun LayerConstraint.archUnitText(): String = "where layer ${quoted(layer)} " + when (restrictedEnd) {
    DependencyEnd.ORIGIN -> if (allowedLayers.isEmpty()) "may not be accessed by any layer" else "may only be accessed by layers ${quotedList(allowedLayers)}"
    DependencyEnd.TARGET -> if (allowedLayers.isEmpty()) "may not access any layer" else "may only access layers ${quotedList(allowedLayers)}"
}

/** ArchUnit's wording of this class predicate, as it follows `classes that`; `null` when the oracle does not pin it. */
internal fun PredicateExpr.archUnitText(): String? = when (this) {
    PredicateExpr.All, is PredicateExpr.Leaf -> null
    is PredicateExpr.AreAnnotatedWith -> "are annotated with ${annotationName(qualifiedName)}"
    is PredicateExpr.AreNotAnnotatedWith -> "are not annotated with ${annotationName(qualifiedName)}"
    is PredicateExpr.AreMetaAnnotatedWith -> "are ${not(expected)}meta-annotated with ${annotationName(qualifiedName)}"
    is PredicateExpr.AreAssignableTo -> "are ${not(expected)}assignable to $qualifiedName"
    is PredicateExpr.Implement -> "${doNot(expected)}implement $qualifiedName"
    is PredicateExpr.ResideInPackages -> resideIn(patterns, packageList)
    is PredicateExpr.ResideOutsideOfPackages -> resideOutsideOf(patterns, packageList)
    is PredicateExpr.HaveSimpleNameEndingWith -> "have simple name ending with ${quoted(suffix)}"
    is PredicateExpr.HaveSimpleNameNotEndingWith -> "have simple name not ending with ${quoted(suffix)}"
    is PredicateExpr.HaveSimpleName -> "${doNot(expected)}have simple name ${quoted(name)}"
    is PredicateExpr.HaveSimpleNameStartingWith -> "have simple name ${not(expected)}starting with ${quoted(prefix)}"
    is PredicateExpr.HaveSimpleNameContaining -> "have simple name ${not(expected)}containing ${quoted(infix)}"
    is PredicateExpr.HaveFullyQualifiedName -> "${doNot(expected)}have fully qualified name ${quoted(name)}"
    is PredicateExpr.HaveNameMatching -> "have name ${not(expected)}matching ${quoted(pattern)}"
    is PredicateExpr.HavePosition -> "are ${not(expected)}${position.archUnitText}"
    is PredicateExpr.HaveVisibility -> "are ${not(expected)}${visibility.archUnitText}"
    is PredicateExpr.HaveModifier -> "${doNot(expected)}have modifier ${modifier.name}"
    is PredicateExpr.AreAnnotations -> "are ${not(expected)}annotations"
    is PredicateExpr.AreAssignableFrom -> "are ${not(expected)}assignable from $qualifiedName"
    is PredicateExpr.AreInterfaces -> "are ${not(expected)}interfaces"
    is PredicateExpr.AreEnums -> "are ${not(expected)}enums"
    is PredicateExpr.AreRecords -> "are ${not(expected)}records"
    is PredicateExpr.And -> archUnitJoined(left.archUnitText(), "and", right.archUnitText())
    is PredicateExpr.Or -> archUnitJoined(left.archUnitText(), "or", right.archUnitText())
}

/**
 * ArchUnit's wording of this class condition, as it follows `should`; a condition joined by `andShould()` or `orShould()`
 * repeats `should`. `null` when the oracle does not pin it.
 */
internal fun ConditionExpr.archUnitText(): String? = when (this) {
    is ConditionExpr.Leaf -> null
    is ConditionExpr.BeAnnotatedWith -> "${notBe(required)} annotated with ${annotationName(qualifiedName)}"
    is ConditionExpr.ResideInPackages -> resideIn(patterns, packageList)
    is ConditionExpr.ResideOutsideOfPackages -> resideOutsideOf(patterns, packageList)
    is ConditionExpr.HaveSimpleNameEndingWith -> "have simple name ${not(required)}ending with ${quoted(suffix)}"
    is ConditionExpr.HaveSimpleName -> "${not(required)}have simple name ${quoted(name)}"
    is ConditionExpr.HaveSimpleNameStartingWith -> "have simple name ${not(required)}starting with ${quoted(prefix)}"
    is ConditionExpr.HaveSimpleNameContaining -> "have simple name ${not(required)}containing ${quoted(infix)}"
    is ConditionExpr.HaveFullyQualifiedName -> "${not(required)}have fully qualified name ${quoted(name)}"
    is ConditionExpr.HaveNameMatching -> "have name ${not(required)}matching ${quoted(pattern)}"
    is ConditionExpr.HavePosition -> "${notBe(required)} ${position.archUnitText}"
    is ConditionExpr.HaveVisibility -> "${notBe(required)} ${visibility.archUnitText}"
    is ConditionExpr.BeInterfaces -> "${notBe(required)} interfaces"
    is ConditionExpr.BeEnums -> "${notBe(required)} enums"
    is ConditionExpr.BeRecords -> "${notBe(required)} records"
    is ConditionExpr.HaveModifier -> "${not(required)}have modifier ${modifier.name}"
    is ConditionExpr.BeMetaAnnotatedWith -> "${notBe(required)} meta-annotated with ${annotationName(qualifiedName)}"
    is ConditionExpr.BeAssignableTo -> "${notBe(required)} assignable to $qualifiedName"
    is ConditionExpr.BeAssignableFrom -> "${notBe(required)} assignable from $qualifiedName"
    is ConditionExpr.Implement -> "${not(required)}implement $qualifiedName"
    is ConditionExpr.AccessField -> "access field ${archUnitSimpleName(ownerQualifiedName)}.$fieldName"
    is ConditionExpr.CallMethod -> archUnitCodeUnit(ownerQualifiedName, methodName, parameterTypeQualifiedNames)?.let { "call method $it" }
    is ConditionExpr.CallConstructor -> archUnitCodeUnit(ownerQualifiedName, CONSTRUCTOR_NAME, parameterTypeQualifiedNames)
        ?.let { "call constructor $it" }
    is ConditionExpr.Dependency -> target.archUnitText()?.let { target ->
        when (kind) {
            DependencyKind.DEPEND_ON -> when (mode) {
                DependencyMode.ANY -> "depend on classes that $target"
                DependencyMode.ONLY -> "only depend on classes that $target"
            }
            DependencyKind.ACCESS -> when (mode) {
                DependencyMode.ANY -> "access classes that $target"
                DependencyMode.ONLY -> "only access classes that $target"
            }
        }
    }
    is ConditionExpr.And -> archUnitJoined(left.archUnitText(), "and should", right.archUnitText())
    is ConditionExpr.Or -> archUnitJoined(left.archUnitText(), "or should", right.archUnitText())
}

/** ArchUnit's wording of this member predicate, as it follows `methods that`; `null` when the oracle does not pin it. */
internal fun MemberPredicateExpr.archUnitText(): String? = when (this) {
    MemberPredicateExpr.All -> null
    is MemberPredicateExpr.IsAnnotatedWith ->
        "are ${not(required)}${if (metaAnnotated) "meta-annotated" else "annotated"} with ${annotationName(qualifiedName)}"
    is MemberPredicateExpr.DeclaredInClasses -> predicate.archUnitText()?.let { "are declared in classes that $it" }
    is MemberPredicateExpr.DeclaredIn -> "are ${not(required)}declared in $qualifiedName"
    is MemberPredicateExpr.HaveModifier -> "are ${not(required)}${modifier.replace('-', ' ')}"
    is MemberPredicateExpr.HaveName -> "${doNot(required)}have name ${quoted(name)}"
    is MemberPredicateExpr.HaveNameMatching -> "have name ${not(required)}matching ${quoted(pattern)}"
    is MemberPredicateExpr.HaveNameStartingWith -> "have name ${not(required)}starting with ${quoted(prefix)}"
    is MemberPredicateExpr.HaveNameContaining -> "have name ${not(required)}containing ${quoted(infix)}"
    is MemberPredicateExpr.HaveNameEndingWith -> "have name ${not(required)}ending with ${quoted(suffix)}"
    is MemberPredicateExpr.HaveRawReturnType -> "${doNot(required)}have raw return type $qualifiedName"
    // ArchUnit writes the class literal of an array type by its JVM name, such as `[Ljava.lang.String;`.
    is MemberPredicateExpr.HaveRawParameterTypes -> if (qualifiedNames.any { it.endsWith("[]") }) {
        null
    } else {
        "${doNot(required)}have raw parameter types [${qualifiedNames.joinToString()}]"
    }
    is MemberPredicateExpr.HaveRawType -> "${doNot(required)}have raw type $qualifiedName"
    is MemberPredicateExpr.And -> archUnitJoined(left.archUnitText(), "and", right.archUnitText())
    is MemberPredicateExpr.Or -> archUnitJoined(left.archUnitText(), "or", right.archUnitText())
}

/** ArchUnit's wording of this member condition, as it follows `should`; `null` when the oracle does not pin it. */
internal fun MemberConditionExpr.archUnitText(): String? = when (this) {
    MemberConditionExpr.BePrivate -> "be private"
    MemberConditionExpr.BeStatic -> "be static"
    is MemberConditionExpr.HaveRawReturnType -> "have raw return type $qualifiedName"
    is MemberConditionExpr.BeAnnotatedWith ->
        "${notBe(required)} ${if (metaAnnotated) "meta-annotated" else "annotated"} with ${annotationName(qualifiedName)}"
    is MemberConditionExpr.HaveModifier -> "${notBe(required)} ${modifier.replace('-', ' ')}"
    is MemberConditionExpr.HaveName -> "${not(required)}have name ${quoted(name)}"
    is MemberConditionExpr.HaveNameMatching -> "have name ${not(required)}matching ${quoted(pattern)}"
    is MemberConditionExpr.And -> archUnitJoined(left.archUnitText(), "and should", right.archUnitText())
    is MemberConditionExpr.Or -> archUnitJoined(left.archUnitText(), "or should", right.archUnitText())
}

/**
 * The simple name that ArchUnit derives from the class name [name] (`Formatters.ensureSimpleName`): the part after the
 * last `.` and the last `$`, from its first character that can start a Java identifier. For a class literal ArchUnit
 * reads `Class.getSimpleName()`, which is the same text for every class that a class literal can name.
 */
internal fun archUnitSimpleName(name: String): String {
    val candidate = name.substringAfterLast('.').substringAfterLast('$')
    val start = candidate.indexOfFirst(Character::isJavaIdentifierStart)
    return if (start < 0) "" else candidate.substring(start)
}

/**
 * `Owner.name(Parameter, ...)` with the simple names of `Formatters.formatMethodSimple`, or `null` for an array type,
 * whose class literal, such as `String[].class`, ArchUnit formats by its JVM name (`[Ljava.lang.String;`).
 */
private fun archUnitCodeUnit(
    ownerQualifiedName: String,
    name: String,
    parameterTypeQualifiedNames: List<String>,
): String? {
    if ((parameterTypeQualifiedNames + ownerQualifiedName).any { it.endsWith("[]") }) return null
    return "${archUnitSimpleName(ownerQualifiedName)}.$name(${parameterTypeQualifiedNames.joinToString { archUnitSimpleName(it) }})"
}

private fun annotationName(qualifiedName: String): String = "@${archUnitSimpleName(qualifiedName)}"

private fun resideIn(
    patterns: List<String>,
    packageList: Boolean,
): String = if (packageList) "reside in any package ${quotedList(patterns)}" else "reside in a package ${quoted(patterns.single())}"

private fun resideOutsideOf(
    patterns: List<String>,
    packageList: Boolean,
): String = if (packageList) "reside outside of packages ${quotedList(patterns)}" else "reside outside of package ${quoted(patterns.single())}"

private fun quoted(text: String): String = "'$text'"

private fun quotedList(texts: List<String>): String = texts.joinToString(prefix = "[", postfix = "]") { quoted(it) }

private fun not(expected: Boolean): String = if (expected) "" else "not "

private fun doNot(expected: Boolean): String = if (expected) "" else "do not "

private fun notBe(required: Boolean): String = if (required) "be" else "not be"

private fun archUnitJoined(
    left: String?,
    operator: String,
    right: String?,
): String? = if (left == null || right == null) null else "$left $operator $right"

private val ClassPosition.archUnitText: String
    get() = when (this) {
        ClassPosition.TOP_LEVEL -> "top level classes"
        ClassPosition.NESTED -> "nested classes"
        ClassPosition.MEMBER -> "member classes"
        ClassPosition.INNER -> "inner classes"
        ClassPosition.ANONYMOUS -> "anonymous classes"
        ClassPosition.LOCAL -> "local classes"
    }

private val ClassVisibility.archUnitText: String
    get() = when (this) {
        ClassVisibility.PUBLIC -> "public"
        ClassVisibility.PROTECTED -> "protected"
        ClassVisibility.PACKAGE_PRIVATE -> "package private"
        ClassVisibility.PRIVATE -> "private"
    }

private const val CONSTRUCTOR_NAME = "<init>"
