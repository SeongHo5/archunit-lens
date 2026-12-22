package io.github.archunitlens.docs

import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.ArchUnitReferenceDsl
import io.github.archunitlens.testing.RealJdkAndArchUnitProjectDescriptor
import java.nio.file.Path

/**
 * A DSL method that the documents cite must be an ArchUnit method of the reference version, so a misspelled name fails
 * here instead of staying in the documents. Whether Lens supports the method is not checked: the support is a matter of
 * the matrix rows, and every name the parser accepts exists in the reference (`DslReferenceNameTest`), so the reference
 * vocabulary also admits the unsupported methods that the documents name on purpose, such as `areNotAnonymousClasses`.
 *
 * Extraction rule, over the code of the documents (Markdown inline code and fenced blocks; `code` and `pre` elements of
 * the HTML descriptions, with tags removed and the entities decoded):
 * - A call is cited when it is part of a chain that starts with an entry point of `ArchRuleDefinition` (`classes()`,
 *   `noMethods()`, ...): the entry point and every `.name(` that follows its argument list, at any nesting of the
 *   arguments of an enclosing chain.
 * - A call is cited when a code span, or a line of a fenced block, starts with `name(` or `.name(` and a lower-case
 *   name; the chain after it is followed the same way. The start of the line is the only position of a bare name, so
 *   Java calls with a receiver (`Thread.start()`), declarations (`void run()`), annotations and constructors are not
 *   cited.
 * - Names of [NON_DSL_BARE_CALLS] are not cited: bare calls that name the Java API, a fixture helper or a Lens concept
 *   instead of a DSL method.
 */
class CitedDslNameTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    fun testEveryCitedCallIsAnArchUnitMethod() {
        val reference = ArchUnitReferenceDsl(project)
        val vocabulary = reference.allChainMethodNames()
        val entryPoints = reference.entryPointNames()
        val unknown = DOCUMENTS.associateWith { document ->
            citedCalls(Path.of(document).toFile().readText(), document.endsWith(".html"), entryPoints) - vocabulary
        }.filterValues { it.isNotEmpty() }
        assertTrue("Cited calls that are not ArchUnit methods, by document: $unknown", unknown.isEmpty())
    }

    fun testReportsAMisspelledCallAndAcceptsAnUnsupportedArchUnitMethod() {
        val reference = ArchUnitReferenceDsl(project)
        val vocabulary = reference.allChainMethodNames()
        val entryPoints = reference.entryPointNames()
        assertTrue(vocabulary.contains("haveSimpleNameEndingWith"))
        assertTrue(vocabulary.contains("areNotAnonymousClasses"))
        assertFalse(vocabulary.contains("haveSimpleNameEndsWith"))

        val markdown = "Use `haveSimpleNameEndsWith(\"Service\")` or `classes().that().areNotAnonymousClasses().should().bePublic()`."
        val cited = citedCalls(markdown, html = false, entryPoints = entryPoints)
        assertEquals(
            setOf("haveSimpleNameEndsWith", "classes", "that", "areNotAnonymousClasses", "should", "bePublic"),
            cited,
        )
        assertEquals(setOf("haveSimpleNameEndsWith"), cited - vocabulary)

        val html = "<code>noClasses().should().callMethod(Thread.class, &quot;start&quot;).orShould().haveSimpleNameEndsWith(&quot;X&quot;)</code>"
        assertEquals(
            setOf("noClasses", "should", "callMethod", "orShould", "haveSimpleNameEndsWith"),
            citedCalls(html, html = true, entryPoints = entryPoints),
        )
    }

    fun testIgnoresCallsOutsideCodeAndJavaCallsWithAReceiver() {
        val markdown = "Prose names haveSimpleNameEndsWith( outside code. `Thread.start()` and `void run()` are Java. " +
            "```java\nvoid f() { x.classes(); }\n```"
        assertEquals(emptySet<String>(), citedCalls(markdown, html = false, entryPoints = setOf("classes")))
    }

    private companion object {
        val DOCUMENTS = listOf(
            "docs/rule-support-matrix.md",
            "README.md",
            "README.ko.md",
            "src/main/resources/inspectionDescriptions/ArchUnitLens.html",
            "src/main/resources/inspectionDescriptions/ArchUnitLens_ko.html",
        )

        /** Bare calls at the start of a code span that are not DSL methods. */
        val NON_DSL_BARE_CALLS: Set<String> = setOf(
            // Java API: enum members, Object methods, keywords and the Java-side `getName()` of a JavaClass.
            "values", "valueOf", "ordinal", "equals", "hashCode", "iterator", "close", "this", "super", "getName",
            // Fixture code of the matrix rows: helpers and methods of the examples.
            "id", "arr", "each", "tf", "ping", "run", "doIt", "get", "call",
            // Gradle DSL and Lens concepts: the dependency notation `project(...)`, and the Lens lookup methods.
            "project", "rulesForPackage", "discoveriesForPackage",
            // Names of the details text that Lens prints for a rule, which are not ArchUnit methods.
            "resideInPackages",
            // Cited as a method that ArchUnit does not declare ("ArchUnit declares no `beAnnotations()` condition").
            "beAnnotations",
        )

        private val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")
        private val BARE_CALL = Regex("\\.?([a-z][A-Za-z0-9_]*)\\(")
        private val ENTRY_CALL = Regex("\\b([a-z][A-Za-z0-9_]*)\\(")

        fun citedCalls(text: String, html: Boolean, entryPoints: Set<String>): Set<String> {
            val cited = linkedSetOf<String>()
            for (region in codeRegions(text, html)) {
                for (line in region) {
                    val trimmed = line.trimStart()
                    val bare = BARE_CALL.matchAt(trimmed, 0)
                    if (bare != null && bare.groupValues[1] !in NON_DSL_BARE_CALLS) {
                        followChain(trimmed, bare.range.last, cited, bare.groupValues[1])
                    }
                }
                val joined = region.joinToString("\n")
                for (entry in ENTRY_CALL.findAll(joined)) {
                    if (entry.groupValues[1] in entryPoints && !precededByDot(joined, entry.range.first)) {
                        followChain(joined, entry.range.last, cited, entry.groupValues[1])
                    }
                }
            }
            return cited
        }

        private fun precededByDot(text: String, index: Int): Boolean = text.take(index).trimEnd().endsWith(".")

        /** Records [first] and every `.name(` after the argument list that opens at [openParen], then stops at the first other token. */
        private fun followChain(text: String, openParen: Int, into: MutableSet<String>, first: String) {
            into += first
            var pos = skipBalanced(text, openParen)
            while (true) {
                var next = pos
                while (next < text.length && text[next].isWhitespace()) next++
                if (next >= text.length || text[next] != '.') return
                next++
                while (next < text.length && text[next].isWhitespace()) next++
                val name = IDENTIFIER.matchAt(text, next) ?: return
                val open = name.range.last + 1
                if (open >= text.length || text[open] != '(') return
                into += name.value
                pos = skipBalanced(text, open)
            }
        }

        /** Index after the parenthesis that closes the one at [open]; the end of [text] when it never closes. */
        private fun skipBalanced(text: String, open: Int): Int {
            var depth = 0
            var inString = false
            var index = open
            while (index < text.length) {
                val c = text[index]
                when {
                    inString && c == '\\' -> index++
                    inString -> inString = c != '"'
                    c == '"' -> inString = true
                    c == '(' -> depth++
                    c == ')' -> {
                        depth--
                        if (depth == 0) return index + 1
                    }
                }
                index++
            }
            return text.length
        }

        /** The lines of each code span or block of [text]. */
        fun codeRegions(text: String, html: Boolean): List<List<String>> = if (html) htmlRegions(text) else markdownRegions(text)

        private fun markdownRegions(text: String): List<List<String>> {
            val fence = Regex("```[^\\n]*\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
            val regions = fence.findAll(text).map { it.groupValues[1].lines() }.toMutableList()
            val outside = fence.replace(text, "\n")
            Regex("`([^`\\n]+)`").findAll(outside).forEach { regions += listOf(it.groupValues[1]) }
            return regions
        }

        private fun htmlRegions(text: String): List<List<String>> = Regex("<(code|pre)\\b[^>]*>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)
            .findAll(text)
            .map { match ->
                match.groupValues[2].replace(Regex("<[^>]+>"), "")
                    .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&")
                    .lines()
            }.toList()
    }
}
