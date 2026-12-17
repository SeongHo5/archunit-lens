package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Test

/** The scope of a rule that several test classes run: a path whose scope cannot be proven never widens it. */
class AnalyzeScopeUnionTest {
    private val a = AnalyzeScope.Packages(listOf("com.a"))
    private val b = AnalyzeScope.Packages(listOf("com.b", "com.a"))

    @Test
    fun allPackagesAbsorbEveryOtherScope() {
        assertEquals(AnalyzeScope.All, AnalyzeScope.union(listOf(a, AnalyzeScope.All, AnalyzeScope.Unknown)))
    }

    @Test
    fun packageListsJoinWithoutDuplicates() {
        assertEquals(AnalyzeScope.Packages(listOf("com.a", "com.b")), AnalyzeScope.union(listOf(a, b)))
    }

    @Test
    fun importOptionsStayOnlyWhenEveryPathHasTheSame() {
        val noTests = setOf(BuiltInImportOption.DO_NOT_INCLUDE_TESTS)
        val aWithoutTests = a.copy(importOptions = noTests)
        val bWithoutTests = b.copy(importOptions = noTests)

        assertEquals(AnalyzeScope.Packages(listOf("com.a", "com.b"), noTests), AnalyzeScope.union(listOf(aWithoutTests, bWithoutTests)))
        assertEquals(AnalyzeScope.Packages(listOf("com.a", "com.b")), AnalyzeScope.union(listOf(aWithoutTests, b)))
        assertEquals(aWithoutTests, AnalyzeScope.union(listOf(AnalyzeScope.Unknown, aWithoutTests)))
    }

    @Test
    fun unknownAddsNothingAndStaysUnknownAlone() {
        assertEquals(a, AnalyzeScope.union(listOf(AnalyzeScope.Unknown, a)))
        assertEquals(AnalyzeScope.Unknown, AnalyzeScope.union(listOf(AnalyzeScope.Unknown, AnalyzeScope.Unknown)))
    }
}
