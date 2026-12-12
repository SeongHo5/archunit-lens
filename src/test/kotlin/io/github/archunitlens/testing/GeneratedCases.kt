package io.github.archunitlens.testing

import java.util.Random

/**
 * Random source of one generated case. It wraps [Random], whose algorithm the Java SE specification fixes, so a seed
 * gives the same inputs on every JDK.
 */
internal class CaseRandom(seed: Long) {
    private val random = Random(seed)

    fun nextInt(bound: Int): Int = random.nextInt(bound)

    /** `true` with the probability [numerator] / [denominator]. */
    fun chance(numerator: Int, denominator: Int): Boolean = random.nextInt(denominator) < numerator

    fun <T> pick(values: List<T>): T = values[random.nextInt(values.size)]
}

/**
 * Generator and runner for invariant tests on generated inputs.
 *
 * Case `i` of seed `s` draws from its own [CaseRandom], so it can be generated again without the cases before it.
 * A failure names the invariant, the seed, the index of the first failing case, that case, and the input that
 * shrinking reduced it to. Shrinking is greedy: it moves to the first smaller candidate that still violates the
 * invariant and stops when no candidate does or after [MAX_SHRINK_CHECKS] checks, so it always terminates.
 */
internal object GeneratedCases {
    const val MAX_SHRINK_CHECKS = 300

    fun <T> generate(
        seed: Long,
        count: Int,
        generator: (CaseRandom, Int) -> T,
    ): List<T> = List(count) { index -> generator(CaseRandom(caseSeed(seed, index)), index) }

    /**
     * The first [count] distinct cases that draws `0, 1, ...` of [seed] give, for inputs whose space is small enough that
     * [generate] would repeat many. Fails when [maxDraws] draws do not give [count] distinct cases.
     */
    fun <T> generateDistinct(
        seed: Long,
        count: Int,
        maxDraws: Int,
        generator: (CaseRandom) -> T,
    ): List<T> {
        val cases = LinkedHashSet<T>()
        var draw = 0
        while (cases.size < count) {
            check(draw < maxDraws) { "Only ${cases.size} distinct cases of seed $seed in $maxDraws draws, $count wanted" }
            cases += generator(CaseRandom(caseSeed(seed, draw++)))
        }
        return cases.toList()
    }

    /**
     * Fails when [problems], computed for [cases] in one batch, reports a problem for any case: the first such case is
     * shrunk with [shrinkCandidates] and [problemOf], which checks one input on its own. [problems] defaults to
     * [problemOf] of every case; tests whose check needs a fixture per batch pass the batch result instead.
     */
    fun <T> assertInvariant(
        invariant: String,
        seed: Long,
        cases: List<T>,
        problemOf: (T) -> String?,
        shrinkCandidates: (T) -> List<T> = { emptyList() },
        render: (T) -> String = { it.toString() },
        problems: List<String?> = cases.map(problemOf),
    ) {
        require(problems.size == cases.size) { "One problem entry per case expected" }
        val failing = problems.indices.filter { problems[it] != null }
        if (failing.isEmpty()) return
        val index = failing.first()
        val (shrunk, problem) = shrink(cases[index], problems[index]!!, shrinkCandidates, problemOf)
        throw AssertionError(
            failureMessage(invariant, seed, cases.size, failing.size, index, render(cases[index]), render(shrunk), problem),
        )
    }

    /**
     * Reduces [input], for which [problemOf] reported [problem], to a smaller input that still violates the invariant.
     */
    fun <T> shrink(
        input: T,
        problem: String,
        shrinkCandidates: (T) -> List<T>,
        problemOf: (T) -> String?,
    ): Pair<T, String> {
        var current = input
        var currentProblem = problem
        var checks = 0
        var improved = true
        while (improved && checks < MAX_SHRINK_CHECKS) {
            improved = false
            for (candidate in shrinkCandidates(current)) {
                if (checks++ >= MAX_SHRINK_CHECKS) break
                val candidateProblem = problemOf(candidate) ?: continue
                current = candidate
                currentProblem = candidateProblem
                improved = true
                break
            }
        }
        return current to currentProblem
    }

    fun failureMessage(
        invariant: String,
        seed: Long,
        caseCount: Int,
        failingCount: Int,
        index: Int,
        input: String,
        shrunk: String,
        problem: String,
    ): String = """
        |Invariant violated: $invariant
        |seed=$seed, cases=$caseCount, failing=$failingCount, first failing case index=$index
        |input:  $input
        |shrunk: $shrunk
        |problem: $problem
    """.trimMargin()

    /** Candidates that drop one element of [values], the last element first. */
    fun <E> withoutOneElement(values: List<E>): List<List<E>> = values.indices.reversed().map { dropped ->
        values.filterIndexed { index, _ -> index != dropped }
    }

    /** SplitMix64 finalizer of the seed and the index, so that neighbouring cases draw unrelated values. */
    private fun caseSeed(seed: Long, index: Int): Long {
        var z = seed + (index + 1) * -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}
