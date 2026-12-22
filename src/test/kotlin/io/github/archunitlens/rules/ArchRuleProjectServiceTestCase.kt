package io.github.archunitlens.rules

import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.testData
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed

/** The fixture of a test that looks up rules with [ArchRuleProjectService], with default settings and unchanged project roots. */
abstract class ArchRuleProjectServiceTestCase : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
    }

    protected fun addArchitectureRules(
        fileName: String,
        code: String,
    ): PsiFile = myFixture.addFileToProject("src/test/java/com/example/$fileName", code)

    protected fun classSuffixRule(
        requiredSuffix: String,
        className: String = "ArchitectureRules",
    ): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class $className {
                @ArchTest
                static final ArchRule controller_classes_should_end_with_controller =
                        classes()
                                .that()
                                .resideInAPackage("..controller..")
                                .should()
                                .haveSimpleNameEndingWith("$requiredSuffix");
            }
        """.trimIndent()

    /** Declares `@ArchTest` and the `@AnalyzeClasses` the rule classes carry, so every name of a rule file resolves. */
    protected fun addArchTestAnnotation(): PsiFile {
        myFixture.addFileToProject("src/test/java/com/tngtech/archunit/junit/AnalyzeClasses.java", testData("ruleFileDependencies/AnalyzeClasses.java"))
        return myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            testData("ruleFileDependencies/ArchTest.java"),
        )
    }
}
