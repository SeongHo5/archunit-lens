package io.github.archunitlens.inspections

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind

/**
 * How one inspection pass updates the withheld verdicts of a file (#182), with synthetic ranges: a whole-file pass
 * replaces every site, and a partial pass replaces the sites that it visits again, the elements inside its range and
 * around it, and keeps the others, also an element that only touches the range.
 */
class WithheldVerdictsTest : BasePlatformTestCase() {
    private val classRule = RuleId("com.example.Rules", RuleMemberKind.FIELD, "class_rule")
    private val memberRule = RuleId("com.example.Rules", RuleMemberKind.FIELD, "member_rule")

    // class Widget { void a(){} void b(){} void c(){} }
    private val text = "class Widget {void a(){}void b(){}void c(){}}"
    private val classRange = TextRange(0, text.length)
    private val a = rangeOf("void a(){}")
    private val b = rangeOf("void b(){}")
    private val c = rangeOf("void c(){}")

    fun testWholeFilePassReplacesEverySite() {
        val document = document()
        val before = pass(document, EvaluationStatusStore.FileRecord(), classRange, classRule to classRange, memberRule to a)

        val after = pass(document, before, classRange, memberRule to c)

        assertEquals(setOf(memberRule), after.withheldRules())
        assertEquals(listOf(c), after.withheld.map { it.marker.textRange })
        assertTrue(before.withheld.none { it.marker.isValid && it.marker.textRange == a })
    }

    /**
     * A pass over `b` visits `b` and the class around it again, which replace their sites; `a` and `c`, which touch `b`
     * but are not visited, keep theirs.
     */
    fun testPartialPassKeepsTheSitesOutsideAndTouchingItsRange() {
        val document = document()
        val before = pass(
            document,
            EvaluationStatusStore.FileRecord(),
            classRange,
            classRule to classRange,
            memberRule to a,
            memberRule to b,
            memberRule to c,
        )

        val after = pass(document, before, b, classRule to classRange)

        assertEquals(setOf(classRange, a, c), after.withheld.mapTo(HashSet()) { it.marker.textRange })
        assertEquals(setOf(classRule, memberRule), after.withheldRules())
    }

    /** A partial pass inside a body replaces the method around it, which it visits as a parent, and finds it again. */
    fun testPartialPassInsideAMethodReplacesTheMethod() {
        val document = document()
        val body = TextRange(b.endOffset - 2, b.endOffset)
        val before = pass(document, EvaluationStatusStore.FileRecord(), classRange, memberRule to b, memberRule to c)

        val dropped = pass(document, before, body)

        assertEquals(listOf(c), dropped.withheld.map { it.marker.textRange })
    }

    /**
     * Deleting the element of the only withheld verdict invalidates its marker before the next pass, so the rules of
     * the valid markers are the same before and after that pass; the pass must still report a change, which updates
     * the banner. A pass that finds the same verdicts again reports none.
     */
    fun testPassAfterDeletingTheWithheldElementReportsAChange() {
        val document = document()
        val before = pass(document, EvaluationStatusStore.FileRecord(), classRange, memberRule to b)
        assertFalse(before.changedFrom(pass(document, EvaluationStatusStore.FileRecord(), classRange, memberRule to b)))
        WriteCommandAction.runWriteCommandAction(project) { document.deleteString(b.startOffset, b.endOffset) }
        assertEmpty(before.withheldRules())

        val after = pass(document, before, TextRange(0, document.textLength))

        assertEmpty(after.withheldRules())
        assertTrue(after.changedFrom(before))
    }

    fun testReplacedByVisitsOnlyRangesThatNestWithTheRestrictRange() {
        assertTrue(b.replacedBy(b))
        assertTrue(classRange.replacedBy(b))
        assertTrue(TextRange(b.startOffset + 1, b.endOffset - 1).replacedBy(b))
        assertFalse(a.replacedBy(b))
        assertFalse(c.replacedBy(b))
        assertFalse(TextRange(0, 1).replacedBy(b))
    }

    /** The same rule withheld on the same element several times in one pass is one site. */
    fun testCollectorKeepsOneSitePerRuleAndElement() {
        val collector = WithheldVerdictCollector()
        assertSame(emptyList<WithheldSite>(), collector.found)

        collector.withhold(memberRule, a)
        collector.withhold(memberRule, a)
        collector.withhold(classRule, a)

        assertEquals(listOf(WithheldSite(memberRule, a), WithheldSite(classRule, a)), collector.found.toList())
    }

    private fun pass(
        document: Document,
        record: EvaluationStatusStore.FileRecord,
        restrictRange: TextRange,
        vararg found: Pair<RuleId, TextRange>,
    ): EvaluationStatusStore.FileRecord {
        val collector = WithheldVerdictCollector()
        found.forEach { (rule, range) -> collector.withhold(rule, range) }
        return record.afterPass(document, restrictRange, collector)
    }

    private fun document(): Document = EditorFactory.getInstance().createDocument(text)

    private fun rangeOf(part: String): TextRange = text.indexOf(part).let { TextRange(it, it + part.length) }
}
