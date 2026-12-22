package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiClass
import com.intellij.psi.PsiTypeParameter
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * A leaf on the full name of a local or anonymous class is decided only when its verdict does not depend on the numbers
 * that javac assigns. The verdicts here are compared with those on the names with every combination of some numbers; the
 * `fullName/unnamedClasses` oracle scenario compares them with ArchUnit.
 */
class BinaryNameShapeTest : BasePlatformTestCase() {
    fun testShapeFollowsTheNameThatJavacWrites() {
        val file = myFixture.configureByText(
            "Outer.java",
            """
            package com.example;
            class Outer<T> {
                static class Member {}
                Object field = new Object() { class Part {} };
                void run() { class Local { Object nested = new Object() {}; } }
                Thread thread = new Thread(new Runnable() { public void run() {} }) {};
            }
            """.trimIndent(),
        )
        val names = PsiTreeUtil.findChildrenOfType(file, PsiClass::class.java)
            .filter { it !is PsiTypeParameter }
            .map { aClass -> checkNotNull(ClassDeclarationFacts.binaryNameShape(aClass)) { "no shape for ${aClass.text}" } }

        assertEquals(
            listOf(
                BinaryNameShape(listOf("com.example.Outer")),
                BinaryNameShape(listOf("com.example.Outer\$Member")),
                BinaryNameShape(listOf("com.example.Outer\$", "")),
                BinaryNameShape(listOf("com.example.Outer\$", "\$Part")),
                BinaryNameShape(listOf("com.example.Outer\$", "Local")),
                BinaryNameShape(listOf("com.example.Outer\$", "Local\$", "")),
                BinaryNameShape(listOf("com.example.Outer\$", "")),
                // The argument of an anonymous class creation is created by the class around the creation.
                BinaryNameShape(listOf("com.example.Outer\$", "")),
            ),
            names,
        )
    }

    fun testPatternIsDecidedExactlyWhenEveryNumberGivesTheSameVerdict() {
        val verdicts = HashMap<Boolean?, Int>()
        SHAPES.forEach { parts ->
            val names = namesOf(parts)
            PATTERNS.forEach { pattern ->
                val regex = Regex(pattern)
                val expected = names.map(regex::matches).toSet().singleOrNull()
                val actual = BinaryNameShape(parts).matches(regex)
                assertEquals("$pattern on $parts", expected, actual)
                verdicts.merge(actual, 1, Int::plus)
            }
        }
        listOf(true, false, null).forEach { verdict -> assertTrue("$verdicts", (verdicts[verdict] ?: 0) > 5) }
    }

    /** A pattern that tells one digit from another or counts them, or that has a construct with another meaning, is never decided. */
    fun testPatternOutsideOfTheReadFormsIsUndecided() {
        listOf(
            "com\\.v2\\..*",
            ".*[0-5].*",
            "com.example.Outer\\$1",
            "com\\.example\\.Outer.{2}",
            "(?i)com\\.example\\..*",
            "(?=com).*",
            "com\\.example\\..*+",
            "com\\.example\\.\\QOuter\\E.*",
            "com\\.example\\.[a-z&&[^b]].*",
            "(com)\\.example\\.\\1.*",
            "com\\b.*",
        ).forEach { pattern -> assertNull(pattern, BinaryNameShape(SHAPES.first()).matches(Regex(pattern))) }
        // A name without a number is matched as it is.
        assertEquals(true, BinaryNameShape(listOf("com.v2.Outer")).matches(Regex("(?i)COM\\.v2\\..*")))
    }

    fun testNameIsExcludedWhenNoNumberGivesIt() {
        val local = BinaryNameShape(listOf("com.example.Outer\$", "Local"))
        assertNull(local.isNamed("com.example.Outer\$1Local"))
        assertNull(local.isNamed("com.example.Outer\$12Local"))
        listOf("com.example.Outer", "com.example.Outer\$Local", "com.example.Outer\$0Local", "com.example.Outer\$1", "com_example.Outer\$1Local").forEach {
            assertEquals(it, false, local.isNamed(it))
        }
        val named = BinaryNameShape(listOf("com.example.Outer"))
        assertEquals(true, named.isNamed("com.example.Outer"))
        assertEquals(false, named.isNamed("com.example.Outer\$1"))
    }

    private companion object {
        val SHAPES = listOf(
            listOf("com.example.Outer\$", ""),
            listOf("com.example.Outer\$", "Local"),
            listOf("com.example.Outer\$", "\$Part"),
            listOf("com.example.Outer\$", "Local\$", ""),
            listOf("[Lcom.example.v2.Outer\$", "Row;"),
        )

        val PATTERNS = listOf(
            ".*",
            "com\\.example\\..*",
            "com\\.example\\..*|java\\..*",
            "^com\\.example\\..*$",
            "org\\..*",
            "(org|com)\\.(?:example|other)\\..+",
            ".*\\.example\\..*",
            ".*\\.other\\..*",
            ".*Local",
            ".*Impl",
            ".*(Local|Part).*",
            ".*\\$\\d+",
            ".*\\$\\d+Local",
            ".*\\$\\d+[A-Z]\\w*",
            "com\\.example\\.\\w+",
            "com\\.example\\.[^.]*",
            "com\\.example\\.[^$]*",
            "com\\.example\\.Outer(\\$[A-Z]\\w*)*",
            "com\\.example\\.Outer(\\$\\w+)*",
            "com\\.example\\.Outer(\\$(\\w+)*)*",
            "com\\.example\\.Outer",
            "com\\.example\\.Outer\\$",
            // Two digits at least, or three in all: a number of one digit does not match, a longer one does.
            "com\\.example\\.Outer\\$\\d+\\w+",
            "com\\.example\\.Outer\\$.+.+.+",
            "com\\.example\\.Outer\\$\\d+?\\d+?\\D*",
            "com\\.example\\.Outer\\$\\d+Local\\$\\d+\\d+",
            "\\[Lcom\\.example\\..*;?",
            "\\[?L?com\\.example\\..*",
            "[\\w.$]*",
            "[^\\d]*",
            "[\\[\\]L]*com.*",
        )

        val NUMBERS = listOf("1", "2", "9", "10", "11", "57", "100", "1234", "98765")

        fun namesOf(parts: List<String>): List<String> = parts.drop(1).fold(listOf(parts.first())) { prefixes, part ->
            prefixes.flatMap { prefix -> NUMBERS.map { number -> prefix + number + part } }
        }
    }
}
