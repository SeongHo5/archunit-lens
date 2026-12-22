package io.github.archunitlens.inspections

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.CaseRandom
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.GeneratedCases
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/**
 * A `noClasses()` code-access rule that warns in a class keeps warning whatever the class's unresolved calls turn out to
 * be once they resolve: the forbidden method or another one.
 *
 * The inspection has no unknown access fact. `ExactCodeAccessEvaluator.resolveMethodCall` returns `null` for a call that
 * does not resolve, and the visitor records nothing for it, so such a call counts as no access.
 * [testLeafFactsArePositiveAndNegativeControls] fails if an unresolved call were matched by its name. Replacing an
 * unresolved call by no call therefore gives the same class to the inspection, and replacing it by the forbidden call
 * checks that the way the inspection combines `andShould`/`orShould` leaves (`contributingCodeAccessConditions`) never
 * drops a warning when one more leaf matches.
 *
 * Each generated rule chains one to [MAX_LEAVES] `callMethod` leaves on `Target.l1`, `l2`, and `l3`.
 * Every one of the 27 subject classes stands for one fact per leaf: it calls the method (true), it does not (false), or
 * it calls a method of that name on a type that does not resolve (unresolved).
 */
class CodeAccessUnresolvedCallGeneratedTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject(
            "com/example/Target.java",
            "package com.example; public class Target { " + LEAVES.joinToString(" ") { "public static void $it() {}" } + " }",
        )
        myFixture.addFileToProject("com/example/Subjects.java", subjectsSource())
    }

    fun testLeafFactsArePositiveAndNegativeControls() {
        val warnings = warnings(LEAVES.map(::listOf))
        LEAVES.forEachIndexed { index, leaf ->
            assertEquals(leaf, ASSIGNMENTS.filter { it[index] == Fact.TRUE }.map(::className).toSet(), warnings.getValue(ruleName(index)))
        }
    }

    fun testWarningsDoNotDependOnUnresolvedCalls() {
        val chains = GeneratedCases.generateDistinct(SEED, CASES, MAX_DRAWS) { randomChain(it) }
        val warnings = warnings(chains)
        // The classes without unresolved calls show the boolean function of the leaves that each rule stands for.
        val functions = warnings.values.map { warned -> warned.filterTo(mutableSetOf()) { 'u' !in it.removePrefix("Subject_") } }.toSet()
        assertTrue("distinct chains=${chains.size}, distinct functions=${functions.size}", functions.size >= MIN_FUNCTIONS)
        assertTrue("Too few warnings to test anything", warnings.values.count { it.isNotEmpty() } > CASES / 2)
        GeneratedCases.assertInvariant(
            "a code-access rule that warns in a class warns for every replacement of the class's unresolved calls",
            SEED,
            chains,
            problemOf = { chain -> problem(warnings(listOf(chain)).getValue(ruleName(0))) },
            shrinkCandidates = ::shrinkCandidates,
            render = ::render,
            problems = chains.indices.map { index -> problem(warnings.getValue(ruleName(index))) },
        )
    }

    private fun problem(warnedClasses: Set<String>): String? = ASSIGNMENTS
        .filter { it.contains(Fact.UNRESOLVED) && className(it) in warnedClasses }
        .firstNotNullOfOrNull { assignment ->
            substitutions(assignment).firstOrNull { className(it) !in warnedClasses }
                ?.let { "warns in ${className(assignment)}, but not in ${className(it)}" }
        }

    /** Rule index to the subject classes it warns in, for one rules file that declares [chains] as rules. */
    private fun warnings(chains: List<List<String>>): Map<String, Set<String>> {
        writeRules(rulesSource(chains))
        myFixture.configureFromTempProjectFile("com/example/Subjects.java")
        val warned = chains.indices.associate { ruleName(it) to mutableSetOf<String>() }
        // Rules that forbid the same call share its warning.
        myFixture.checkedHighlighting(ExpectedErrors("calls that do not resolve must not change a verdict", "Unresolved")).archUnitLensWarningsByRule().forEach { (rule, warning) ->
            val element = myFixture.file.findElementAt(warning.startOffset)
            val subject = PsiTreeUtil.getParentOfType(element, PsiClass::class.java)?.name ?: error("Warning outside a class")
            warned.getValue(rule) += subject
        }
        return warned
    }

    /** Replaces the rules file, so that only the rules of the latest call are in the project. */
    private fun writeRules(text: String) {
        val existing = myFixture.findFileInTempDir(RULES_PATH)
        if (existing == null) {
            myFixture.addFileToProject(RULES_PATH, text)
        } else {
            WriteCommandAction.runWriteCommandAction(project) { checkNotNull(FileDocumentManager.getInstance().getDocument(existing)).setText(text) }
            PsiDocumentManager.getInstance(project).commitAllDocuments()
        }
    }

    private fun shrinkCandidates(chain: List<String>): List<List<String>> = if (chain.size == 1) {
        emptyList()
    } else {
        // Drop one leaf together with the operator before it, or the first leaf with the operator after it.
        (2 until chain.size step 2).map { leaf -> chain.take(leaf - 1) + chain.drop(leaf + 1) } + listOf(chain.drop(2))
    }

    private fun render(chain: List<String>): String = "noClasses().should()." + chain.joinToString(".") { token ->
        if (token in OPERATORS) "$token()" else "callMethod(Target.class, \"$token\")"
    }

    private fun rulesSource(chains: List<List<String>>): String = buildString {
        appendLine("package com.example;")
        appendLine("import com.tngtech.archunit.junit.ArchTest;")
        appendLine("import com.tngtech.archunit.lang.ArchRule;")
        appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;")
        appendLine("@com.tngtech.archunit.junit.AnalyzeClasses(packages = \"\") class ArchitectureRules {")
        chains.forEachIndexed { index, chain ->
            appendLine("    @ArchTest static final ArchRule ${ruleName(index)} = ${render(chain)};")
        }
        appendLine("}")
    }

    private enum class Fact(val letter: Char) { TRUE('t'), FALSE('f'), UNRESOLVED('u') }

    private companion object {
        const val SEED = 151_004L
        const val CASES = 45
        const val MAX_DRAWS = 1000

        /**
         * Distinct boolean functions of the leaves that the rules stand for. The 80 cases with repeats that this test
         * drew before (52 distinct chains) gave 14; the first 45 distinct chains give as many at about half the cost.
         */
        const val MIN_FUNCTIONS = 14
        const val RULES_PATH = "com/example/ArchitectureRules.java"
        const val MAX_LEAVES = 4
        val LEAVES = listOf("l1", "l2", "l3")
        val OPERATORS = listOf("andShould", "orShould")

        val ASSIGNMENTS: List<List<Fact>> = LEAVES.fold(listOf(emptyList())) { prefixes, _ ->
            prefixes.flatMap { prefix -> Fact.entries.map { prefix + it } }
        }

        fun ruleName(index: Int): String = "rule_%03d".format(index)

        fun className(assignment: List<Fact>): String = "Subject_" + assignment.map { it.letter }.joinToString("")

        fun substitutions(assignment: List<Fact>): List<List<Fact>> = assignment.fold(listOf(emptyList())) { prefixes, fact ->
            val replacements = if (fact == Fact.UNRESOLVED) listOf(Fact.TRUE, Fact.FALSE) else listOf(fact)
            prefixes.flatMap { prefix -> replacements.map { prefix + it } }
        }

        /** One class per assignment; an unresolved call calls a method of a type that does not resolve. */
        fun subjectsSource(): String = buildString {
            appendLine("package com.example;")
            ASSIGNMENTS.forEach { assignment ->
                val calls = assignment.zip(LEAVES).mapNotNull { (fact, leaf) ->
                    when (fact) {
                        Fact.TRUE -> "Target.$leaf();"
                        Fact.FALSE -> null
                        Fact.UNRESOLVED -> "Unresolved.$leaf();"
                    }
                }
                appendLine("class ${className(assignment)} { void run() { ${calls.joinToString(" ")} } }")
            }
        }

        /** Leaves and operators alternate: `[l2, orShould, l1]`. */
        fun randomChain(random: CaseRandom): List<String> {
            val leaves = 1 + random.nextInt(MAX_LEAVES)
            return (0 until leaves).flatMap { index ->
                listOfNotNull(random.pick(OPERATORS).takeIf { index > 0 }, random.pick(LEAVES))
            }
        }
    }
}
