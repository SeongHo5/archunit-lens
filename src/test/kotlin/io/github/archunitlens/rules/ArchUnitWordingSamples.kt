package io.github.archunitlens.rules

import io.github.archunitlens.unresolvedSourcePointer
import java.lang.reflect.Modifier

/**
 * Samples of every form of every rule IR node that the parser builds, for the ArchUnit wording of `RuleDslText.kt`, and the key that tells the
 * forms apart: the node type with its flags (`expected`, `required`, `packageList`, `metaAnnotated`, ...), its class
 * position or visibility, the kind and mode of a dependency condition, and the modifier of a member modifier condition,
 * but not its other arguments, which ArchUnit writes as they are. The target of a dependency condition is a node of its
 * own. A form whose sample has wording ([wordedKeys]) must be pinned by a rule of the ArchUnit oracle
 * ([keysOf]), which `ArchUnitOracleDifferentialTest` checks.
 */
internal object ArchUnitWordingSamples {
    private const val TYPE = "com.example.Marker"
    private const val DESCRIBED_AS = "describedAs"

    val predicates: List<PredicateExpr> = buildList {
        add(PredicateExpr.All)
        add(PredicateExpr.Leaf("customPredicate"))
        add(PredicateExpr.AreAnnotatedWith(TYPE))
        add(PredicateExpr.AreNotAnnotatedWith(TYPE))
        add(PredicateExpr.HaveSimpleNameEndingWith("Service"))
        add(PredicateExpr.HaveSimpleNameNotEndingWith("Service"))
        listOf(true, false).forEach { flag ->
            add(PredicateExpr.AreMetaAnnotatedWith(TYPE, flag))
            add(PredicateExpr.AreAssignableTo(TYPE, flag))
            add(PredicateExpr.Implement(TYPE, flag))
            add(PredicateExpr.ResideInPackages(listOf("..a.."), packageList = flag))
            add(PredicateExpr.ResideOutsideOfPackages(listOf("..a.."), packageList = flag))
            add(PredicateExpr.HaveSimpleName("Order", flag))
            add(PredicateExpr.HaveSimpleNameStartingWith("Order", flag))
            add(PredicateExpr.HaveSimpleNameContaining("Order", flag))
            add(PredicateExpr.HaveFullyQualifiedName("com.example.Order", flag))
            add(PredicateExpr.HaveNameMatching(".*Order", flag))
            ClassPosition.entries.forEach { add(PredicateExpr.HavePosition(it, flag)) }
            ClassVisibility.entries.forEach { add(PredicateExpr.HaveVisibility(it, flag)) }
            add(PredicateExpr.HaveModifier(ClassModifier.FINAL, flag))
            add(PredicateExpr.AreAnnotations(flag))
            add(PredicateExpr.AreAssignableFrom(TYPE, flag))
            add(PredicateExpr.AreInterfaces(flag))
            add(PredicateExpr.AreEnums(flag))
            add(PredicateExpr.AreRecords(flag))
        }
        add(PredicateExpr.And(PredicateExpr.AreInterfaces(true), PredicateExpr.AreEnums(true)))
        add(PredicateExpr.Or(PredicateExpr.AreInterfaces(true), PredicateExpr.AreEnums(true)))
    }

    val conditions: List<ConditionExpr> = buildList {
        add(ConditionExpr.Leaf("customCondition"))
        listOf(true, false).forEach { flag ->
            add(ConditionExpr.BeAnnotatedWith(TYPE, flag))
            add(ConditionExpr.ResideInPackages(listOf("..a.."), packageList = flag))
            add(ConditionExpr.ResideOutsideOfPackages(listOf("..a.."), packageList = flag))
            add(ConditionExpr.HaveSimpleNameEndingWith("Service", flag))
            add(ConditionExpr.HaveSimpleName("Order", flag))
            add(ConditionExpr.HaveSimpleNameStartingWith("Order", flag))
            add(ConditionExpr.HaveSimpleNameContaining("Order", flag))
            add(ConditionExpr.HaveFullyQualifiedName("com.example.Order", flag))
            add(ConditionExpr.HaveNameMatching(".*Order", flag))
            ClassPosition.entries.forEach { add(ConditionExpr.HavePosition(it, flag)) }
            ClassVisibility.entries.forEach { add(ConditionExpr.HaveVisibility(it, flag)) }
            add(ConditionExpr.BeInterfaces(flag))
            add(ConditionExpr.BeEnums(flag))
            add(ConditionExpr.BeRecords(flag))
            add(ConditionExpr.HaveModifier(ClassModifier.FINAL, flag))
            add(ConditionExpr.BeMetaAnnotatedWith(TYPE, flag))
            add(ConditionExpr.BeAssignableTo(TYPE, flag))
            add(ConditionExpr.BeAssignableFrom(TYPE, flag))
            add(ConditionExpr.Implement(TYPE, flag))
        }
        // The target is a class predicate, whose forms are the predicate samples.
        DependencyKind.entries.forEach { kind ->
            DependencyMode.entries.forEach { mode -> add(ConditionExpr.Dependency(kind, mode, PredicateExpr.AreInterfaces(true))) }
        }
        add(ConditionExpr.AccessField("com.example.Util", "counter"))
        add(ConditionExpr.CallMethod("com.example.Util", "reset", listOf("java.lang.String", "int")))
        add(ConditionExpr.CallConstructor("com.example.Util", emptyList()))
        add(ConditionExpr.And(ConditionExpr.BeInterfaces(true), ConditionExpr.BeEnums(true)))
        add(ConditionExpr.Or(ConditionExpr.BeInterfaces(true), ConditionExpr.BeEnums(true)))
    }

    val memberPredicates: List<MemberPredicateExpr> = buildList {
        add(MemberPredicateExpr.All)
        listOf(true, false).forEach { required ->
            listOf(true, false).forEach { add(MemberPredicateExpr.IsAnnotatedWith(TYPE, metaAnnotated = it, required = required)) }
            listOf("public", "protected", "package-private", "private", "static", "final").forEach { add(MemberPredicateExpr.HaveModifier(it, required)) }
            add(MemberPredicateExpr.HaveName("id", required))
            add(MemberPredicateExpr.HaveNameMatching("get.*", required))
            add(MemberPredicateExpr.HaveNameStartingWith("get", required))
            add(MemberPredicateExpr.HaveNameContaining("et", required))
            add(MemberPredicateExpr.HaveNameEndingWith("Id", required))
            add(MemberPredicateExpr.HaveRawReturnType(TYPE, required))
            add(MemberPredicateExpr.HaveRawParameterTypes(listOf(TYPE, "int"), required))
            add(MemberPredicateExpr.HaveRawType(TYPE, required))
            add(MemberPredicateExpr.DeclaredIn(TYPE, required))
        }
        add(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(true)))
        add(MemberPredicateExpr.And(MemberPredicateExpr.IsAnnotatedWith(TYPE, false), MemberPredicateExpr.IsAnnotatedWith(TYPE, true)))
        add(MemberPredicateExpr.Or(MemberPredicateExpr.IsAnnotatedWith(TYPE, false), MemberPredicateExpr.IsAnnotatedWith(TYPE, true)))
    }

    val memberConditions: List<MemberConditionExpr> = buildList {
        add(MemberConditionExpr.BePrivate)
        add(MemberConditionExpr.BeStatic)
        add(MemberConditionExpr.HaveRawReturnType(TYPE))
        listOf(true, false).forEach { required ->
            listOf(true, false).forEach { add(MemberConditionExpr.BeAnnotatedWith(TYPE, metaAnnotated = it, required = required)) }
            listOf("public", "protected", "package-private", "private", "static", "final").forEach { add(MemberConditionExpr.HaveModifier(it, required)) }
            add(MemberConditionExpr.HaveName("id", required))
        }
        // The parser builds no `haveNameNotMatching` member condition.
        listOf(true, false).forEach { add(MemberConditionExpr.HaveNameMatching("get.*", required = it)) }
        add(MemberConditionExpr.And(MemberConditionExpr.BePrivate, MemberConditionExpr.BeStatic))
        add(MemberConditionExpr.Or(MemberConditionExpr.BePrivate, MemberConditionExpr.BeStatic))
    }

    /** One rule per frame of ArchUnit's rule description that the parser builds, each with worded nodes only. */
    val frames: List<LiveArchRule> = buildList {
        val id = RuleId(null, RuleMemberKind.FIELD, "rule")
        val pointer = unresolvedSourcePointer()
        RulePolarity.entries.forEach { polarity ->
            listOf(PredicateExpr.All, PredicateExpr.AreInterfaces(true)).forEach { predicate ->
                add(ClassConventionRule(id, predicate, ConditionExpr.BeEnums(true), pointer, polarity = polarity))
            }
            val name = "com.example.Order"
            val named = PredicateExpr.HaveFullyQualifiedName(name, expected = true)
            add(ClassConventionRule(id, named, ConditionExpr.BeEnums(true), pointer, polarity = polarity, singleClassName = name))
        }
        MEMBER_ENTRY_POINTS.forEach { entryPoint ->
            listOf(MemberPredicateExpr.All, MemberPredicateExpr.IsAnnotatedWith(TYPE, false)).forEach { predicate ->
                add(MemberConventionRule(id, entryPoint.subject, predicate, MemberConditionExpr.BePrivate, entryPoint.polarity, pointer))
            }
        }
    }

    /** The keys of every sample form that has ArchUnit wording, of every frame, and of a description replaced by `as(...)`. */
    fun wordedKeys(): Set<String> = buildSet {
        predicates.filter { it.archUnitText() != null }.mapTo(this, ::key)
        conditions.filter { it.archUnitText() != null }.mapTo(this, ::key)
        memberPredicates.filter { it.archUnitText() != null }.mapTo(this, ::key)
        memberConditions.filter { it.archUnitText() != null }.mapTo(this, ::key)
        frames.filter { it.archUnitDescription() != null }.mapTo(this, ::frameKey)
        add(DESCRIBED_AS)
    }

    /**
     * The keys of the frame of [rule] and of every node of its predicate and condition, or only [DESCRIBED_AS] when the
     * text of `as(...)` replaces its description, which then does not read the nodes.
     */
    fun keysOf(rule: LiveArchRule): Set<String> = buildSet {
        if (rule.describedAs != null) return setOf(DESCRIBED_AS)
        add(frameKey(rule))
        when (rule) {
            is ClassConventionRule -> {
                // The frame of a rule of one class has the name of the class in place of the predicate.
                if (rule.singleClassName == null) nodes(rule.predicate).mapTo(this, ::key)
                nodes(rule.condition).mapTo(this, ::key)
            }
            is MemberConventionRule -> {
                nodes(rule.predicate).mapTo(this, ::key)
                nodes(rule.condition).mapTo(this, ::key)
            }
            // A layer rule has no nodes; ArchUnitOracleDifferentialTest checks which DSL methods its description pins.
            is LayerConventionRule -> Unit
        }
    }

    fun key(node: Any): String {
        val flags = node.javaClass.declaredFields
            .filterNot { Modifier.isStatic(it.modifiers) }
            .filter { field ->
                field.type == Boolean::class.javaPrimitiveType ||
                    field.type == ClassPosition::class.java ||
                    field.type == ClassVisibility::class.java ||
                    field.type == DependencyKind::class.java ||
                    field.type == DependencyMode::class.java ||
                    (node is MemberConditionExpr.HaveModifier && field.name == "modifier") ||
                    (node is MemberPredicateExpr.HaveModifier && field.name == "modifier")
            }
            .sortedBy { it.name }
            .joinToString { field ->
                field.isAccessible = true
                "${field.name}=${field.get(node)}"
            }
        return "${node.javaClass.name.substringAfterLast('.')}($flags)"
    }

    private fun frameKey(rule: LiveArchRule): String = when (rule) {
        is ClassConventionRule -> when (rule.singleClassName) {
            null -> "frame(classes, ${rule.polarity}, that=${rule.predicate != PredicateExpr.All})"
            else -> "frame(single class, ${rule.polarity})"
        }
        is MemberConventionRule -> "frame(${rule.subject}, ${rule.polarity}, that=${rule.predicate != MemberPredicateExpr.All})"
        is LayerConventionRule -> "frame(layers)"
    }

    private fun nodes(predicate: PredicateExpr): List<PredicateExpr> = listOf(predicate) + when (predicate) {
        is PredicateExpr.And -> nodes(predicate.left) + nodes(predicate.right)
        is PredicateExpr.Or -> nodes(predicate.left) + nodes(predicate.right)
        else -> emptyList()
    }

    private fun nodes(condition: ConditionExpr): List<Any> = listOf(condition) + when (condition) {
        is ConditionExpr.And -> nodes(condition.left) + nodes(condition.right)
        is ConditionExpr.Or -> nodes(condition.left) + nodes(condition.right)
        is ConditionExpr.Dependency -> nodes(condition.target)
        else -> emptyList()
    }

    private fun nodes(predicate: MemberPredicateExpr): List<Any> = listOf(predicate) + when (predicate) {
        is MemberPredicateExpr.And -> nodes(predicate.left) + nodes(predicate.right)
        is MemberPredicateExpr.Or -> nodes(predicate.left) + nodes(predicate.right)
        is MemberPredicateExpr.DeclaredInClasses -> nodes(predicate.predicate)
        else -> emptyList()
    }

    private fun nodes(condition: MemberConditionExpr): List<MemberConditionExpr> = listOf(condition) + when (condition) {
        is MemberConditionExpr.And -> nodes(condition.left) + nodes(condition.right)
        is MemberConditionExpr.Or -> nodes(condition.left) + nodes(condition.right)
        else -> emptyList()
    }
}
