package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.evaluator.ClassHierarchySession
import io.github.archunitlens.testing.RealJdkProjectDescriptor
import io.github.archunitlens.testing.addArchUnitArchitecturesDeclaration
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.ui.EvaluationExplanationFormatter

/** The fixture of a test that highlights classes of the layers `web`, `service` and `data` with layer or onion rules. */
abstract class LayerRuleInspectionTestCase : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkProjectDescriptor

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addArchUnitArchitecturesDeclaration()
        myFixture.enableInspections(ArchUnitLensInspection())
        addSource("web", "Page", "public class Page { public static void open() {} }")
        addSource("service", "Shop", "public class Shop { public static void sell() {} }")
        addSource("data", "Table", "public class Table { public static void read() {} }")
        addSource("util", "Texts", "public class Texts { public static void join() {} }")
    }

    protected fun explanation(): String = EvaluationExplanationFormatter.render(EvaluationExplainer.explainClass(project, (myFixture.file as PsiJavaFile).classes.first()))

    protected fun addSource(packageName: String, name: String, declaration: String) {
        myFixture.addFileToProject("com/example/$packageName/$name.java", "package com.example.$packageName; $declaration")
    }

    /** Opens the source of a class in the package `com.example.`[packageName]. */
    protected fun configure(packageName: String, declaration: String) {
        val name = checkNotNull(Regex("(?:class|interface) (\\w+)").find(declaration)).groupValues[1]
        val file = myFixture.addFileToProject("com/example/$packageName/$name.java", "package com.example.$packageName;\n$declaration")
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
    }

    /** Adds the test class [className] for [packages] with the rules [initializers], named `rule0`, `rule1`, and so on after [prefix]. */
    protected fun addRules(
        vararg initializers: String,
        className: String = "LayerRules",
        packages: String = "",
        prefix: String = "rule",
    ) {
        myFixture.addFileToProject(
            "src/test/java/com/example/rules/$className.java",
            """
            package com.example.rules;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
            import static com.tngtech.archunit.library.Architectures.onionArchitecture;
            @com.tngtech.archunit.junit.AnalyzeClasses(packages = {"$packages"}) class $className {
            """.trimIndent() + initializers.withIndex().joinToString("") { (index, initializer) ->
                "\n    @ArchTest static final ArchRule $prefix$index = $initializer;"
            } + "\n}",
        )
    }

    /** The warnings of the configured file in document order, as the rule and the last name of the highlighted text. */
    protected fun warningsByRule(): List<Pair<String, String>> = myFixture.checkedHighlighting().archUnitLensWarningsByRule()
        .sortedWith(compareBy({ (_, info) -> info.startOffset }, { (rule, _) -> rule }))
        .map { (rule, info) -> rule to myFixture.file.text.substring(info.startOffset, info.endOffset).substringAfterLast('.') }

    /** The lines of the first warning in document order that names [rule], which it may share with other rules. */
    protected fun warningLines(rule: String): List<String> = myFixture.checkedHighlighting().archUnitLensWarnings()
        .filter { rule in violatedRuleNames(it.description).orEmpty() }
        .minBy { it.startOffset }
        .description.lines()
}

/** The withheld verdicts of [file], as the rule and the last name of the text of the element. */
internal fun withheld(file: PsiFile): Set<Pair<String, String>> {
    val withheld = WithheldVerdictCollector()
    val holder = ProblemsHolder(InspectionManager.getInstance(file.project), file, true)
    val visitor = ArchUnitLensInspection().buildVisitor(holder, ClassHierarchySession(), withheld = withheld)
    PsiTreeUtil.processElements(file) { element ->
        element.accept(visitor)
        true
    }
    return withheld.found.mapTo(HashSet()) { it.ruleId.name to it.range.substring(file.text).substringAfterLast('.') }
}
