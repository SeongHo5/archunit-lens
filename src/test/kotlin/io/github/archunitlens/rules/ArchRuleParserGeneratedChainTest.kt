package io.github.archunitlens.rules

import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.JavaRecursiveElementWalkingVisitor
import com.intellij.psi.PsiClassObjectAccessExpression
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiEllipsisType
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiParameter
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.PsiType
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.TypeConversionUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.testing.CaseRandom
import io.github.archunitlens.testing.GeneratedCases
import java.nio.file.Path

/**
 * Feeds generated rule chains to [ArchRuleSourceFinder] and [ArchRuleParser.discover] and checks what the parser
 * promises for every chain, whatever its shape:
 * 1. discovery throws no exception;
 * 2. a chain with a call whose name is in none of the parser's name tables never becomes a live rule;
 * 3. a chain that is not valid Java against the real ArchUnit API (a call or reference that does not resolve or does
 *    not apply, or an initializer that is not an `ArchRule`) never becomes a live rule, because ArchUnit cannot run it;
 * 4. the descriptor is `Supported` exactly when the rule is live, and the discovered rule keeps the field name.
 *
 * The chains are built from the parser's own name tables (the rows of the entry point table, leaf names per position,
 * argument expectations), so a new leaf or entry point is generated without an edit here; some begin with the
 * `priority(...)` prefix. Arguments follow the parameter types of the real
 * ArchUnit methods of that name, read from the ArchUnit JAR, and the chains are then mutated: unknown or unsupported
 * calls inserted, operators repeated, `that()` or `should()` dropped, calls repeated, arguments of the wrong kind or
 * count, rule modifiers in the middle. All [CHAINS] chains are fields of one rules file.
 */
class ArchRuleParserGeneratedChainTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    private lateinit var overloads: Map<String, List<List<PsiParameter>>>
    private lateinit var unsupportedArchUnitNames: List<String>
    private var shrinkFiles = 0

    override fun setUp() {
        super.setUp()
        listOf("ArchTest.java", "AnalyzeClasses.java").forEach { name ->
            myFixture.addJavaFileAtPackagePath(name, Path.of("src/test/testData/realLibrary/junit", name).toFile().readText())
        }
        myFixture.addFileToProject("com/example/Marker.java", "package com.example; public @interface Marker {}")
        myFixture.addFileToProject("com/example/Base.java", "package com.example; public class Base { public void run() {} }")
        myFixture.addFileToProject("com/example/Iface.java", "package com.example; public interface Iface {}")
        val facade = JavaPsiFacade.getInstance(project)
        val scope = GlobalSearchScope.allScope(project)
        val dslClasses = checkNotNull(facade.findPackage(DSL_PACKAGE)) { "ArchUnit JAR not attached" }.getClasses(scope).toList() +
            DSL_ROOTS.map { checkNotNull(facade.findClass(it, scope)) { "$it not found" } }
        overloads = dslClasses
            .flatMap { it.allMethods.toList() }
            .filter { it.containingClass?.qualifiedName?.startsWith("com.tngtech.archunit.") == true }
            .groupBy({ it.name }, { it.parameterList.parameters.toList() })
            .mapValues { (_, signatures) -> signatures.distinctBy { signatureText(it) }.sortedBy { signatureText(it) } }
            .toSortedMap()
        unsupportedArchUnitNames = overloads.keys.filterNot { it in KNOWN_NAMES }
    }

    fun testGeneratedChainsKeepTheParserContract() {
        val chains = GeneratedCases.generate(SEED, CHAINS) { random, _ -> randomChain(random) }
        val file = rulesFile("GeneratedRules", chains)
        val outcomes = outcomes(file, chains.size)
        GeneratedCases.assertInvariant(
            "the parser keeps its contract for every generated chain",
            SEED,
            chains,
            problemOf = { chain -> outcomes(rulesFile("ShrinkRules${shrinkFiles++}", listOf(chain)), 1).single().problem(chain) },
            shrinkCandidates = Chain::shrinkCandidates,
            render = Chain::render,
            problems = chains.zip(outcomes) { chain, outcome -> outcome.problem(chain) },
        )
        val live = outcomes.count { it.live }
        val invalid = outcomes.count { it.invalidJava != null }
        val unknown = chains.count { it.unknownNames().isNotEmpty() }
        // The invariants are only meaningful when every kind of chain occurs often.
        assertTrue("live=$live, invalid=$invalid, unknown=$unknown of $CHAINS", live > CHAINS / 20 && invalid > CHAINS / 5 && unknown > CHAINS / 10)
        assertTrue("No valid chain stayed metadata-only", outcomes.any { !it.live && it.invalidJava == null })
    }

    fun testEntryPointListsCoverTheParserEntryPoints() {
        assertEquals(emptySet<String>(), CLASS_ENTRY_POINTS intersect MEMBER_ENTRY_POINTS)
        assertEquals(ARCHUNIT_SUBJECT_ENTRY_POINTS, CLASS_ENTRY_POINTS + MEMBER_ENTRY_POINTS)
        // A layer rule has its own grammar, which the generated chains do not write; LayerRuleParserTest covers it.
        val architectures = ARCHUNIT_ENTRY_POINTS.filterIsInstance<ArchitectureEntryPoint>().map { it.name }
        assertEquals(ARCHUNIT_ENTRY_POINT_NAMES, ARCHUNIT_SUBJECT_ENTRY_POINTS + PREFIXES + architectures)
    }

    private data class Outcome(
        val thrown: Throwable?,
        val discovered: DiscoveredArchRule?,
        val ruleName: String,
        val invalidJava: String?,
    ) {
        val live: Boolean get() = discovered?.liveRule != null

        fun problem(chain: Chain): String? {
            thrown?.let { return "discovery threw ${it.javaClass.name}: ${it.message}" }
            val rule = discovered ?: return "no discovery entry"
            val supported = rule.descriptor.supportStatus == SupportStatus.Supported
            return when {
                rule.ruleName != ruleName -> "discovered as '${rule.ruleName}'"
                supported != live -> "descriptor status ${rule.descriptor.supportStatus} with live rule ${rule.liveRule}"
                live && chain.unknownNames().isNotEmpty() -> "live rule ${rule.liveRule} with unknown calls ${chain.unknownNames()}"
                live && invalidJava != null -> "live rule ${rule.liveRule}, but the chain is not valid Java: $invalidJava"
                else -> null
            }
        }
    }

    private fun outcomes(file: PsiFile, count: Int): List<Outcome> {
        val sources = ArchRuleSourceFinder.findInFile(file).associateBy { it.ruleName }
        val fields = (file as PsiJavaFile).classes.single().fields.associateBy { it.name }
        return List(count) { index ->
            val name = ruleName(index)
            val field = fields.getValue(name)
            val source = sources[name]
            var discovered: DiscoveredArchRule? = null
            val thrown = runCatching { discovered = source?.let(ArchRuleParser::discover) }.exceptionOrNull()
            Outcome(thrown, discovered, name, invalidJavaReason(field))
        }
    }

    /** Why [field] is not valid Java against the attached ArchUnit API, or `null` when it is. */
    private fun invalidJavaReason(field: PsiField): String? {
        val initializer = field.initializer ?: return "no initializer"
        // The walk visits a call before its qualifier; the first problem in source order names the call that breaks the chain.
        val problems = sortedMapOf<Int, String>()
        initializer.accept(
            object : JavaRecursiveElementWalkingVisitor() {
                override fun visitErrorElement(element: PsiErrorElement) {
                    problems.putIfAbsent(element.textOffset, "syntax error: ${element.errorDescription}")
                }

                override fun visitMethodCallExpression(expression: PsiMethodCallExpression) {
                    super.visitMethodCallExpression(expression)
                    val result = expression.resolveMethodGenerics()
                    if (!result.isValidResult) {
                        problems.putIfAbsent(expression.methodExpression.textRange.endOffset, "${expression.methodExpression.referenceName}(...) does not resolve or apply")
                    }
                }

                override fun visitReferenceExpression(expression: PsiReferenceExpression) {
                    super.visitReferenceExpression(expression)
                    if (expression.parent !is PsiMethodCallExpression && expression.resolve() == null) {
                        problems.putIfAbsent(expression.textOffset, "${expression.text} does not resolve")
                    }
                }

                override fun visitClassObjectAccessExpression(expression: PsiClassObjectAccessExpression) {
                    super.visitClassObjectAccessExpression(expression)
                    val type = expression.operand.type
                    if (type is PsiClassType && type.resolve() == null) problems.putIfAbsent(expression.textOffset, "${type.canonicalText} does not resolve")
                }
            },
        )
        problems.values.firstOrNull()?.let { return it }
        val type = initializer.type ?: return "initializer has no type"
        return "initializer of type ${type.canonicalText} is not an ArchRule".takeUnless { field.type.isAssignableFrom(type) }
    }

    private fun rulesFile(className: String, chains: List<Chain>): PsiFile = myFixture.addFileToProject(
        "com/example/$className.java",
        buildString {
            appendLine("package com.example;")
            appendLine("import com.tngtech.archunit.core.domain.JavaModifier;")
            appendLine("import com.tngtech.archunit.junit.ArchTest;")
            appendLine("import com.tngtech.archunit.lang.ArchRule;")
            appendLine("import com.tngtech.archunit.lang.Priority;")
            appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.*;")
            appendLine("class $className {")
            appendLine("    static final String NAME = \"name\";")
            appendLine("    static String helper() { return \"helper\"; }")
            chains.forEachIndexed { index, chain -> appendLine("    @ArchTest static final ArchRule ${ruleName(index)} = ${chain.render()};") }
            appendLine("}")
        },
    )

    private data class Call(val name: String, val arguments: List<String> = emptyList()) {
        fun render(): String = "$name(${arguments.joinToString(", ")})"
    }

    private data class Chain(val calls: List<Call>) {
        fun render(): String = calls.first().render() + calls.drop(1).joinToString("") { ".${it.render()}" }

        fun unknownNames(): List<String> = calls.map { it.name }.filterNot { it in KNOWN_NAMES }

        /** Chains with one call after the entry point dropped, or one argument dropped. */
        fun shrinkCandidates(): List<Chain> = (calls.size - 1 downTo 1).map { dropped -> Chain(calls.filterIndexed { index, _ -> index != dropped }) } +
            calls.indices.flatMap { index ->
                GeneratedCases.withoutOneElement(calls[index].arguments).map { arguments ->
                    Chain(calls.toMutableList().also { it[index] = calls[index].copy(arguments = arguments) })
                }
            }
    }

    private fun randomChain(random: CaseRandom): Chain {
        // Half of the chains begin with an entry point whose rules the parser evaluates, so that live chains stay frequent.
        val entryPoint = random.pick(if (random.chance(1, 2)) EVALUATED_ENTRY_POINTS else ENTRY_POINTS)
        val classSubject = entryPoint in CLASS_ENTRY_POINTS
        val prefix = if (random.chance(1, 5)) listOf(call(random, random.pick(PREFIXES))) else emptyList()
        val calls = (prefix + call(random, entryPoint)).toMutableList()
        if (entryPoint !in SINGLE_CLASS_ENTRY_POINTS && random.chance(3, 4)) {
            calls += Call("that")
            calls += leaves(random, if (classSubject) CLASS_PREDICATES else MEMBER_PREDICATES, listOf("and", "or"), classSubject)
        }
        calls += Call("should")
        calls += leaves(random, if (classSubject) CLASS_CONDITIONS else MEMBER_CONDITIONS, listOf("andShould", "orShould"), classSubject)
        if (random.chance(1, 4)) calls += call(random, random.pick(MODIFIERS))
        val mutations = if (random.chance(1, 2)) 1 + random.nextInt(2) else 0
        repeat(mutations) { mutate(random, calls) }
        return Chain(calls)
    }

    private fun leaves(random: CaseRandom, names: List<String>, operators: List<String>, classSubject: Boolean): List<Call> {
        val count = 1 + random.nextInt(MAX_LEAVES)
        return (0 until count).flatMap { index ->
            val leaf = call(random, random.pick(names))
            val continuation = if (leaf.name.endsWith("That")) {
                listOf(call(random, random.pick(if (classSubject) CLASS_PREDICATES else MEMBER_DECLARING_CLASS_PREDICATES)))
            } else {
                emptyList()
            }
            listOfNotNull(Call(random.pick(operators)).takeIf { index > 0 }, leaf) + continuation
        }
    }

    private fun mutate(random: CaseRandom, calls: MutableList<Call>) {
        val position = 1 + random.nextInt(calls.size)
        when (random.nextInt(8)) {
            0, 7 -> calls.add(position, call(random, random.pick(unsupportedArchUnitNames + SYNTHETIC_NAMES)))
            1 -> calls.indexOfFirst { it.name in STRUCTURAL_NAMES }.takeIf { it >= 0 }?.let { calls.add(it + 1, calls[it]) }
            2 -> random.pick(listOf("that", "should")).let { dropped -> calls.indexOfFirst { it.name == dropped } }.takeIf { it > 0 }?.let(calls::removeAt)
            3 -> (position - 1).let { calls.add(position, calls[it]) }
            4 -> (position - 1).let { index ->
                val arguments = calls[index].arguments
                val replaced = if (arguments.isEmpty()) {
                    listOf(random.pick(WRONG_ARGUMENTS))
                } else {
                    arguments.toMutableList().also { it[random.nextInt(it.size)] = random.pick(WRONG_ARGUMENTS) }
                }
                calls[index] = calls[index].copy(arguments = replaced)
            }
            5 -> (position - 1).let { index ->
                val arguments = calls[index].arguments
                calls[index] = calls[index].copy(
                    arguments = if (arguments.isNotEmpty() && random.chance(1, 2)) arguments.drop(1) else arguments + random.pick(STRINGS),
                )
            }
            else -> calls.add(position, call(random, random.pick(MODIFIERS)))
        }
    }

    /** A call of [name] with arguments for the parameter types of one of its ArchUnit overloads. */
    private fun call(random: CaseRandom, name: String): Call {
        val signatures = overloads[name] ?: return Call(name, if (random.chance(1, 2)) emptyList() else listOf(random.pick(STRINGS)))
        // A `null` argument for another parameter type is ambiguous between overloads, so such a signature is a last resort.
        val usable = signatures.filter { parameters -> parameters.all { argumentKind(it.type) != null } }.ifEmpty { signatures }
        return Call(name, random.pick(usable).flatMap { parameter -> argumentsFor(random, parameter.type) })
    }

    private fun argumentsFor(random: CaseRandom, type: PsiType): List<String> {
        if (type is PsiEllipsisType) return List(random.nextInt(3)) { argumentFor(random, type.componentType) }
        return listOf(argumentFor(random, type))
    }

    private fun argumentFor(random: CaseRandom, type: PsiType): String = when (argumentKind(type)) {
        "java.lang.String" -> random.pick(STRINGS)
        "java.lang.Class" -> if ("Annotation" in type.canonicalText) "Marker.class" else random.pick(CLASS_LITERALS)
        "com.tngtech.archunit.core.domain.JavaModifier" -> "JavaModifier.${random.pick(JAVA_MODIFIERS)}"
        "com.tngtech.archunit.lang.Priority" -> "Priority.${random.pick(PRIORITIES)}"
        "boolean" -> random.pick(listOf("true", "false"))
        else -> "null"
    }

    /** The erased parameter type when this test can write an argument of it, otherwise `null`. */
    private fun argumentKind(type: PsiType): String? = TypeConversionUtil.erasure((type as? PsiEllipsisType)?.componentType ?: type)
        .canonicalText
        .takeIf { it in ARGUMENT_KINDS }

    private companion object {
        const val SEED = 151_002L
        const val CHAINS = 400
        const val MAX_LEAVES = 3
        const val DSL_PACKAGE = "com.tngtech.archunit.lang.syntax.elements"
        val DSL_ROOTS = listOf("com.tngtech.archunit.lang.syntax.ArchRuleDefinition", "com.tngtech.archunit.lang.ArchRule")

        /** `ArchRule` calls that the parser strips from the end of a chain; they are not part of any leaf table. */
        val MODIFIERS = listOf("because", "as", "allowEmptyShould")
        val STRUCTURAL_NAMES = setOf("that", "should", "and", "or", "andShould", "orShould")

        private val SUBJECT_ROWS = ARCHUNIT_ENTRY_POINTS.filterIsInstance<SubjectEntryPoint>()
        private val CLASS_SUBJECTS = setOf(SubjectKind.Classes, SubjectKind.SingleClass)
        val ENTRY_POINTS = ARCHUNIT_SUBJECT_ENTRY_POINTS.sorted()
        val EVALUATED_ENTRY_POINTS = SUBJECT_ROWS.filter { it.path != EntryPointPath.METADATA_ONLY }.map { it.name }.sorted()
        val PREFIXES = ARCHUNIT_ENTRY_POINTS.filterIsInstance<PrefixEntryPoint>().map { it.name }.sorted()

        /** Entry points of a class subject, whose rules continue with class predicates and conditions, and `all(...)` and `no(...)`. */
        val CLASS_ENTRY_POINTS = SUBJECT_ROWS.filter { it.subject in CLASS_SUBJECTS || it.subject is SubjectKind.CustomTransformer }.map { it.name }.toSet()
        val MEMBER_ENTRY_POINTS = ARCHUNIT_SUBJECT_ENTRY_POINTS - CLASS_ENTRY_POINTS

        /** `theClass(...)` and `noClass(...)` continue with `should()` only. */
        val SINGLE_CLASS_ENTRY_POINTS = SUBJECT_ROWS.filter { it.subject == SubjectKind.SingleClass }.map { it.name }.toSet()
        val CLASS_PREDICATES = ArchRuleParser.CLASS_PREDICATE_LEAF_NAMES.sorted()
        val MEMBER_PREDICATES = (ArchRuleParser.MEMBER_PREDICATE_LEAF_NAMES + "areDeclaredInClassesThat").sorted()
        val MEMBER_DECLARING_CLASS_PREDICATES = ArchRuleParser.MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES.sorted()
        val MEMBER_CONDITIONS = ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES.sorted()

        private val LEAF_NAMES = ArchRuleParser.CLASS_PREDICATE_LEAF_NAMES + ArchRuleParser.CLASS_CONDITION_LEAF_NAMES +
            ArchRuleParser.MEMBER_PREDICATE_LEAF_NAMES + ArchRuleParser.MEMBER_DECLARING_CLASS_PREDICATE_LEAF_NAMES +
            ArchRuleParser.MEMBER_CONDITION_LEAF_NAMES

        /** Class conditions also include the names that have an argument expectation but no leaf table, such as code access. */
        val CLASS_CONDITIONS = (
            ArchRuleParser.CLASS_CONDITION_LEAF_NAMES +
                (ArchRuleParser.ARGUMENT_EXPECTATION_NAMES - LEAF_NAMES - ARCHUNIT_ENTRY_POINT_NAMES - STRUCTURAL_NAMES - "areDeclaredInClassesThat")
            ).sorted()

        val KNOWN_NAMES: Set<String> = ARCHUNIT_ENTRY_POINT_NAMES + ArchRuleParser.ARGUMENT_EXPECTATION_NAMES + LEAF_NAMES + MODIFIERS

        val SYNTHETIC_NAMES = listOf("zzUnknownLeaf", "beSomethingElse", "areNotQuiteInterfaces")
        val STRINGS = listOf("\"..a..\"", "\"Impl\"", "\"com.example.Base\"", "\"m.*\"", "\"..(\"", "\"\"", "\"run\"")
        val CLASS_LITERALS = listOf("Base.class", "Iface.class", "Marker.class", "String.class", "Missing.class", "int.class")
        val ARGUMENT_KINDS = setOf(
            "java.lang.String",
            "java.lang.Class",
            "com.tngtech.archunit.core.domain.JavaModifier",
            "com.tngtech.archunit.lang.Priority",
            "boolean",
        )
        val JAVA_MODIFIERS = listOf("PUBLIC", "FINAL", "ABSTRACT", "STATIC", "BRIDGE")
        val PRIORITIES = listOf("HIGH", "MEDIUM", "LOW")
        val WRONG_ARGUMENTS = listOf("\"x\"", "Base.class", "1", "x -> true", "NAME", "helper()", "new Object()", "null", "JavaModifier.PUBLIC")

        fun ruleName(index: Int): String = "rule_%04d".format(index)

        fun signatureText(parameters: List<PsiParameter>): String = parameters.joinToString { it.type.canonicalText }
    }
}
