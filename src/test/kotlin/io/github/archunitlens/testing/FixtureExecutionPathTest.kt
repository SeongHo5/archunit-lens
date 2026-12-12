package io.github.archunitlens.testing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.readText

/**
 * ArchUnit runs an `@ArchTest` member only from a class with `@AnalyzeClasses`, and ArchUnit Lens evaluates only the
 * rules such a class runs. A fixture rule class without one is therefore listed as execution path unconfirmed and gets
 * no warning, which silently turns a warning assertion into a vacuous one. Every fixture class that declares an
 * `@ArchTest` member must carry `@AnalyzeClasses`, usually `@AnalyzeClasses(packages = "")`, which narrows nothing,
 * unless its fixture is about execution paths and is listed in [PATH_CASES].
 *
 * Inline sources in Kotlin tests are not checked; their tests fail on the missing warnings instead.
 */
class FixtureExecutionPathTest {
    @Test
    fun fixtureRuleClassesCarryAnalyzeClassesUnlessTheyAreExecutionPathCases() {
        val missing = Files.walk(TEST_DATA).use { paths ->
            paths.filter { it.extension == "java" }.toList()
        }.flatMap { path ->
            val relative = TEST_DATA.relativize(path).invariantSeparatorsPathString
            if (PATH_CASES.any(relative::startsWith)) return@flatMap emptyList()
            ruleClassesWithoutAnalyzeClasses(path.readText()).map { "$relative: $it" }
        }

        assertEquals(emptyList<String>(), missing.sorted())
    }

    @Test
    fun checkFindsARuleClassWithoutAnalyzeClassesAndAcceptsOneWithIt() {
        val source = """
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class WithPath {
                @ArchTest static final ArchRule a = classes().should().bePublic();
            }

            @AnalyzeClasses(packages = {"com.a"}, importOptions = {})
            class WithArrayPath {
                @ArchTest static final ArchRule b = classes().should().bePublic();
            }

            /** {@link WithPath} */
            class WithoutPath {
                static final String TEXT = "@AnalyzeClasses class Fake { @ArchTest }";
                @ArchTest static final ArchRule c = classes().should().bePublic();
                static class Nested {
                    @ArchTest static final ArchRule d = WithPath.class.getName() == null ? null : null;
                }
            }
        """.trimIndent()

        assertEquals(listOf("WithoutPath", "Nested"), ruleClassesWithoutAnalyzeClasses(source))
        assertTrue(ruleClassesWithoutAnalyzeClasses("class Plain { void run() {} }").isEmpty())
    }

    private companion object {
        val TEST_DATA: Path = Path.of("src/test/testData")

        /** Fixtures whose rule classes have no `@AnalyzeClasses` on purpose: the execution path is what they assert. */
        val PATH_CASES = listOf("executionScope/cases/")

        private val TOKEN = Regex(
            """//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|\{|}|@ArchTest\b|""" +
                """(?<![.\w$])(?:class|interface|enum|record)\s+([A-Za-z_$][\w$]*)""",
        )

        /** The names of the classes in [source] that declare an `@ArchTest` member and carry no `@AnalyzeClasses`. */
        fun ruleClassesWithoutAnalyzeClasses(source: String): List<String> {
            val bodies = ArrayDeque<ClassHeader?>()
            var pending: ClassHeader? = null
            val missing = mutableListOf<String>()
            val counted = mutableSetOf<ClassHeader>()
            for (match in TOKEN.findAll(source)) {
                val token = match.value
                when {
                    token.startsWith("//") || token.startsWith("/*") || token.startsWith("\"") || token.startsWith("'") -> Unit
                    token == "{" -> {
                        bodies.addLast(pending)
                        pending = null
                    }
                    token == "}" -> bodies.removeLastOrNull()
                    token == "@ArchTest" -> {
                        val owner = bodies.lastOrNull() ?: continue
                        if (counted.add(owner) && !owner.hasAnalyzeClasses) missing += owner.name
                    }
                    else -> pending = ClassHeader(match.groupValues[1], headerOf(source, match.range.first).contains("AnalyzeClasses"))
                }
            }
            return missing
        }

        /** The text before the class keyword back to the end of the previous declaration or statement. */
        private fun headerOf(
            source: String,
            keyword: Int,
        ): String {
            var start = source.lastIndexOf('\n', keyword - 1) + 1
            while (start > 0) {
                val previousLine = source.substring(source.lastIndexOf('\n', start - 2) + 1, start - 1).trim()
                if (previousLine.isEmpty() || previousLine.endsWith(";") || previousLine.endsWith("{") || previousLine.endsWith("}")) break
                start = source.lastIndexOf('\n', start - 2) + 1
            }
            return source.substring(start, keyword)
        }
    }

    private class ClassHeader(val name: String, val hasAnalyzeClasses: Boolean)
}
