package io.github.archunitlens.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `RuleDslText.kt` is the only code in the main source set that turns rule IR nodes into text, and it writes the
 * notation that its header describes. Which places read it, and that they show the same text, is checked by
 * `ArchUnitLensConditionNotationAgreementTest`.
 */
class RuleDslTextTest {
    @Test
    fun noOtherMainSourceFileRendersRuleIrNodes() {
        val sources = File(MAIN_SOURCES).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val generator = sources.single { it.invariantSeparatorsPath.endsWith(GENERATOR) }
        assertTrue(
            "The guard no longer recognizes the generator; adjust RENDERERS to how $GENERATOR is written",
            RENDERERS.all { it.containsMatchIn(generator.readText()) },
        )
        val others = (sources - generator).associate { file -> file.invariantSeparatorsPath to RENDERERS.filter { it.containsMatchIn(file.readText()) } }
            .filterValues { it.isNotEmpty() }
        assertTrue("Render rule IR nodes with dslText() in $GENERATOR instead: $others", others.isEmpty())
    }

    @Test
    fun selectorCallsTakeTheNextCallAsTheirArgument() {
        assertEquals(
            "dependOnClassesThat(resideInPackages(..adapter.., ..infrastructure..))",
            ConditionExpr.Dependency(DependencyKind.DEPEND_ON, DependencyMode.ANY, PredicateExpr.ResideInPackages(listOf("..adapter..", "..infrastructure.."))).dslText(),
        )
        assertEquals(
            "onlyAccessClassesThat(resideInPackages(..domain..))",
            ConditionExpr.Dependency(DependencyKind.ACCESS, DependencyMode.ONLY, PredicateExpr.ResideInPackages(listOf("..domain.."))).dslText(),
        )
        assertEquals(
            "areDeclaredInClassesThat(resideInPackages(..a..))",
            MemberPredicateExpr.DeclaredInClasses(PredicateExpr.ResideInPackages(listOf("..a.."))).dslText(),
        )
    }

    @Test
    fun codeAccessLeavesShowTheirTargetAsTheArgument() {
        val field = ConditionExpr.AccessField("com.example.A", "f")
        val method = ConditionExpr.CallMethod("com.example.A", "m", listOf("int", "java.lang.String"))
        val constructor = ConditionExpr.CallConstructor("com.example.A", emptyList())

        assertEquals("com.example.A.f", field.dslTarget())
        assertEquals("accessField(com.example.A.f)", field.dslText())
        assertEquals("com.example.A.m(int, java.lang.String)", method.dslTarget())
        assertEquals("callMethod(com.example.A.m(int, java.lang.String))", method.dslText())
        assertEquals("com.example.A()", constructor.dslTarget())
        assertEquals("callConstructor(com.example.A())", constructor.dslText())
    }

    @Test
    fun nodesAreJoinedInSourceOrder() {
        val condition = ConditionExpr.Or(
            ConditionExpr.And(ConditionExpr.BeInterfaces(true), ConditionExpr.HaveModifier(ClassModifier.FINAL, false)),
            ConditionExpr.HaveSimpleNameEndingWith("Impl", required = true),
        )
        assertEquals("((beInterfaces AND notHaveModifier(FINAL)) OR haveSimpleNameEndingWith(Impl))", condition.dslText())
        assertEquals(
            "(bePrivate AND notBeMetaAnnotatedWith(com.example.A))",
            MemberConditionExpr.And(MemberConditionExpr.BePrivate, MemberConditionExpr.BeAnnotatedWith("com.example.A", metaAnnotated = true, required = false)).dslText(),
        )
    }

    @Test
    fun aRawCallIsItsNameWithTheArgumentsItHas() {
        assertEquals("areInterfaces", dslCall("areInterfaces", emptyList()))
        assertEquals("resideInAnyPackage(..a.., ..b..)", dslCall("resideInAnyPackage", listOf("..a..", "..b..")))
    }

    private companion object {
        const val MAIN_SOURCES = "src/main/kotlin"
        const val GENERATOR = "io/github/archunitlens/rules/RuleDslText.kt"

        /**
         * Signs of code that renders rule IR nodes: a function that turns one of the four IR types into a `String`, and
         * the text that joins two nodes. The generator has both, so a second renderer that follows its shape has one too.
         */
        val RENDERERS = listOf(
            Regex("""fun\s+(PredicateExpr|ConditionExpr|MemberPredicateExpr|MemberConditionExpr)\.\w+\(\)\s*:\s*String"""),
            Regex("""\((\$\{[^}]*}|[$]left)\s+(AND|OR|\$\w+)\s+(\$\{[^}]*}|[$]right)\)"""),
        )
    }
}
