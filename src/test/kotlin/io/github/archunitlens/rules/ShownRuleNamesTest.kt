package io.github.archunitlens.rules

import junit.framework.TestCase

/** Rules shown together keep their short name unless another of them has the same one; then both show the package. */
class ShownRuleNamesTest : TestCase() {
    fun testQualifiedLabelAddsThePackageToTheLabel() {
        assertEquals("com.a.ArchitectureTest.services_x", field("com.a.ArchitectureTest", "services_x").qualifiedLabel)
        assertEquals("com.a.Outer.Inner.rule", field("com.a.Outer\$Inner", "rule").qualifiedLabel)
        assertEquals("com.a.Rules.check()", RuleId("com.a.Rules", RuleMemberKind.METHOD, "check").qualifiedLabel)
        assertEquals("Rules.rule", field("Rules", "rule").qualifiedLabel)
        assertEquals("rule", field(null, "rule").qualifiedLabel)
    }

    fun testUniqueShortNamesStayShort() {
        val alpha = field("com.a.AlphaRules", "rule")
        val zeta = field("com.b.ZetaRules", "rule")

        assertEquals(mapOf(alpha to "AlphaRules.rule", zeta to "ZetaRules.rule"), shownRuleNames(listOf(alpha, zeta)))
    }

    fun testCollidingSimpleNamesInTwoPackagesShowThePackageAndOthersStayShort() {
        val first = field("com.a.ArchitectureTest", "services_x")
        val second = field("com.b.ArchitectureTest", "services_x")
        val other = field("com.a.ArchitectureTest", "services_y")

        assertEquals(
            mapOf(
                first to "com.a.ArchitectureTest.services_x",
                second to "com.b.ArchitectureTest.services_x",
                other to "ArchitectureTest.services_y",
            ),
            shownRuleNames(listOf(first, second, other)),
        )
    }

    fun testCollidingNestedClassesShowThePackageAndTheOuterClass() {
        val first = field("com.a.Outer\$Inner", "rule")
        val second = field("com.b.Outer\$Inner", "rule")

        assertEquals(
            mapOf(first to "com.a.Outer.Inner.rule", second to "com.b.Outer.Inner.rule"),
            shownRuleNames(listOf(first, second)),
        )
    }

    fun testDefaultPackageClassCollidingWithAPackagedClassKeepsItsShortName() {
        val unpackaged = field("ArchitectureTest", "rule")
        val packaged = field("com.a.ArchitectureTest", "rule")

        assertEquals(
            mapOf(unpackaged to "ArchitectureTest.rule", packaged to "com.a.ArchitectureTest.rule"),
            shownRuleNames(listOf(unpackaged, packaged)),
        )
    }

    /** The same binary name declared in two files gives equal ids, which keep one name; see [shownRuleNames]. */
    fun testEqualIdsKeepTheShortName() {
        val id = field("com.a.ArchitectureTest", "rule")
        val equalId = field("com.a.ArchitectureTest", "rule")

        assertEquals(mapOf(id to "ArchitectureTest.rule"), shownRuleNames(listOf(id, equalId)))
    }

    fun testMethodNextToAFieldOfTheSameNameKeepsItsShortName() {
        val field = field("com.a.Rules", "rule")
        val method = RuleId("com.a.Rules", RuleMemberKind.METHOD, "rule")

        assertEquals(mapOf(field to "Rules.rule", method to "Rules.rule()"), shownRuleNames(listOf(field, method)))
    }

    private fun field(declaringClass: String?, name: String) = RuleId(declaringClass, RuleMemberKind.FIELD, name)
}
