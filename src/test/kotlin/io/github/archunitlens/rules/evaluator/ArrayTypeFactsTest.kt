package io.github.archunitlens.rules.evaluator

import io.github.archunitlens.rules.PredicateExpr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The `and` and `or` of an array target keep a side that is decided when the other is not, as for a class target. */
class ArrayTypeFactsTest {
    private val array = DependencyTarget(name = "com.example.Day[]", packageName = "com.example", arrayDimensions = 1)
    private val selects = PredicateExpr.HaveSimpleName("Day[]", expected = true)
    private val excludes = PredicateExpr.HaveSimpleName("Day", expected = true)
    private val undecided = PredicateExpr.Leaf("unknown")

    @Test
    fun aDecidedSideDecidesAnOrOrAnAndWhateverTheOtherIs() {
        assertNull(matches(undecided))
        assertEquals(true, matches(selects))
        assertEquals(false, matches(excludes))

        listOf(PredicateExpr.Or(selects, undecided), PredicateExpr.Or(undecided, selects)).forEach { assertEquals(it.toString(), true, matches(it)) }
        listOf(PredicateExpr.And(excludes, undecided), PredicateExpr.And(undecided, excludes)).forEach { assertEquals(it.toString(), false, matches(it)) }
    }

    @Test
    fun anUndecidedSideStaysUndecidedWhenTheOtherDoesNotDecide() {
        listOf(PredicateExpr.Or(excludes, undecided), PredicateExpr.Or(undecided, excludes)).forEach { assertNull(it.toString(), matches(it)) }
        listOf(PredicateExpr.And(selects, undecided), PredicateExpr.And(undecided, selects)).forEach { assertNull(it.toString(), matches(it)) }
    }

    private fun matches(predicate: PredicateExpr): Boolean? = ArrayTypeFacts.matches(array, predicate) { null }
}
