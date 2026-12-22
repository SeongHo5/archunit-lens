package io.github.archunitlens.inspections

import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkProjectDescriptor
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Issues #284 and #344: code-access rules do not warn on an access that javac removes because a constant condition
 * makes it unreachable, or that its code generator skips after a constant operand of a condition, and still warn on
 * the code that the same condition selects. The verdicts per class are compared with real ArchUnit in the
 * `constantConditionAccess/removedBranches` and `dependencyBan/generatorFoldedCondition` oracle scenarios; these tests
 * pin the locations.
 */
class ConstantConditionBranchesInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject("com/example/infrastructure/Infra.java", testData("Infra.java"))
        listOf("ArchitectureRules", "Branches", "UnknownConditions", "RemovedConjunct", "GeneratorSkipped").forEach { name ->
            myFixture.addFileToProject("com/example/$name.java", testData("$name.java"))
        }
    }

    /**
     * The removed `if` branches, `?:` operands, and right operands of `&&` and `||` stay silent, with a constant of the
     * class, of another class, and of a `final` local variable; the selected branches and operands warn. The detail of an
     * `assert` that always holds is removed, that of one that always fails warns.
     */
    fun testAccessesThatJavacRemovesForAConstantConditionDoNotWarnUnlikeTheSelectedOnes() {
        assertEquals(
            listOf(
                "Infra.level = 2;" to "no_enabled_and_level",
                "Infra.level = 2;" to "no_level",
                "new Infra();" to "no_constructor",
                "return DEBUG ? new Infra() : Infra.enabled();" to "no_enabled",
                "return DEBUG ? new Infra() : Infra.enabled();" to "no_enabled_and_level",
                "return Infra.level > 0 && DEBUG;" to "no_enabled_and_level",
                "return Infra.level > 0 && DEBUG;" to "no_level",
                "assert DEBUG : new Infra();" to "no_constructor",
            ),
            warningsIn("Branches"),
        )
    }

    /**
     * A condition that is no constant expression keeps the access: a non-final or boxed field, a parameter, a local
     * variable that is only effectively final, and a `final` local variable with an initializer that is not constant.
     */
    fun testAccessesUnderAConditionThatIsNotConstantWarn() {
        assertEquals(
            listOf(
                "Infra.enabled();" to "no_enabled",
                "Infra.enabled();" to "no_enabled_and_level",
                "Infra.level = 3;" to "no_enabled_and_level",
                "Infra.level = 3;" to "no_level",
                "boolean checked = flag && Infra.enabled();" to "no_enabled",
                "boolean checked = flag && Infra.enabled();" to "no_enabled_and_level",
                "Infra.level = 4;" to "no_enabled_and_level",
                "Infra.level = 4;" to "no_level",
                "new Infra();" to "no_constructor",
            ),
            warningsIn("UnknownConditions"),
        )
    }

    /** A removed access does not satisfy a conjunct of `andShould()`, so only the single rule of the kept call warns. */
    fun testRemovedAccessDoesNotCompleteAConjunctionOfAccessConditions() {
        assertEquals(listOf("Infra.enabled();" to "no_enabled"), warningsIn("RemovedConjunct"))
    }

    /**
     * Code that javac's code generator does not generate after a constant operand of a condition that is no constant
     * expression stays silent: the branch that an always false or always true condition does not take, the operands
     * after the constant, the body and the update of a `while` or `for` loop that is always false, and the detail of an
     * `assert` that always holds. The operands
     * before the constant, the body of a `do` loop, the other operand of a non-short-circuit operator, and the code
     * of a local or anonymous class declared in the skipped code warn.
     */
    fun testAccessesThatTheCodeGeneratorSkipsAfterAConstantOperandDoNotWarnUnlikeTheGeneratedOnes() {
        assertEquals(
            listOf(
                "Infra.level = 2;",
                "Infra.level = 3;",
                "Infra.level = 5;",
                ": (Infra.level = 8);",
                "Infra.level = 9;",
                "Infra.level = 10;",
                "boolean beforeConstant = (Infra.level = 15) > 0 && DEBUG;",
                "boolean otherOperator = flag && DEBUG || (Infra.level = 16) > 0;",
                "boolean notShortCircuit = flag & DEBUG & (Infra.level = 17) > 0;",
                "for (Infra.level = 21; flag && DEBUG; ) {",
                "Infra.level = 22;",
                "Infra.level = 23;",
                "assert flag && ON : Infra.level = 29;",
                "assert (Infra.level = 30) > 0 || ON;",
                "Infra.level = 25;",
                "Infra.level = 26;",
            ).map { it to "no_level" },
            warningsIn("GeneratorSkipped").filter { (_, rule) -> rule == "no_level" },
        )
    }

    private fun warningsIn(className: String): List<Pair<String, String>> {
        myFixture.configureFromTempProjectFile("com/example/$className.java")
        val document = myFixture.editor.document
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .map { (rule, warning) ->
                val line = document.getLineNumber(warning.startOffset)
                val lineText = document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
                Triple(warning.startOffset, lineText.trim(), rule)
            }
            .sortedWith(compareBy({ it.first }, { it.third }))
            .map { (_, lineText, rule) -> lineText to rule }
    }

    private fun testData(name: String): String = Path.of("src/test/testData/codeAccess/constantConditions", name).toFile().readText()
}
