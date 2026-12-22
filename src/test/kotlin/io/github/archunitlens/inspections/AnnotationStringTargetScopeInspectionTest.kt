package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withContentRoot

/**
 * A String target of a direct annotation condition is compared by name, as ArchUnit compares it with the class file, so
 * it needs no class in the scope of the rule file. The rule file is in the production source root and the annotation and
 * the classes in a test source root, which the rule file cannot see: the direct condition still warns where the class
 * resolves the annotation, while the meta-annotation form, which must walk the annotation, stays unresolved.
 */
class AnnotationStringTargetScopeInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "com/example/rules/ArchitectureRules.java",
            """
                package com.example.rules;

                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @AnalyzeClasses(packages = "")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule $DIRECT = noClasses()
                            .that().resideInAPackage("..domain..")
                            .should().beAnnotatedWith("$ENTITY");

                    @ArchTest
                    static final ArchRule $META = classes()
                            .that().resideInAPackage("..domain..")
                            .should().notBeMetaAnnotatedWith("$ENTITY");
                }
            """.trimIndent(),
        )
    }

    fun testDirectAnnotationStringWarnsWhereOnlyTheClassResolvesTheAnnotation() {
        myFixture.withContentRoot(module, "class-side-annotations", ContentRootKind.TEST_SOURCE) { root ->
            VfsTestUtil.createFile(
                root,
                "com/example/only/Entity.java",
                "package com.example.only;\n\npublic @interface Entity {\n}\n",
            )
            val order = VfsTestUtil.createFile(root, "com/example/domain/Order.java", "package com.example.domain;\n\n@$ENTITY\nclass Order {\n}\n")
            val plain = VfsTestUtil.createFile(root, "com/example/domain/Plain.java", "package com.example.domain;\n\nclass Plain {\n}\n")

            val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }
            assertNotNull(discoveries.getValue(DIRECT).liveRule)
            assertEquals(
                UnsupportedReason.UnresolvedSymbol("notBeMetaAnnotatedWith", ENTITY),
                (discoveries.getValue(META).descriptor.supportStatus as SupportStatus.Unsupported).reason,
            )
            assertEquals(listOf("$DIRECT: @$ENTITY"), warnings(order))
            assertEquals(emptyList<String>(), warnings(plain))
        }
    }

    /** Looks the PSI file up again on every call because a source root change invalidates PSI of the files below it. */
    private fun warnings(virtualFile: VirtualFile): List<String> {
        val file = requireNotNull(psiManager.findFile(virtualFile)) { "Expected PSI for $virtualFile" }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        return holder.results.flatMap { result ->
            violatedRuleNames(result.descriptionTemplate).orEmpty().map { "$it: ${result.psiElement.text}" }
        }
    }

    private companion object {
        const val ENTITY = "com.example.only.Entity"
        const val DIRECT = "domain_must_not_be_Entity"
        const val META = "domain_must_not_be_meta_annotated_with_Entity"
    }
}
