package io.github.archunitlens.inspections

import com.intellij.openapi.components.service
import com.intellij.psi.PsiClass
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Pins the interface naming rule on a class that is not an interface and whose assignability cannot be decided
 * because its superclass does not resolve, written once as `beInterfaces().andShould().beAssignableTo(...)` and once
 * with its conditions swapped.
 */
class InterfaceNamingUnknownAssignabilityInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject(
            "com/example/shared/BasePort.java",
            testData("javaSources/interfaceNamingUnknownAssignability/BasePort.java"),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            testData("archrules/interfaceNamingUnknownAssignability.java"),
        )
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 2, discoveries.count { it.liveRule != null })
    }

    /**
     * Both forms report the definite "must be an interface" whatever the assignability is, because a conjunct that is
     * definitely violated fails the rule; `PlainPort` shows that both forms report both conjuncts when both are decided.
     */
    fun testDefiniteMissingInterfaceNextToUnknownAssignability() {
        myFixture.configureByText("Ports.java", testData("javaSources/interfaceNamingUnknownAssignability/Ports.java"))

        assertEquals(
            listOf(
                "ports_are_base_ports: GeneratedPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports: PlainPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports: PlainPort: $MUST_BE_ASSIGNABLE",
                "ports_are_base_ports_twin: GeneratedPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports_twin: PlainPort: $MUST_BE_INTERFACE",
                "ports_are_base_ports_twin: PlainPort: $MUST_BE_ASSIGNABLE",
            ).sorted(),
            warnings(),
        )
    }

    /**
     * Both forms report the same details on the same class name, so each detail is one warning that names both rules
     * and navigates to each.
     */
    fun testRulesReportingTheSameDetailOnTheSameNameShareOneWarning() {
        myFixture.configureByText("Ports.java", testData("javaSources/interfaceNamingUnknownAssignability/Ports.java"))

        val onPlainPort = myFixture.checkedHighlighting(UNRESOLVED_SUPERCLASS)
            .filter { violatedRuleNames(it.description) != null }
            .filter { myFixture.file.text.substring(it.startOffset, it.endOffset) == "PlainPort" }
            .map { info ->
                val fixes = mutableListOf<String>()
                info.findRegisteredQuickFix { descriptor, _ ->
                    fixes += descriptor.action.text
                    null
                }
                withoutRequirements(info.description).orEmpty().lines() to fixes.sorted()
            }
            .sortedBy { it.first.joinToString("\n") }

        assertEquals(
            listOf(MUST_BE_INTERFACE, MUST_BE_ASSIGNABLE).map { detail ->
                listOf(
                    ruleLinePrefix(label("ports_are_base_ports")),
                    ruleLinePrefix(label("ports_are_base_ports_twin")),
                    detail,
                ) to
                    listOf(
                        ArchUnitLensBundle.message("quickfix.goto.name", label("ports_are_base_ports")),
                        ArchUnitLensBundle.message("quickfix.goto.name", label("ports_are_base_ports_twin")),
                    )
            }.sortedBy { it.first.joinToString("\n") },
            onPlainPort,
        )
    }

    /** The label of a rule of the `ArchitectureRules` fixture class. */
    private fun label(ruleName: String) = "ArchitectureRules.$ruleName"

    /** Each rule of each warning as `rule: enclosing class: detail`, sorted, keeping duplicates. */
    private fun warnings(): List<String> = myFixture.checkedHighlighting(UNRESOLVED_SUPERCLASS)
        .flatMap { info ->
            val rules = violatedRuleNames(info.description).orEmpty()
            val details = violationLines(info.description).joinToString(" / ")
            val owner = PsiTreeUtil.getParentOfType(myFixture.file.findElementAt(info.startOffset), PsiClass::class.java)
            rules.map { rule -> "$rule: ${owner?.name}: $details" }
        }
        .sorted()

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private companion object {
        val UNRESOLVED_SUPERCLASS = ExpectedErrors("a superclass that does not resolve", "com.example.gen.MissingBase")
        val MUST_BE_INTERFACE: String = ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")
        val MUST_BE_ASSIGNABLE: String = ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.shared.BasePort")
    }
}
