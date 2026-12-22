package io.github.archunitlens.rules.evaluator

import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleSource
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations

/** The fixture of a test that parses a rule and evaluates it on source classes with an evaluator of a subject. */
abstract class RuleEvaluatorTestCase : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
    }

    protected inline fun <reified T> parseRule(code: String): T {
        val source = findSingleSource(code)
        return ArchRuleParser.discover(source)?.liveRule as? T ?: error("Expected ${T::class.simpleName}")
    }

    protected fun findSingleSource(code: String): ArchRuleSource {
        val file = configureJava(code)
        val sources = ArchRuleSourceFinder.findInFile(file)
        assertEquals(1, sources.size)
        return sources.single() as ArchRuleSource
    }

    protected fun configureJava(code: String): PsiFile = myFixture.configureByText("ArchitectureRules.java", code)

    protected fun addJavaClass(
        path: String,
        code: String,
    ) = (myFixture.addFileToProject(path, code) as PsiJavaFile).classes.single()

    protected fun assertMetaAnnotationResults(
        annotations: Array<PsiAnnotation>,
        matches: (PsiAnnotation) -> Boolean,
    ) {
        val expected = mapOf(
            "Proxy" to true,
            "Transactional" to true,
            "ComposedTransactional" to true,
            "DeepComposedTransactional" to true,
            "CyclicProxyA" to true,
            "CyclicUnrelatedA" to false,
            "Unrelated" to false,
            "Unresolved" to false,
        )

        annotations.forEach { annotation ->
            val simpleName = annotation.nameReferenceElement?.referenceName ?: error("Expected annotation name")
            assertEquals(simpleName, expected.getValue(simpleName), matches(annotation))
        }
    }
}
