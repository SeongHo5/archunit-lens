package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.ide.scratch.ScratchRootType
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.markContentRoot
import io.github.archunitlens.testing.withContentRoot

/**
 * The inspection reports only Java files under Java source roots. The visitor is driven directly because the platform's
 * Java highlighting filter already refuses files outside Java source roots, which would hide the gate. Scratch files
 * are exempt from that filter, so they are the case where the gate itself decides.
 * Each no-warning check has a positive control using the same rule and a violating class under a Java source root.
 */
class ArchUnitLensSourceRootInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
            package com.example;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            class ArchitectureRules {
                @ArchTest
                static final ArchRule controller_classes_should_end_with_controller =
                        classes().that().resideInAPackage("..controller..")
                                .should().haveSimpleNameEndingWith("Controller");
            }
            """.trimIndent(),
        )
    }

    fun testWarnsInProductionSourceRootAndNotInContentRootThatIsNotSourceRoot() {
        assertEquals(1, warningCount(addControlClass()))

        myFixture.withContentRoot(module, "template-content", ContentRootKind.CONTENT) { root ->
            assertEquals(0, warningCount(addViolatingClass(root)))
        }
    }

    fun testWarnsInFileInTestSourceRoot() {
        myFixture.withContentRoot(module, "extra-test", ContentRootKind.TEST_SOURCE) { root ->
            assertEquals(1, warningCount(addViolatingClass(root)))
        }
    }

    fun testNoWarningInJavaFileUnderResourceRoot() {
        assertEquals(1, warningCount(addControlClass()))

        myFixture.withContentRoot(module, "template-resources", ContentRootKind.PRODUCTION_RESOURCE) { root ->
            assertEquals(0, warningCount(addViolatingClass(root)))
        }
    }

    fun testNoWarningInJavaScratchFile() {
        assertEquals(1, warningCount(addControlClass()))

        val scratch = WriteAction.computeAndWait<VirtualFile, RuntimeException> {
            requireNotNull(
                ScratchRootType.getInstance().createScratchFile(
                    project,
                    "ScratchApi.java",
                    JavaLanguage.INSTANCE,
                    violatingClass("ScratchApi"),
                ),
            ) { "Expected a scratch file" }
        }
        try {
            assertEquals(0, warningCount(scratch))
        } finally {
            WriteAction.runAndWait<RuntimeException> { scratch.delete(this) }
        }
    }

    fun testChangingSourceRootMarkingTogglesWarningWithoutEditingTheFile() {
        myFixture.withContentRoot(module, "template-content", ContentRootKind.CONTENT) { root ->
            val violator = addViolatingClass(root)
            assertEquals(0, warningCount(violator))

            module.markContentRoot(root, ContentRootKind.PRODUCTION_SOURCE)
            assertEquals(1, warningCount(violator))

            module.markContentRoot(root, ContentRootKind.CONTENT)
            assertEquals(0, warningCount(violator))
        }
    }

    private fun addControlClass(): VirtualFile = myFixture.addFileToProject(
        "src/test/java/com/example/controller/ControlApi.java",
        violatingClass("ControlApi"),
    ).virtualFile

    private fun addViolatingClass(root: VirtualFile): VirtualFile = VfsTestUtil.createFile(root, "com/example/controller/UserApi.java", violatingClass("UserApi"))

    /** Looks the PSI file up again on every call because a source root change invalidates PSI of the files below it. */
    private fun warningCount(virtualFile: VirtualFile): Int {
        val file = requireNotNull(psiManager.findFile(virtualFile)) { "Expected PSI for $virtualFile" }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        val prefix = ArchUnitLensBundle.message("inspection.problem.message", "")
        return holder.results.count { it.descriptionTemplate.startsWith(prefix) }
    }

    private fun violatingClass(name: String): String = "package com.example.controller;\n\nclass $name {\n}\n"
}
