package io.github.archunitlens.inspections

import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.FixtureModule
import io.github.archunitlens.testing.MultiModuleProjectDescriptor
import io.github.archunitlens.testing.addModuleFile
import io.github.archunitlens.testing.cleanMultiModuleFiles
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Path

/**
 * Rules in a project of several modules whose classes share a root package. ArchUnit imports only the classes on the
 * test runtime classpath of the module the test class runs in.
 */
class ModuleBoundaryInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = MultiModuleProjectDescriptor

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        ARCHUNIT_STUBS.forEach { (path, source) -> project.addModuleFile(FixtureModule.ARCHUNIT, path, Path.of(source).toFile().readText()) }
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    override fun tearDown() {
        try {
            project.cleanMultiModuleFiles()
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    /**
     * Today's behavior, which ArchUnit does not share: module a does not depend on module b, so the test class of a
     * never imports `com.example.target.InB`, yet the rule warns there because its package is in the scope.
     */
    fun testRuleOfModuleAWarnsInUnrelatedModuleBWithTheSamePackage() {
        project.addModuleFile(FixtureModule.A, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inA = project.addModuleFile(FixtureModule.A, "com/example/target/InA.java", target("InA"))
        val inB = project.addModuleFile(FixtureModule.B, "com/example/target/InB.java", target("InB"))
        val inC = project.addModuleFile(FixtureModule.C, "com/example/target/InC.java", target("InC"))

        assertEquals(listOf(RULE), warnedRules(inA))
        assertEquals(listOf(RULE), warnedRules(inC))
        assertEquals(listOf(RULE), warnedRules(inB))
    }

    fun testRuleOfATestSourceSetModuleWarnsInTheMainSourceSetModule() {
        project.addModuleFile(FixtureModule.APP_TEST, "com/example/arch/ArchitectureTest.java", ruleClass("com.example.target"), test = true)
        val inMain = project.addModuleFile(FixtureModule.APP_MAIN, "com/example/target/InMain.java", target("InMain"))
        val outside = project.addModuleFile(FixtureModule.APP_MAIN, "com/example/other/Outside.java", target("Outside", "com.example.other"))

        assertEquals(listOf(RULE), warnedRules(inMain))
        assertEquals(emptyList<String>(), warnedRules(outside))
    }

    private fun warnedRules(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting().archUnitLensWarningsByRule().map { it.first }
    }

    private companion object {
        const val RULE = "must_be_interfaces"

        fun ruleClass(scope: String) = """
            package com.example.arch;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @AnalyzeClasses(packages = "$scope")
            public class ArchitectureTest {
                @ArchTest
                static final ArchRule $RULE = classes().should().beInterfaces();
            }
        """.trimIndent()

        fun target(
            name: String,
            packageName: String = "com.example.target",
        ) = "package $packageName; public class $name {}"

        val ARCHUNIT_STUBS = listOf(
            "com/tngtech/archunit/lang/ArchRule.java" to "src/test/testData/archunitEntryPoints/lang/ArchRule.java",
            "com/tngtech/archunit/lang/syntax/ArchRuleDefinition.java" to "src/test/testData/archunitEntryPoints/lang/syntax/ArchRuleDefinition.java",
            "com/tngtech/archunit/lang/syntax/elements/GivenClasses.java" to "src/test/testData/archunitEntryPoints/lang/syntax/elements/GivenClasses.java",
            "com/tngtech/archunit/junit/AnalyzeClasses.java" to "src/test/testData/executionScope/stubs/AnalyzeClasses.java",
            "com/tngtech/archunit/junit/ArchTest.java" to "src/test/testData/executionScope/stubs/ArchTest.java",
            "java/lang/annotation/Retention.java" to "src/test/testData/executionScope/stubs/Retention.java",
            "java/lang/annotation/RetentionPolicy.java" to "src/test/testData/executionScope/stubs/RetentionPolicy.java",
        )
    }
}
