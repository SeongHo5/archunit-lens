package io.github.archunitlens.ui

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.components.JBList
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.awt.Component
import java.awt.Container
import java.io.File
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JTextArea

/**
 * Pins the causes that the empty Rule Overview names for a project in which discovery finds no rule.
 */
class ArchUnitLensOverviewEmptyStateTest : BasePlatformTestCase() {
    private val noArchUnitLine = ArchUnitLensBundle.message("overview.empty.cause.noArchUnit")
    private val causeHeader = ArchUnitLensBundle.message("overview.empty.cause.header")
    private val noRulesLine = ArchUnitLensBundle.message("overview.empty.noRules")

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
    }

    fun testMissingArchUnitLibraryIsReportedUntilArchRuleResolves() {
        withOverview { panel ->
            val withoutArchUnit = overviewText(panel)
            assertTrue(withoutArchUnit.contains(noRulesLine))
            assertTrue(withoutArchUnit.contains(causeHeader))
            assertTrue(withoutArchUnit.contains(noArchUnitLine))
            // The empty-state text above says why there is nothing to count, so the header stays hidden.
            assertFalse(descendants(panel).filterIsInstance<JPanel>().single { it.name == RULE_OVERVIEW_SUMMARY_NAME }.isVisible)

            myFixture.addArchUnitEntryPointDeclarations()
            refresh(panel)

            val withArchUnit = overviewText(panel)
            assertTrue(withArchUnit.contains(noRulesLine))
            assertFalse(withArchUnit.contains(noArchUnitLine))
            assertFalse(withArchUnit.contains(causeHeader))
        }
    }

    fun testArchUnitInProjectLibraryCountsAsOnClasspath() {
        withOverview { panel ->
            assertTrue(overviewText(panel).contains(noArchUnitLine))
            assertFalse(isArchUnitOnClasspathInReadAction())

            val libraryRoot = compileArchRuleLibrary()
            ModuleRootModificationUtil.addModuleLibrary(module, "archunit-stub", listOf(libraryRoot.url), emptyList())
            // The new library is scanned and indexed asynchronously; until then the project can still be in smart
            // mode, and a lookup by name finds nothing (issue #306). PsiTestUtil.addLibrary waits the same way.
            IndexingTestUtil.waitUntilIndexesAreReady(project)
            refresh(panel)

            assertTrue(ProjectFileIndex.getInstance(project).isInLibrary(requireNotNull(libraryRoot.findFileByRelativePath("com/tngtech/archunit/lang/ArchRule.class"))))
            assertTrue(isArchUnitOnClasspathInReadAction())
            assertTrue(overviewText(panel).contains(noRulesLine))
            assertFalse(overviewText(panel).contains(noArchUnitLine))
        }
    }

    fun testExcludedCandidatesAreReportedUntilTheExclusionIsRemoved() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("src/test/java/generated/ExcludedRules.java", archRuleFile("ExcludedRules", "excluded_rule"))
        withOverview { panel ->
            val excluded = overviewText(panel)
            assertEquals(0, ruleCount(panel))
            assertTrue(excluded.contains(ArchUnitLensBundle.message("overview.empty.cause.excluded", 1, 0, 1)))
            assertFalse(excluded.contains(noArchUnitLine))
            assertFalse(excluded.contains(ArchUnitLensBundle.message("overview.empty.cause.formMismatch", 1)))

            service<ArchUnitLensSettings>().update { it.excludedPathFragments = "" }
            awaitRefresh()

            assertEquals(1, ruleCount(panel))
            assertFalse(overviewText(panel).contains(causeHeader))
        }
    }

    fun testCandidatesWithoutStaticFinalArchRuleFieldAreReportedUntilOneIsDeclared() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/example/MismatchedRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class MismatchedRules {
                    @ArchTest
                    void rule_method(Object classes) {}

                    @ArchTest
                    ArchRule instance_field = classes().should().haveSimpleNameEndingWith("Rules");
                }
            """.trimIndent(),
        )
        withOverview { panel ->
            val mismatched = overviewText(panel)
            assertEquals(0, ruleCount(panel))
            assertTrue(mismatched.contains(ArchUnitLensBundle.message("overview.empty.cause.formMismatch", 1)))
            // Both members sit under an annotation that does not resolve, so each is counted.
            assertTrue(mismatched.contains(ArchUnitLensBundle.message("overview.empty.cause.unresolvedAnnotation", 2)))
            assertTrue(mismatched.contains(ArchUnitLensBundle.message("overview.scan.unresolvedAnnotation", 2)))
            assertFalse(mismatched.contains(noArchUnitLine))
            assertFalse(mismatched.contains(ArchUnitLensBundle.message("overview.empty.cause.excluded", 1, 0, 1)))

            myFixture.addFileToProject("src/test/java/com/example/ValidRules.java", archRuleFile("ValidRules", "valid_rule"))
            refresh(panel)

            assertEquals(1, ruleCount(panel))
            assertFalse(overviewText(panel).contains(causeHeader))
        }
    }

    fun testArchTestMethodAndInstanceFieldAreListedOnceTheAnnotationResolves() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/example/MismatchedRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                class MismatchedRules {
                    @ArchTest
                    void rule_method(Object classes) {}

                    @ArchTest
                    ArchRule instance_field = classes().should().haveSimpleNameEndingWith("Rules");
                }
            """.trimIndent(),
        )
        withOverview { panel ->
            // Without ArchUnit's @ArchTest only static final ArchRule fields are read, so neither member is listed yet.
            assertEquals(0, ruleCount(panel))
            assertTrue(overviewText(panel).contains(ArchUnitLensBundle.message("overview.empty.cause.formMismatch", 1)))
            assertTrue(overviewText(panel).contains(ArchUnitLensBundle.message("overview.empty.cause.unresolvedAnnotation", 2)))

            myFixture.addFileToProject(
                "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
                "package com.tngtech.archunit.junit; public @interface ArchTest {}",
            )
            refresh(panel)

            assertEquals(2, ruleCount(panel))
            assertFalse(overviewText(panel).contains(causeHeader))
            assertFalse(overviewText(panel).contains(ArchUnitLensBundle.message("overview.scan.unresolvedAnnotation", 2)))
        }
    }

    fun testArchIgnoredMembersAreCountedUntilTheIgnoreIsRemoved() {
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchIgnore.java",
            "package com.tngtech.archunit.junit; public @interface ArchIgnore {}",
        )
        val rules = myFixture.addFileToProject(
            "src/test/java/com/example/IgnoredRules.java",
            archRuleFile("IgnoredRules", "ignored_rule").replace("    @ArchTest\n", "    @com.tngtech.archunit.junit.ArchIgnore\n    @ArchTest\n"),
        )
        withOverview { panel ->
            val ignored = overviewText(panel)
            assertEquals(0, ruleCount(panel))
            assertTrue(ignored.contains(causeHeader))
            assertTrue(ignored.contains(ArchUnitLensBundle.message("overview.empty.cause.archIgnored", 1)))
            assertTrue(ignored.contains(ArchUnitLensBundle.message("overview.scan.archIgnored", 1)))
            assertFalse(ignored.contains(ArchUnitLensBundle.message("overview.empty.cause.unresolvedAnnotation", 1)))

            // Positive control: the same rule without @ArchIgnore is listed and nothing is counted.
            WriteCommandAction.runWriteCommandAction(project) {
                val document = PsiDocumentManager.getInstance(project).getDocument(rules) ?: error("Expected a document for the rule file")
                document.setText(document.text.replace("    @com.tngtech.archunit.junit.ArchIgnore\n", ""))
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }
            refresh(panel)

            assertEquals(1, ruleCount(panel))
            assertFalse(overviewText(panel).contains(ArchUnitLensBundle.message("overview.scan.archIgnored", 1)))
        }
    }

    override fun tearDown() {
        try {
            ModuleRootModificationUtil.updateModel(module) { model ->
                model.moduleLibraryTable.libraries.forEach(model.moduleLibraryTable::removeLibrary)
            }
        } finally {
            super.tearDown()
        }
    }

    private fun compileArchRuleLibrary(): VirtualFile {
        val classes = FileUtil.createTempDirectory("archUnitLibraryClasses", null, true)
        val bytes = ClassWriter(0).apply {
            visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT, ARCH_RULE_INTERNAL_NAME, null, "java/lang/Object", null)
            visitEnd()
        }.toByteArray()
        File(classes, "$ARCH_RULE_INTERNAL_NAME.class").apply {
            parentFile.mkdirs()
            writeBytes(bytes)
        }
        return requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(classes))
    }

    private fun isArchUnitOnClasspathInReadAction(): Boolean = ReadAction.compute<Boolean, RuntimeException> {
        isArchUnitOnClasspath(project)
    }

    private fun withOverview(action: (JPanel) -> Unit) {
        val panel = ArchUnitLensRuleOverviewPanel(project)
        try {
            awaitRefresh()
            action(panel)
        } finally {
            Disposer.dispose(panel)
        }
    }

    private fun archRuleFile(
        className: String,
        ruleName: String,
    ): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            class $className {
                @ArchTest
                static final ArchRule $ruleName = classes().that().resideInAPackage("..controller..")
                        .should().haveSimpleNameEndingWith("Controller");
            }
        """.trimIndent()

    private fun refresh(panel: JPanel) {
        descendants(panel).filterIsInstance<JButton>().single {
            it.text == ArchUnitLensBundle.message("toolwindow.refresh")
        }.doClick()
        awaitRefresh()
    }

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private fun overviewText(panel: JPanel): String = descendants(panel).filterIsInstance<JTextArea>().single().text

    private fun ruleCount(panel: JPanel): Int = descendants(panel).filterIsInstance<JBList<*>>().single().model.size

    private fun descendants(component: Component): List<Component> = listOf(component) +
        if (component is Container) component.components.flatMap(::descendants) else emptyList()
}

private const val ARCH_RULE_INTERNAL_NAME = "com/tngtech/archunit/lang/ArchRule"
