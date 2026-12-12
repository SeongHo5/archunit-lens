package io.github.archunitlens.inspections

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.CaseRandom
import io.github.archunitlens.testing.GeneratedCases
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/**
 * A `noClasses()` code-access rule never warns on a fact that an unknown access could change.
 *
 * The inspection combines the `andShould`/`orShould` leaves of such a rule itself (`contributingCodeAccessConditions`),
 * so the inspection is the smallest seam. Each generated rule chains one to [MAX_LEAVES] `callMethod` leaves on
 * `Target.l1`, `l2`, and `l3`. Every one of the 27 subject classes stands for one fact per leaf: it calls the method
 * (true), it does not (false), or it makes a call that does not resolve and could be the method (unknown). When a rule
 * warns in a class with unknown facts, it must warn in every class that replaces them by true and false.
 */
class CodeAccessUnknownFactGeneratedTest : BasePlatformTestCase() {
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
        val warnings = warnings(listOf(listOf("l1")))
        val warned = warnings.getValue(ruleName(0))
        assertEquals(ASSIGNMENTS.filter { it[0] == Fact.TRUE }.map(::className).toSet(), warned)
    }

    fun testWarningsDoNotDependOnUnknownAccesses() {
        val chains = GeneratedCases.generate(SEED, CASES) { random, _ -> randomChain(random) }
        val warnings = warnings(chains)
        assertTrue("Too few warnings to test anything", warnings.values.count { it.isNotEmpty() } > CASES / 2)
        GeneratedCases.assertInvariant(
            "a code-access rule that warns in a class warns for every replacement of the class's unknown accesses",
            SEED,
            chains,
            problemOf = { chain -> problem(warnings(listOf(chain)).getValue(ruleName(0))) },
            shrinkCandidates = ::shrinkCandidates,
            render = ::render,
            problems = chains.indices.map { index -> problem(warnings.getValue(ruleName(index))) },
        )
    }

    private fun problem(warnedClasses: Set<String>): String? = ASSIGNMENTS
        .filter { it.contains(Fact.UNKNOWN) && className(it) in warnedClasses }
        .firstNotNullOfOrNull { assignment ->
            substitutions(assignment).firstOrNull { className(it) !in warnedClasses }
                ?.let { "warns in ${className(assignment)}, but not in ${className(it)}" }
        }

    /** Rule index to the subject classes it warns in, for one rules file that declares [chains] as rules. */
    private fun warnings(chains: List<List<String>>): Map<String, Set<String>> {
        writeRules(rulesSource(chains))
        myFixture.configureFromTempProjectFile("com/example/Subjects.java")
        val prefix = ArchUnitLensBundle.message("inspection.problem.message", "")
        val warned = chains.indices.associate { ruleName(it) to mutableSetOf<String>() }
        myFixture.doHighlighting()
            .filter { it.description?.startsWith(prefix) == true }
            .forEach { warning ->
                val rule = warning.description.orEmpty().removePrefix(prefix).substringBefore('\n')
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
        appendLine("class ArchitectureRules {")
        chains.forEachIndexed { index, chain ->
            appendLine("    @ArchTest static final ArchRule ${ruleName(index)} = ${render(chain)};")
        }
        appendLine("}")
    }

    private enum class Fact(val letter: Char) { TRUE('t'), FALSE('f'), UNKNOWN('u') }

    private companion object {
        const val SEED = 151_004L
        const val CASES = 80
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
            val replacements = if (fact == Fact.UNKNOWN) listOf(Fact.TRUE, Fact.FALSE) else listOf(fact)
            prefixes.flatMap { prefix -> replacements.map { prefix + it } }
        }

        /** One class per assignment; an unknown access calls a method of a type that does not resolve. */
        fun subjectsSource(): String = buildString {
            appendLine("package com.example;")
            ASSIGNMENTS.forEach { assignment ->
                val calls = assignment.zip(LEAVES).mapNotNull { (fact, leaf) ->
                    when (fact) {
                        Fact.TRUE -> "Target.$leaf();"
                        Fact.FALSE -> null
                        Fact.UNKNOWN -> "Unresolved.$leaf();"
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
