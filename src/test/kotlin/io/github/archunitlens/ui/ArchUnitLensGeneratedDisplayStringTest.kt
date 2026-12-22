package io.github.archunitlens.ui

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiMember
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ArchUnitViolation
import io.github.archunitlens.inspections.detailMessage
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleScanMetrics
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.LayerConventionRule
import io.github.archunitlens.rules.LiveArchRule
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.rules.asCodeAccessRule
import io.github.archunitlens.rules.dslText
import io.github.archunitlens.rules.evaluator.MemberConditionViolation
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.testing.CaseRandom
import io.github.archunitlens.testing.GeneratedCases
import java.nio.file.Path

/**
 * Every place that renders a rule node as text renders the DSL notation of its calls, composed as `(left AND right)`
 * and `(left OR right)` in source order, except for the rows of `src/test/testData/displayStrings/known-differences.txt`.
 * So two places render the same node identically unless a row says otherwise.
 *
 * The places, by the site names of that file:
 * - `formatter`: the Rule Overview renders the typed predicate and condition of class rules and code-access rules;
 * - `descriptor-member`: the parser stores strings in the descriptor of member rules, which the Rule Overview shows
 *   unchanged;
 * - `evaluator`: the warning of a satisfied `noMethods()` condition names the condition.
 * The other warning texts name facts of the violation (a suffix, an annotation, a package list), and the quick fix
 * names show a suffix, an annotation, a binary name, or the rule name; none of them renders a node. A code-access
 * warning names the accessed target, which must be the argument the Rule Overview shows for that leaf.
 *
 * Leaves come from the parser's leaf tables: every name is tried with a set of arguments, and the ones the parser turns
 * into a live rule form the catalogue. Generated rules combine catalogue leaves.
 */
class ArchUnitLensGeneratedDisplayStringTest : BasePlatformTestCase() {
    private lateinit var differences: List<DisplayDifference>
    private val exercised = mutableSetOf<DisplayDifference>()
    private var rulesFiles = 0
    private val evaluatorReached = mutableSetOf<String>()

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.addFileToProject("com/example/Marker.java", "package com.example; public @interface Marker {}")
        myFixture.addFileToProject("com/example/Annot.java", "package com.example; @com.example.Marker public @interface Annot {}")
        myFixture.addFileToProject("com/example/Base.java", "package com.example; public class Base { public int f; public Base() {} public void run(int times) {} }")
        myFixture.addFileToProject("com/example/Iface.java", "package com.example; public interface Iface {}")
        myFixture.addFileToProject("com/example/Dto.java", "package com.example; public class Dto {}")
        myFixture.addFileToProject("com/example/Subjects.java", SUBJECTS)
        differences = Path.of(DIFFERENCES_FILE).toFile().readLines()
            .filterNot { it.isBlank() || it.startsWith("#") }
            .map { line ->
                val fields = line.split('|').map(String::trim)
                require(fields.size == 4 && fields.none(String::isEmpty)) { "$DIFFERENCES_FILE: malformed row: $line" }
                DisplayDifference(fields[0], fields[1], fields[2], fields[3])
            }
    }

    fun testRuleNodesRenderTheSameTextEverywhere() {
        val catalogue = catalogue()
        assertCatalogueCoversTheLeafTables(catalogue)
        // The generated cases come first; the fixed shapes after them make sure that every site is reached.
        val chains = GeneratedCases.generate(SEED, CASES) { random, _ -> randomChain(random, catalogue) } +
            exactHandlerChains(catalogue) +
            catalogue.getValue(Position.MEMBER_CONDITION).map { GeneratedChain("noMethods", null, Clause(listOf(it), emptyList())) }
        val outcomes = renderingProblems(chains)
        val live = outcomes.count { it != NOT_LIVE }
        assertTrue("Only $live of ${chains.size} generated rules are live", live > chains.size / 2)
        GeneratedCases.assertInvariant(
            "every place renders a rule node in the DSL notation, apart from the known differences",
            SEED,
            chains,
            problemOf = { renderingProblems(listOf(it)).single()?.takeUnless { problem -> problem == NOT_LIVE } },
            shrinkCandidates = GeneratedChain::shrinkCandidates,
            render = GeneratedChain::source,
            problems = outcomes.map { it?.takeUnless { problem -> problem == NOT_LIVE } },
        )
        val unused = differences - exercised
        assertTrue("Known differences that no generated rule exercised: $unused", unused.isEmpty())
        val unreached = catalogue.getValue(Position.MEMBER_CONDITION).map { it.name }.toSet() - evaluatorReached
        assertTrue("No member of Subjects satisfies these conditions, so their warning text was not checked: $unreached", unreached.isEmpty())
    }

    fun testCodeAccessWarningsNameTheTargetTheRuleOverviewShows() {
        val chains = GeneratedCases.generate(SEED + 1, CODE_ACCESS_CASES) { random, _ ->
            List(1 + random.nextInt(MAX_LEAVES)) { random.pick(CODE_ACCESS_LEAVES) to random.pick(listOf("andShould", "orShould")) }
        }
        val file = rulesFile(
            chains.map { leaves -> "noClasses().should()." + leaves.mapIndexed { i, (leaf, op) -> if (i == 0) leaf else "$op().$leaf" }.joinToString(".") },
        )
        val failures = ArchRuleSourceFinder.findInFile(file).mapNotNull { source ->
            val discovered = ArchRuleParser.discover(source) ?: return@mapNotNull "${source.ruleName}: not discovered"
            val rule = discovered.liveRule.asCodeAccessRule ?: return@mapNotNull "${source.ruleName}: not live: ${discovered.descriptor.supportStatus}"
            val overview = overviewLines(discovered).second
            codeAccessLeaves(rule.condition).firstNotNullOfOrNull { leaf ->
                val (shown, violation) = when (leaf) {
                    is ConditionExpr.AccessField -> "accessField" to ArchUnitViolation.ForbiddenFieldAccess(rule, leaf)
                    is ConditionExpr.CallMethod -> "callMethod" to ArchUnitViolation.ForbiddenMethodCall(rule, leaf)
                    is ConditionExpr.CallConstructor -> "callConstructor" to ArchUnitViolation.ForbiddenConstructorCall(rule, leaf)
                    else -> error("Not a code-access leaf: $leaf")
                }
                val target = Regex("""${Regex.escape(shown)}\(((?:[^()]|\([^()]*\))*)\)""").findAll(overview).map { it.groupValues[1] }.toList()
                val message = violation.detailMessage()
                "${source.ruleName}: warning '$message' names none of the targets $target of '$overview'"
                    .takeIf { target.none { message.contains("'$it'") } }
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** One place renders a DSL notation as [rendered] instead; `{args}` stands for the arguments. */
    private data class DisplayDifference(val site: String, val notation: String, val rendered: String, val reason: String)

    private enum class Position(val leafNames: Set<String>, val template: String) {
        CLASS_PREDICATE(ArchRuleParser.CLASS_PREDICATE_LEAF_NAMES, "classes().that().%s.should().beInterfaces()"),
        CLASS_CONDITION(ArchRuleParser.CLASS_CONDITION_LEAF_NAMES, "classes().should().%s"),
        MEMBER_PREDICATE(ArchRuleParser.MEMBER_PREDICATE_LEAF_NAMES, "noMethods().that().%s.should().beStatic()"),
        DECLARING_CLASS_PREDICATE(
            ArchRuleParser.MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES,
            "noMethods().that().areDeclaredInClassesThat().%s.should().beStatic()",
        ),
        MEMBER_CONDITION(ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES, "noMethods().should().%s"),
    }

    /** A leaf call as written in Java, with its method name and the DSL notation of its arguments. */
    private data class Leaf(val name: String, val javaArguments: String, val arguments: String?) {
        val java: String get() = "$name($javaArguments)"
    }

    /** Leaves combined by operators; [leaves] and [operators] alternate, starting and ending with a leaf. */
    private data class Clause(val leaves: List<Leaf>, val operators: List<String>) {
        fun java(): String = leaves.mapIndexed { index, leaf -> if (index == 0) leaf.java else "${operators[index - 1]}().${leaf.java}" }.joinToString(".")

        fun withoutLeaf(index: Int): Clause = Clause(
            leaves.filterIndexed { i, _ -> i != index },
            operators.filterIndexed { i, _ -> i != (if (index == 0) 0 else index - 1) },
        )
    }

    /** A generated rule: [entryPoint], an optional `that()` [predicate], and the `should()` [condition]. */
    private data class GeneratedChain(val entryPoint: String, val predicate: Clause?, val condition: Clause, val declaringClass: Boolean = false) {
        val source: String
            get() = "$entryPoint()" +
                (predicate?.let { ".that()." + (if (declaringClass) "areDeclaredInClassesThat()." else "") + it.java() } ?: "") +
                ".should()." + condition.java()

        fun shrinkCandidates(): List<GeneratedChain> = condition.leaves.indices.filter { condition.leaves.size > 1 }.map { copy(condition = condition.withoutLeaf(it)) } +
            predicate?.leaves?.indices?.filter { predicate.leaves.size > 1 }?.map { copy(predicate = predicate.withoutLeaf(it)) }.orEmpty()
    }

    /**
     * Every leaf name of the parser's tables is in the catalogue, unless [CATALOGUE_EXCLUSIONS] says why no argument
     * candidate fits it; an exclusion of a leaf that is in the catalogue is stale.
     */
    private fun assertCatalogueCoversTheLeafTables(catalogue: Map<Position, List<Leaf>>) {
        val failures = Position.entries.flatMap { position ->
            val found = catalogue.getValue(position).map { it.name }.toSet()
            val excluded = CATALOGUE_EXCLUSIONS[position].orEmpty().keys
            (position.leafNames - found - excluded).map { "$position $it: no argument candidate makes it live; add a candidate or an exclusion" } +
                (excluded intersect found).map { "$position $it: excluded, but in the catalogue; delete the exclusion" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    /** Tries every leaf name of every position with every candidate argument and keeps what becomes a live rule. */
    private fun catalogue(): Map<Position, List<Leaf>> {
        val candidates = Position.entries.flatMap { position ->
            position.leafNames.sorted().flatMap { name -> ARGUMENT_CANDIDATES.map { (java, notation) -> position to Leaf(name, java, notation) } }
        }
        val file = rulesFile(candidates.map { (position, leaf) -> position.template.format(leaf.java) })
        val discovered = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to ArchRuleParser.discover(it) }
        return candidates.withIndex()
            .filter { (index, candidate) -> discovered[ruleName(index)]?.liveRule?.let { candidate.first.accepts(it) } == true }
            .groupBy({ it.value.first }, { it.value.second })
            .let { found -> Position.entries.associateWith { found[it].orEmpty() } }
    }

    private fun Position.accepts(rule: LiveArchRule): Boolean = when (this) {
        Position.CLASS_PREDICATE, Position.CLASS_CONDITION -> rule is ClassConventionRule
        else -> rule is MemberConventionRule
    }

    private fun randomChain(random: CaseRandom, catalogue: Map<Position, List<Leaf>>): GeneratedChain = if (random.chance(1, 2)) {
        GeneratedChain(
            entryPoint = "classes",
            predicate = if (random.chance(3, 4)) clause(random, catalogue.getValue(Position.CLASS_PREDICATE), listOf("and", "or")) else null,
            condition = clause(random, catalogue.getValue(Position.CLASS_CONDITION), listOf("andShould")),
        )
    } else {
        val declaringClass = random.chance(1, 3)
        GeneratedChain(
            entryPoint = "noMethods",
            predicate = when {
                declaringClass -> Clause(listOf(random.pick(catalogue.getValue(Position.DECLARING_CLASS_PREDICATE))), emptyList())
                random.chance(1, 2) -> clause(random, catalogue.getValue(Position.MEMBER_PREDICATE), listOf("and", "or"))
                else -> null
            },
            condition = clause(random, catalogue.getValue(Position.MEMBER_CONDITION), listOf("andShould", "orShould")),
            declaringClass = declaringClass,
        )
    }

    private fun clause(random: CaseRandom, leaves: List<Leaf>, operators: List<String>): Clause {
        val count = 1 + random.nextInt(MAX_LEAVES)
        return Clause(List(count) { random.pick(leaves) }, List(count - 1) { random.pick(operators) })
    }

    /**
     * The fixed rule shapes that exact handlers once owned and that are class or member conventions now, with catalogue
     * arguments, so the sites they reach stay checked whatever the random cases pick.
     */
    private fun exactHandlerChains(catalogue: Map<Position, List<Leaf>>): List<GeneratedChain> {
        fun leaf(position: Position, name: String) = catalogue.getValue(position).filter { it.name == name }
        return leaf(Position.CLASS_PREDICATE, "resideInAPackage").flatMap { pack ->
            leaf(Position.CLASS_CONDITION, "haveSimpleNameEndingWith").map { GeneratedChain("classes", Clause(listOf(pack), emptyList()), Clause(listOf(it), emptyList())) } +
                leaf(Position.CLASS_CONDITION, "beAnnotatedWith").map { GeneratedChain("noClasses", Clause(listOf(pack), emptyList()), Clause(listOf(it), emptyList())) }
        } + leaf(Position.CLASS_PREDICATE, "areAnnotatedWith").flatMap { annotated ->
            leaf(Position.CLASS_CONDITION, "notBeAnnotatedWith").map { GeneratedChain("classes", Clause(listOf(annotated), emptyList()), Clause(listOf(it), emptyList())) }
        } + leaf(Position.CLASS_CONDITION, "notBeMetaAnnotatedWith").flatMap { meta ->
            leaf(Position.CLASS_PREDICATE, "areInterfaces").map { GeneratedChain("classes", Clause(listOf(it), emptyList()), Clause(listOf(meta), emptyList())) } +
                leaf(Position.DECLARING_CLASS_PREDICATE, "areInterfaces").map {
                    GeneratedChain("methods", Clause(listOf(it), emptyList()), Clause(listOf(meta), emptyList()), declaringClass = true)
                }
        } + leaf(Position.CLASS_PREDICATE, "haveSimpleNameEndingWith").flatMap { suffix ->
            leaf(Position.CLASS_CONDITION, "beAssignableTo").map { assignable ->
                GeneratedChain(
                    "classes",
                    Clause(listOf(suffix), emptyList()),
                    Clause(listOf(Leaf("beInterfaces", "", null), assignable), listOf("andShould")),
                )
            }
        }
    }

    /** One entry per chain: `null` when every place renders it as expected, [NOT_LIVE], or what differs. */
    private fun renderingProblems(chains: List<GeneratedChain>): List<String?> {
        val file = rulesFile(chains.map { it.source })
        val discovered = ArchRuleSourceFinder.findInFile(file).associate { it.ruleName to ArchRuleParser.discover(it) }
        return chains.mapIndexed { index, chain ->
            val rule = discovered[ruleName(index)] ?: return@mapIndexed "not discovered"
            val live = rule.liveRule ?: return@mapIndexed NOT_LIVE
            val site = when (live) {
                is ClassConventionRule -> "formatter"
                is MemberConventionRule -> "descriptor-member"
                is LayerConventionRule -> error("Generated chain ${chain.source} is a layer rule")
            }
            val (predicateLine, conditionLine) = overviewLines(rule)
            val expectedPredicate = chain.predicate?.let { predicate ->
                val rendered = render(site, predicate)
                if (chain.declaringClass) rendered(site, "areDeclaredInClassesThat", rendered) else rendered
            } ?: "all"
            val expectedCondition = render(site, chain.condition)
            buildList {
                if (predicateLine != expectedPredicate) add("$site predicate '$predicateLine', expected '$expectedPredicate'")
                if (conditionLine != expectedCondition) add("$site condition '$conditionLine', expected '$expectedCondition'")
                if (live is MemberConventionRule) evaluatorProblem(live, chain.condition)?.let(::add)
            }.joinToString("; ").ifEmpty { null }
        }
    }

    /**
     * The warning of a member that satisfies the forbidden condition names it in the evaluator's rendering. A condition
     * that no member of `Subjects` satisfies is not checked here; [evaluatorReached] records the single leaves that were.
     */
    private fun evaluatorProblem(rule: MemberConventionRule, condition: Clause): String? {
        val violation = SUBJECT_MEMBERS.asSequence()
            .map(::member)
            .mapNotNull { MemberSubjectEvaluator.violations(rule, it).singleOrNull() as? MemberConditionViolation.ForbiddenCondition }
            .firstOrNull() ?: return null
        condition.leaves.singleOrNull()?.let { evaluatorReached += it.name }
        val expected = render("evaluator", condition)
        val named = violation.condition.dslText()
        val message = ArchUnitViolation.MemberConvention(rule, violation).detailMessage()
        return when {
            named != expected -> "evaluator condition '$named', expected '$expected'"
            !message.contains(named) -> "warning '$message' does not name '$named'"
            else -> null
        }
    }

    private fun render(site: String, clause: Clause): String = clause.leaves
        .map { leaf -> rendered(site, leaf.name, leaf.arguments) }
        .reduceIndexed { index, left, right -> "($left ${if (clause.operators[index - 1] in OR_OPERATORS) "OR" else "AND"} $right)" }

    /** The DSL notation of [name] with [arguments], or its rendering by [site] when a row of the table says so. */
    private fun rendered(site: String, name: String, arguments: String?): String {
        val notation = if (arguments == null) name else "$name({args})"
        val row = differences.firstOrNull { it.site == site && it.notation == notation }
            ?: differences.firstOrNull { it.site == "*" && it.notation == notation }
        row?.let(exercised::add)
        val template = row?.rendered ?: notation
        return if (arguments == null) template else template.replace("{args}", arguments)
    }

    private fun overviewLines(rule: DiscoveredArchRule): Pair<String, String> {
        val output = ArchUnitLensRuleOverviewFormatter.render(listOf(RuleOverviewItem(rule, "Rules.java")), ArchRuleScanMetrics())
        val lines = output.lines().map(String::trim)
        fun line(key: String): String {
            val prefix = ArchUnitLensBundle.message(key, "").trim()
            return lines.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.trim() ?: error("No '$prefix' line in:\n$output")
        }
        return line("overview.predicate") to line("overview.condition")
    }

    private fun member(name: String): PsiMember = checkNotNull(
        JavaPsiFacade.getInstance(project).findClass("com.example.Subjects", GlobalSearchScope.projectScope(project)),
    ).methods.single { it.name == name }

    private fun codeAccessLeaves(condition: ConditionExpr): List<ConditionExpr> = when (condition) {
        is ConditionExpr.And -> codeAccessLeaves(condition.left) + codeAccessLeaves(condition.right)
        is ConditionExpr.Or -> codeAccessLeaves(condition.left) + codeAccessLeaves(condition.right)
        else -> listOf(condition)
    }

    /** A new rules class for every call, so that no two files declare the same class. */
    private fun rulesFile(initializers: List<String>): PsiFile {
        val className = "Rules${rulesFiles++}"
        return myFixture.addFileToProject("com/example/$className.java", rulesSource(className, initializers))
    }

    private fun rulesSource(className: String, initializers: List<String>): String = buildString {
        appendLine("package com.example;")
        appendLine("import com.tngtech.archunit.core.domain.JavaModifier;")
        appendLine("import com.tngtech.archunit.junit.ArchTest;")
        appendLine("import com.tngtech.archunit.lang.ArchRule;")
        appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;")
        appendLine("class $className {")
        initializers.forEachIndexed { index, initializer -> appendLine("    @ArchTest static final ArchRule ${ruleName(index)} = $initializer;") }
        appendLine("}")
    }

    private companion object {
        const val NOT_LIVE = "not a live rule"
        const val SEED = 151_005L
        const val CASES = 300
        const val CODE_ACCESS_CASES = 40
        const val MAX_LEAVES = 3
        const val DIFFERENCES_FILE = "src/test/testData/displayStrings/known-differences.txt"
        val OR_OPERATORS = setOf("or", "orShould")

        /** Leaf names that no argument candidate turns into a live rule at a position, with the reason. */
        val CATALOGUE_EXCLUSIONS: Map<Position, Map<String, String>> = mapOf(
            Position.MEMBER_PREDICATE to listOf("haveRawType", "doNotHaveRawType").associateWith { "only a field rule takes it, and the position starts with noMethods()" },
        )

        /** Java argument lists with their DSL notation; `null` notation means no argument. */
        val ARGUMENT_CANDIDATES: List<Pair<String, String?>> = listOf(
            "" to null,
            "\"m\"" to "m",
            "\"Impl\"" to "Impl",
            "\"m.*\"" to "m.*",
            "\"..a..\"" to "..a..",
            "\"..a..\", \"..b..\"" to "..a.., ..b..",
            "\"com.example.Base\"" to "com.example.Base",
            "Marker.class" to "com.example.Marker",
            "Base.class" to "com.example.Base",
            "Iface.class" to "com.example.Iface",
            "Dto.class" to "com.example.Dto",
            "JavaModifier.PUBLIC" to "PUBLIC",
            "JavaModifier.FINAL" to "FINAL",
        )

        val CODE_ACCESS_LEAVES = listOf(
            "accessField(Base.class, \"f\")",
            "callMethod(Base.class, \"run\", int.class)",
            "callConstructor(Base.class)",
        )

        /** Members with every modifier, name, and annotation that a catalogue condition can be satisfied by. */
        val SUBJECT_MEMBERS = listOf("m", "n", "r", "p")
        val SUBJECTS = """
            package com.example;
            public class Subjects {
                public void m() {}
                private static final void n() {}
                @com.example.Marker protected com.example.Dto r() { return null; }
                @com.example.Annot void p() {}
            }
        """.trimIndent()

        fun ruleName(index: Int): String = "rule_%04d".format(index)
    }
}
