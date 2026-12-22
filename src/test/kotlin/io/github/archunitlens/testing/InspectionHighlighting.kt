package io.github.archunitlens.testing

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.testFramework.fixtures.CodeInsightTestFixture

/**
 * The errors that a test expects in the highlighted file because its scenario is about code that does not compile, and
 * the [reason]. Each [code] is a piece of the source text: an error is expected when it overlaps an occurrence of one.
 * The text of the source identifies an error because the message and the exact range of a Java error differ between the
 * IntelliJ versions that the scheduled checks test.
 */
class ExpectedErrors(
    val reason: String,
    vararg val code: String,
)

/**
 * Highlights the file in the editor and returns every highlight. Fails when the file has an error that is not reported by
 * ArchUnit Lens and not [expected], because an unresolved name or a syntax error in a fixture can make its scenario
 * meaningless while the asserted warnings stay the same. Fails as well when a piece of [expected] code has no error, so
 * the list cannot outlive the fixture that needs it.
 *
 * Only the highlighted file is checked, not the stubs and rule files that the test adds next to it.
 */
fun CodeInsightTestFixture.checkedHighlighting(expected: ExpectedErrors? = null): List<HighlightInfo> {
    val highlights = doHighlighting()
    val text = editor.document.text
    val errors = highlights.filter { it.severity >= HighlightSeverity.ERROR && !it.isReportedByArchUnitLens() }
    val expectedRanges = expected?.code.orEmpty().associateWith { occurrencesOf(it, text) }

    val unexpected = errors.filter { error -> expectedRanges.values.none { ranges -> ranges.any(error::overlaps) } }
    if (unexpected.isNotEmpty()) {
        throw AssertionError(
            "${file.name} has errors that make its scenario unreliable. Fix the fixture, or pass ExpectedErrors with the reason:\n" +
                unexpected.joinToString("\n") { "  line ${editor.document.getLineNumber(it.startOffset) + 1}: ${it.description} at '${it.text}'" },
        )
    }
    val withoutError = expectedRanges.filterValues { ranges -> errors.none { error -> ranges.any(error::overlaps) } }.keys
    if (withoutError.isNotEmpty()) {
        throw AssertionError("${file.name} has no error at $withoutError, which ExpectedErrors lists because: ${expected?.reason}")
    }
    return highlights
}

/**
 * Compares the highlights of the file in the editor with its `<warning descr="...">` markup: range, text, and nothing
 * else, errors included. The platform forbids loading the syntax tree of another file here by default, but ArchUnit Lens
 * reads the rule files.
 */
fun CodeInsightTestFixture.checkHighlightingMarkup() {
    allowTreeAccessForAllFiles()
    checkHighlighting()
}

private fun HighlightInfo.isReportedByArchUnitLens(): Boolean = inspectionToolId?.startsWith("ArchUnitLens") == true

private fun HighlightInfo.overlaps(range: IntRange): Boolean = startOffset <= range.last && endOffset > range.first

/** Where [code] occurs in [text], not counting an occurrence inside a longer identifier. */
private fun occurrencesOf(
    code: String,
    text: String,
): List<IntRange> = Regex("(?<![\\w$])".takeIf { code.first().isJavaIdentifierPart() }.orEmpty() + Regex.escape(code) + "(?![\\w$])".takeIf { code.last().isJavaIdentifierPart() }.orEmpty())
    .findAll(text)
    .map { it.range }
    .toList()
