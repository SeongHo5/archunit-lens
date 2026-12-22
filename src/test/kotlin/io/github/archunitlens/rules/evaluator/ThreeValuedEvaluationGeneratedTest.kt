package io.github.archunitlens.rules.evaluator

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiMethod
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.ImportedClasses
import io.github.archunitlens.rules.MemberConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.MemberPredicateExpr
import io.github.archunitlens.rules.MemberSubjectKind
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.testing.CaseRandom
import io.github.archunitlens.testing.GeneratedCases
import io.github.archunitlens.unresolvedSourcePointer

/**
 * The evaluation never gives a definite verdict that an unknown fact could change.
 *
 * Generated `and`/`or` trees have leaves whose fact for the subject is true, false, or unknown. Whenever the evaluation
 * of a tree is definite, every replacement of its unknown leaves by true and false leaves, tried exhaustively, must
 * give the same result. The seams are the smallest that exist without PSI-free evaluation:
 * - class predicates: [ClassSubjectEvaluator.matchesPredicate], which returns the three-valued result;
 * - class rules of both polarities (`classes()` and `noClasses()`): [ClassSubjectEvaluator.matches] together with
 *   [ClassSubjectEvaluator.violations], which is what the inspection reports; a rule warns when both select the class and
 *   report a violation;
 * - member rules of both polarities (`methods()` and `noMethods()`): [MemberSubjectEvaluator.matches] and
 *   [MemberSubjectEvaluator.violations], whose declaring-class predicates go through the class evaluator.
 * `violations` maps an unknown condition to no violation, so for conditions only the definite verdict "violated" is
 * observable; a definite "satisfied" and an unknown result both give no warning. For class conditions,
 * [ClassSubjectEvaluator.conditionViolations] tells the two apart, and it is compared with the three-valued value of the tree.
 *
 * Leaves are calibrated against the subject class first (positive control), so a leaf whose fact changes cannot make
 * the invariant hold vacuously.
 *
 * The evaluators combine predicates strictly today (an unknown operand makes the result unknown), so every definite
 * selection comes from a tree without unknown leaves. A short-circuit added later must keep the invariant.
 */
class ThreeValuedEvaluationGeneratedTest : BasePlatformTestCase() {
    private lateinit var subjectClass: PsiClass
    private lateinit var subjectMethod: PsiMethod

    override fun setUp() {
        super.setUp()
        // `m` returns a type that does not resolve, so its raw return type is unknown; nothing named Missing exists.
        myFixture.addFileToProject(
            "com/example/Subject.java",
            "package com.example; public class Subject { public Unresolved m() { return null; } }",
        )
        subjectClass = checkNotNull(JavaPsiFacade.getInstance(project).findClass(SUBJECT, GlobalSearchScope.projectScope(project)))
        subjectMethod = subjectClass.methods.single()
    }

    fun testLeavesHaveTheirIntendedFacts() {
        val failures = buildList {
            CLASS_PREDICATE_LEAVES.forEach { (fact, leaves) ->
                leaves.forEach { leaf ->
                    val actual = ClassSubjectEvaluator.matchesPredicate(subjectClass, PACKAGE, leaf)
                    if (actual != fact.value) add("class predicate $leaf: $actual, intended ${fact.value}")
                }
            }
            CLASS_CONDITION_LEAVES.forEach { (fact, leaves) ->
                leaves.forEach { leaf ->
                    // Unknown and satisfied both give no violation; the negated leaf tells them apart.
                    val violated = classConditionViolated(leaf)
                    val negationViolated = classConditionViolated(negated(leaf))
                    if (violated != (fact == Fact.FALSE) || negationViolated != (fact == Fact.TRUE)) {
                        add("class condition $leaf: violated=$violated, negation violated=$negationViolated, intended $fact")
                    }
                }
            }
            MEMBER_CONDITION_LEAVES.forEach { (fact, leaves) ->
                leaves.forEach { leaf ->
                    val positive = memberWarns(MemberPredicateExpr.All, leaf, RulePolarity.POSITIVE)
                    val negative = memberWarns(MemberPredicateExpr.All, leaf, RulePolarity.NEGATIVE)
                    if (positive != (fact == Fact.FALSE) || negative != (fact == Fact.TRUE)) {
                        add("member condition $leaf: positive=$positive, negative=$negative, intended $fact")
                    }
                }
            }
            MEMBER_PREDICATE_LEAVES.forEach { (fact, leaves) ->
                leaves.forEach { leaf ->
                    val selected = MemberSubjectEvaluator.matches(memberRule(leaf, MemberConditionExpr.BePrivate, RulePolarity.POSITIVE), subjectMethod, PACKAGE)
                    if (selected != (fact == Fact.TRUE)) add("member predicate $leaf: selected=$selected, intended $fact")
                }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    fun testDefiniteClassPredicateResultsDoNotDependOnUnknownLeaves() {
        val cases = GeneratedCases.generate(SEED, CASES) { random, _ -> randomTree(random) }
        var definite = 0
        GeneratedCases.assertInvariant(
            "a definite class predicate result is the same for every replacement of its unknown leaves",
            SEED,
            cases,
            problemOf = { tree ->
                val result = ClassSubjectEvaluator.matchesPredicate(subjectClass, PACKAGE, tree.toPredicate())
                if (result != null) definite++
                result?.let { expected ->
                    tree.substitutions().firstOrNull { ClassSubjectEvaluator.matchesPredicate(subjectClass, PACKAGE, it.toPredicate()) != expected }
                        ?.let { "result $expected, but ${it.render()} gives ${!expected}" }
                }
            },
            shrinkCandidates = Tree::shrinkCandidates,
            render = Tree::render,
        )
        assertTrue("Too few definite results to test anything: $definite", definite > CASES / 10)
    }

    fun testClassRuleWarningsOfBothPolaritiesDoNotDependOnUnknownLeaves() {
        RulePolarity.entries.forEach { polarity ->
            val cases = GeneratedCases.generate(SEED + 1, CASES) { random, _ -> randomRulePart(random) to randomRulePart(random) }
            var warnings = 0
            GeneratedCases.assertInvariant(
                "a $polarity class rule that warns warns for every replacement of its unknown leaves",
                SEED + 1,
                cases,
                problemOf = { (predicate, condition) ->
                    if (!classWarns(predicate, condition, polarity)) {
                        null
                    } else {
                        warnings++
                        substitutionsOf(predicate, condition).firstOrNull { (p, c) -> !classWarns(p, c, polarity) }
                            ?.let { (p, c) -> "no warning for predicate ${p.render()}, condition ${c.render()}" }
                    }
                },
                shrinkCandidates = ::pairShrinkCandidates,
                render = { (predicate, condition) -> "predicate ${predicate.render()}, condition ${condition.render()}" },
            )
            assertTrue("$polarity: too few warnings to test anything: $warnings", warnings > CASES / 20)
        }
    }

    /**
     * A class condition has the three-valued value of its tree: `classes()` is violated when the value is false and
     * `noClasses()` when it is true, and an unknown value is a withheld verdict (`null`) in both. A side that is skipped
     * because the other side decides therefore never changes the verdict.
     */
    fun testClassConditionsOfBothPolaritiesHaveTheThreeValuedVerdictOfTheirTree() {
        val cases = GeneratedCases.generate(SEED + 4, CASES) { random, _ -> randomTree(random) }
        RulePolarity.entries.forEach { polarity ->
            val seen = mutableSetOf<Boolean?>()
            GeneratedCases.assertInvariant(
                "a $polarity class rule has the three-valued verdict of its condition",
                SEED + 4,
                cases,
                problemOf = { tree ->
                    val expected = tree.value()?.let { it == (polarity == RulePolarity.NEGATIVE) }
                    val violations = ClassSubjectEvaluator.conditionViolations(
                        classRule(PredicateExpr.All, tree.toCondition(), polarity),
                        subjectClass,
                        PACKAGE,
                        ClassHierarchySession(),
                        ImportedClasses.byPackage(AnalyzeScope.All),
                    )
                    val actual = violations?.isNotEmpty()
                    seen += actual
                    "violated $actual ($violations), but the tree gives $expected".takeIf { actual != expected }
                },
                shrinkCandidates = Tree::shrinkCandidates,
                render = Tree::render,
            )
            assertEquals("$polarity verdicts", setOf(true, false, null), seen)
        }
    }

    fun testMemberRuleWarningsOfBothPolaritiesDoNotDependOnUnknownLeaves() {
        RulePolarity.entries.forEachIndexed { offset, polarity ->
            val seed = SEED + 2 + offset
            val cases = GeneratedCases.generate(seed, CASES) { random, _ -> randomRulePart(random) to randomRulePart(random) }
            var warnings = 0
            GeneratedCases.assertInvariant(
                "a $polarity member rule that warns warns for every replacement of its unknown leaves",
                seed,
                cases,
                problemOf = { (predicate, condition) ->
                    if (!memberWarns(predicate.toMemberPredicate(), condition.toMemberCondition(), polarity)) {
                        null
                    } else {
                        warnings++
                        substitutionsOf(predicate, condition)
                            .firstOrNull { (p, c) -> !memberWarns(p.toMemberPredicate(), c.toMemberCondition(), polarity) }
                            ?.let { (p, c) -> "no warning for predicate ${p.render()}, condition ${c.render()}" }
                    }
                },
                shrinkCandidates = ::pairShrinkCandidates,
                render = { (predicate, condition) -> "predicate ${predicate.render()}, condition ${condition.render()}" },
            )
            assertTrue("$polarity: too few warnings to test anything: $warnings", warnings > CASES / 20)
        }
    }

    private fun classRule(
        predicate: PredicateExpr,
        condition: ConditionExpr,
        polarity: RulePolarity = RulePolarity.POSITIVE,
    ) = ClassConventionRule(
        id = RuleId(null, RuleMemberKind.FIELD, "generated"),
        predicate = predicate,
        condition = condition,
        sourcePointer = unresolvedSourcePointer(),
        analyzeScope = AnalyzeScope.All,
        polarity = polarity,
    )

    private fun classConditionViolated(condition: ConditionExpr): Boolean = ClassSubjectEvaluator.violations(classRule(PredicateExpr.All, condition), subjectClass, PACKAGE).isNotEmpty()

    /** The leaf with the opposite requirement. */
    private fun negated(leaf: ConditionExpr): ConditionExpr = when (leaf) {
        is ConditionExpr.BeInterfaces -> leaf.copy(required = !leaf.required)
        is ConditionExpr.BeEnums -> leaf.copy(required = !leaf.required)
        is ConditionExpr.BeRecords -> leaf.copy(required = !leaf.required)
        is ConditionExpr.BeAssignableTo -> leaf.copy(required = !leaf.required)
        is ConditionExpr.Implement -> leaf.copy(required = !leaf.required)
        else -> error("No negation for $leaf")
    }

    private fun classWarns(predicate: Tree, condition: Tree, polarity: RulePolarity): Boolean {
        val rule = classRule(predicate.toPredicate(), condition.toCondition(), polarity)
        return ClassSubjectEvaluator.matches(rule, subjectClass, PACKAGE) && ClassSubjectEvaluator.violations(rule, subjectClass, PACKAGE).isNotEmpty()
    }

    private fun memberRule(predicate: MemberPredicateExpr, condition: MemberConditionExpr, polarity: RulePolarity) = MemberConventionRule(
        id = RuleId(null, RuleMemberKind.FIELD, "generated"),
        subject = MemberSubjectKind.Methods,
        predicate = predicate,
        condition = condition,
        polarity = polarity,
        sourcePointer = unresolvedSourcePointer(),
        analyzeScope = AnalyzeScope.All,
    )

    private fun memberWarns(predicate: MemberPredicateExpr, condition: MemberConditionExpr, polarity: RulePolarity): Boolean {
        val rule = memberRule(predicate, condition, polarity)
        return MemberSubjectEvaluator.matches(rule, subjectMethod, PACKAGE) && MemberSubjectEvaluator.violations(rule, subjectMethod).isNotEmpty()
    }

    private fun substitutionsOf(predicate: Tree, condition: Tree): Sequence<Pair<Tree, Tree>> = Tree.And(predicate, condition)
        .substitutions()
        .map { (it as Tree.And).let { substituted -> substituted.left to substituted.right } }

    private fun pairShrinkCandidates(pair: Pair<Tree, Tree>): List<Pair<Tree, Tree>> = pair.first.shrinkCandidates().map { it to pair.second } +
        pair.second.shrinkCandidates().map { pair.first to it }

    /** Fact of a leaf for the subject: [value] is what a three-valued evaluation of the leaf alone returns. */
    private enum class Fact(val value: Boolean?) { TRUE(true), FALSE(false), UNKNOWN(null) }

    /** An `and`/`or` tree over leaves that stand for a fact; [Leaf.variant] picks one of the leaves with that fact. */
    private sealed interface Tree {
        data class Leaf(val fact: Fact, val variant: Int) : Tree
        data class And(val left: Tree, val right: Tree) : Tree
        data class Or(val left: Tree, val right: Tree) : Tree

        fun render(): String = when (this) {
            is Leaf -> "${fact.name.lowercase()}$variant"
            is And -> "(${left.render()} and ${right.render()})"
            is Or -> "(${left.render()} or ${right.render()})"
        }

        /** The three-valued value of the tree: a false side decides an `and`, and a true side decides an `or`. */
        fun value(): Boolean? = when (this) {
            is Leaf -> fact.value
            is And -> listOf(left.value(), right.value()).let { sides -> if (false in sides) false else true.takeUnless { null in sides } }
            is Or -> listOf(left.value(), right.value()).let { sides -> if (true in sides) true else false.takeUnless { null in sides } }
        }

        /** Every tree that replaces each unknown leaf by a true or a false leaf. */
        fun substitutions(): Sequence<Tree> = when (this) {
            is Leaf -> if (fact == Fact.UNKNOWN) sequenceOf(Leaf(Fact.TRUE, variant), Leaf(Fact.FALSE, variant)) else sequenceOf(this)
            is And -> left.substitutions().flatMap { l -> right.substitutions().map { r -> And(l, r) } }
            is Or -> left.substitutions().flatMap { l -> right.substitutions().map { r -> Or(l, r) } }
        }

        /** Strictly smaller trees: a subtree in place of its parent, or a subtree shrunk in place. */
        fun shrinkCandidates(): List<Tree> = when (this) {
            is Leaf -> emptyList()
            is And -> listOf(left, right) + left.shrinkCandidates().map { And(it, right) } + right.shrinkCandidates().map { And(left, it) }
            is Or -> listOf(left, right) + left.shrinkCandidates().map { Or(it, right) } + right.shrinkCandidates().map { Or(left, it) }
        }

        fun toPredicate(): PredicateExpr = when (this) {
            is Leaf -> CLASS_PREDICATE_LEAVES.getValue(fact).let { it[variant % it.size] }
            is And -> PredicateExpr.And(left.toPredicate(), right.toPredicate())
            is Or -> PredicateExpr.Or(left.toPredicate(), right.toPredicate())
        }

        fun toCondition(): ConditionExpr = when (this) {
            is Leaf -> CLASS_CONDITION_LEAVES.getValue(fact).let { it[variant % it.size] }
            is And -> ConditionExpr.And(left.toCondition(), right.toCondition())
            is Or -> ConditionExpr.Or(left.toCondition(), right.toCondition())
        }

        fun toMemberPredicate(): MemberPredicateExpr = when (this) {
            is Leaf -> MEMBER_PREDICATE_LEAVES.getValue(fact).let { it[variant % it.size] }
            is And -> MemberPredicateExpr.And(left.toMemberPredicate(), right.toMemberPredicate())
            is Or -> MemberPredicateExpr.Or(left.toMemberPredicate(), right.toMemberPredicate())
        }

        fun toMemberCondition(): MemberConditionExpr = when (this) {
            is Leaf -> MEMBER_CONDITION_LEAVES.getValue(fact).let { it[variant % it.size] }
            is And -> MemberConditionExpr.And(left.toMemberCondition(), right.toMemberCondition())
            is Or -> MemberConditionExpr.Or(left.toMemberCondition(), right.toMemberCondition())
        }
    }

    private companion object {
        const val SEED = 151_003L
        const val CASES = 400
        const val MAX_LEAVES = 6
        const val PACKAGE = "com.example"
        const val SUBJECT = "com.example.Subject"
        const val MISSING = "com.example.Missing"

        fun randomTree(
            random: CaseRandom,
            leaves: Int = 1 + random.nextInt(MAX_LEAVES),
            facts: List<Fact> = Fact.entries,
        ): Tree {
            if (leaves == 1) return Tree.Leaf(random.pick(facts), random.nextInt(LEAF_VARIANTS))
            val left = 1 + random.nextInt(leaves - 1)
            val leftTree = randomTree(random, left, facts)
            val rightTree = randomTree(random, leaves - left, facts)
            return if (random.chance(1, 2)) Tree.And(leftTree, rightTree) else Tree.Or(leftTree, rightTree)
        }

        /**
         * A predicate or condition of a generated rule. A rule warns only when both are definite, so these are smaller
         * and draw fewer unknown leaves than [randomTree] alone; otherwise too few rules warn to test anything.
         */
        fun randomRulePart(random: CaseRandom): Tree = randomTree(random, 1 + random.nextInt(MAX_RULE_PART_LEAVES), RULE_PART_FACTS)

        const val MAX_RULE_PART_LEAVES = 3
        val RULE_PART_FACTS = listOf(Fact.TRUE, Fact.TRUE, Fact.FALSE, Fact.FALSE, Fact.UNKNOWN)

        const val LEAF_VARIANTS = 3

        /** Leaves for the public, non-interface class [SUBJECT]; the negated unknown leaves cover `?.not()`. */
        val CLASS_PREDICATE_LEAVES: Map<Fact, List<PredicateExpr>> = mapOf(
            Fact.TRUE to listOf(PredicateExpr.All, PredicateExpr.AreInterfaces(expected = false), PredicateExpr.AreEnums(expected = false)),
            Fact.FALSE to listOf(PredicateExpr.AreInterfaces(expected = true), PredicateExpr.AreRecords(expected = true)),
            Fact.UNKNOWN to listOf(
                PredicateExpr.Leaf("unknown"),
                PredicateExpr.AreAssignableTo(MISSING, expected = true),
                PredicateExpr.AreAssignableTo(MISSING, expected = false),
            ),
        )

        val CLASS_CONDITION_LEAVES: Map<Fact, List<ConditionExpr>> = mapOf(
            Fact.TRUE to listOf(ConditionExpr.BeInterfaces(required = false), ConditionExpr.BeEnums(required = false)),
            Fact.FALSE to listOf(ConditionExpr.BeInterfaces(required = true), ConditionExpr.BeRecords(required = true)),
            Fact.UNKNOWN to listOf(
                ConditionExpr.Implement(MISSING, required = true),
                ConditionExpr.BeAssignableTo(MISSING, required = true),
                ConditionExpr.BeAssignableTo(MISSING, required = false),
            ),
        )

        /** Leaves for the public method `m` of [SUBJECT], whose return type does not resolve. */
        val MEMBER_CONDITION_LEAVES: Map<Fact, List<MemberConditionExpr>> = mapOf(
            Fact.TRUE to listOf(MemberConditionExpr.HaveName("m", required = true), MemberConditionExpr.HaveModifier("public", required = true)),
            Fact.FALSE to listOf(MemberConditionExpr.BePrivate, MemberConditionExpr.HaveName("m", required = false)),
            Fact.UNKNOWN to listOf(MemberConditionExpr.HaveRawReturnType(MISSING)),
        )

        val MEMBER_PREDICATE_LEAVES: Map<Fact, List<MemberPredicateExpr>> = mapOf(
            Fact.TRUE to listOf(MemberPredicateExpr.All, MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(expected = false))),
            Fact.FALSE to listOf(MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreInterfaces(expected = true))),
            Fact.UNKNOWN to listOf(
                MemberPredicateExpr.DeclaredInClasses(PredicateExpr.Leaf("unknown")),
                MemberPredicateExpr.DeclaredInClasses(PredicateExpr.AreAssignableTo(MISSING, expected = false)),
            ),
        )
    }
}
