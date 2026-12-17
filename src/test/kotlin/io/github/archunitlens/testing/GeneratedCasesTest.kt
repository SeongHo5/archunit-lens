package io.github.archunitlens.testing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeneratedCasesTest {
    @Test
    fun generatesEachCaseFromItsSeedAndIndexOnly() {
        val first = GeneratedCases.generate(SEED, 20) { random, _ -> List(5) { random.nextInt(1000) } }
        val again = GeneratedCases.generate(SEED, 40) { random, _ -> List(5) { random.nextInt(1000) } }

        assertEquals(first, again.take(20))
        assertNotEquals(first, GeneratedCases.generate(SEED + 1, 20) { random, _ -> List(5) { random.nextInt(1000) } })
    }

    @Test
    fun generatesDistinctCasesUpToTheDrawLimit() {
        val distinct = GeneratedCases.generateDistinct(SEED, 10, maxDraws = 1000) { random -> random.nextInt(12) }

        assertEquals(10, distinct.toSet().size)
        assertEquals(distinct, GeneratedCases.generateDistinct(SEED, 10, maxDraws = 1000) { random -> random.nextInt(12) })
        val tooFew = runCatching { GeneratedCases.generateDistinct(SEED, 13, maxDraws = 1000) { random -> random.nextInt(12) } }
        assertTrue(tooFew.exceptionOrNull().toString(), tooFew.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun reportsTheSeedTheFirstFailingIndexAndTheShrunkInput() {
        val cases = listOf(listOf(1, 2), listOf(3, 9, 4, 9), listOf(9))
        val thrown = runCatching {
            GeneratedCases.assertInvariant(
                "no nine",
                SEED,
                cases,
                problemOf = { values -> "contains 9".takeIf { 9 in values } },
                shrinkCandidates = GeneratedCases::withoutOneElement,
            )
        }.exceptionOrNull()

        assertTrue("Expected an AssertionError, got $thrown", thrown is AssertionError)
        val error = thrown?.message.orEmpty()

        assertTrue(error, error.contains("Invariant violated: no nine"))
        assertTrue(error, error.contains("seed=$SEED, cases=3, failing=2, first failing case index=1"))
        assertTrue(error, error.contains("input:  [3, 9, 4, 9]"))
        assertTrue(error, error.contains("shrunk: [9]"))
    }

    @Test
    fun stopsShrinkingWhenCandidatesNeverRunOut() {
        var checks = 0
        val (shrunk, _) = GeneratedCases.shrink(
            input = 0,
            problem = "always",
            shrinkCandidates = { value -> listOf(value + 1) },
            problemOf = {
                checks++
                "always"
            },
        )

        assertEquals(GeneratedCases.MAX_SHRINK_CHECKS, checks)
        assertEquals(GeneratedCases.MAX_SHRINK_CHECKS, shrunk)
    }

    private companion object {
        const val SEED = 151L
    }
}
