package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInsight.intention.impl.ShowIntentionActionsHandler
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.roots.ModuleRootModificationUtil
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.ReadonlyStatusHandler
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.DirectClassInheritorsSearch
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.rules.ArchUnitPackageIdentifiers
import io.github.archunitlens.rules.PackagePattern
import io.github.archunitlens.rules.findClassByBinaryName
import io.github.archunitlens.rules.isInJavaSourceRoot
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withContentRoot
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.io.File
import java.nio.file.Path

/**
 * Runs the rule lint on rules that resolve against the real ArchUnit JAR, because every check requires the call to
 * resolve to an ArchUnit method. `@ArchTest` comes from the `archunit-junit` source stub of the real-library fixtures.
 */
class ArchUnitLensRuleLintInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        addFile("realLibrary/junit/ArchTest.java")
        addFile("realLibrary/junit/AnalyzeClasses.java")
        listOf(
            "SourceOnly.java", "ClassRetained.java", "UnresolvedRetention.java", "Outer.java", "Base.java", "Sub.java",
            "Helpers.java", "Api.java", "ApiImpl.java", "clash/Holder.java", "clash/Inner.java",
        ).forEach { addFile("ruleLint/$it") }
    }

    fun testEachCheckReportsTheDefectiveRuleAndNotTheSimilarCorrectRule() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        val rules = addFile("ruleLint/ArchitectureRules.java")
        myFixture.configureFromExistingVirtualFile(rules.virtualFile)

        assertEquals(
            listOf(
                "invalid_package: ERROR \"com...service\"",
                "invalid_any_package: ERROR \"com.(..)\"",
                "invalid_any_package: ERROR \"com.[a]\"",
                "invalid_constant: ERROR INVALID_PACKAGE",
                "invalid_predicate: ERROR \"com.**\"",
                "invalid_slices: ERROR \"com.((*))..\"",
                "invalid_adapter: ERROR \"com...adapter\"",
                "source_class_literal: ERROR SourceOnly.class",
                "source_name: WARNING \"com.example.lint.SourceOnly\"",
                "source_meta: ERROR SourceOnly.class",
                "source_compiled: ERROR Override.class",
                "nested_dot: WARNING \"com.example.lint.Outer.Nested\"",
                "nested_annotation_dot: WARNING \"com.example.lint.Outer.NestedMarker\"",
                "nested_owner_dot: WARNING \"com.example.lint.Outer.Nested\"",
                "nested_throws_dot: WARNING \"com.example.lint.Outer.NestedFailure\"",
                "owner_with_subtype: WEAK WARNING Base.class",
                "field_owner_with_subtype: WEAK WARNING Base.class",
                "string_owner_with_subtype: WEAK WARNING \"com.example.lint.Base\"",
                "owner_with_parameters: WEAK WARNING Base.class",
                "string_owner_with_parameters: WEAK WARNING \"com.example.lint.Base\"",
                "compiled_owner_with_subtype: WEAK WARNING Throwable.class",
                "overridden_object_method_owner: WEAK WARNING Base.class",
                "own_overload_owner: WEAK WARNING Base.class",
                "interface_owner: WEAK WARNING Api.class",
                "not_final: ERROR \"com...mutable\"",
                "not_static: ERROR \"com...instance\"",
            ),
            lintProblems().map { (info, field) -> "${field.name}: ${info.severity.name} ${info.text}" },
        )
    }

    fun testMessagesNameTheArchUnitFactAndTheAlternative() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        val rules = addFile("ruleLint/ArchitectureRules.java")
        myFixture.configureFromExistingVirtualFile(rules.virtualFile)
        val messages = lintProblems().associate { (info, field) -> "${field.name} ${info.text}" to info.description }

        assertEquals(
            ArchUnitLensBundle.message("ruleLint.packageIdentifier.invalid", "com...service", PackagePattern.invalidReason("com...service")!!),
            messages.getValue("invalid_package \"com...service\""),
        )
        assertEquals(
            ArchUnitLensBundle.message("ruleLint.annotation.sourceRetention.classLiteral", "com.example.lint.SourceOnly"),
            messages.getValue("source_class_literal SourceOnly.class"),
        )
        assertEquals(
            ArchUnitLensBundle.message("ruleLint.annotation.sourceRetention.name", "com.example.lint.SourceOnly"),
            messages.getValue("source_name \"com.example.lint.SourceOnly\""),
        )
        assertEquals(
            ArchUnitLensBundle.message("ruleLint.typeName.nested", "com.example.lint.Outer.Nested", "com.example.lint.Outer\$Nested"),
            messages.getValue("nested_dot \"com.example.lint.Outer.Nested\""),
        )
        val suggestions = mapOf(
            "owner_with_subtype Base.class" to
                "callMethodWhere(target(rawParameterTypes(new String[0])).and(target(owner(assignableTo(Base.class)))).and(target(name(\"work\"))))",
            "owner_with_parameters Base.class" to
                "callMethodWhere(target(rawParameterTypes(String.class)).and(target(owner(assignableTo(Base.class)))).and(target(name(\"work\"))))",
            "string_owner_with_parameters \"com.example.lint.Base\"" to
                "callMethodWhere(target(rawParameterTypes(\"java.lang.String\")).and(target(owner(assignableTo(\"com.example.lint.Base\")))).and(target(name(\"work\"))))",
        )
        suggestions.forEach { (problem, suggestion) ->
            assertEquals(
                problem,
                ArchUnitLensBundle.message("ruleLint.owner.subtypes.call", "com.example.lint.Base", "com.example.lint.Sub", suggestion),
                messages.getValue(problem),
            )
        }
        val fieldSuggestion = "accessFieldWhere(target(owner(assignableTo(Base.class))).and(target(name(\"counter\"))))"
        assertEquals(
            ArchUnitLensBundle.message("ruleLint.owner.subtypes", "com.example.lint.Base", "com.example.lint.Sub", fieldSuggestion),
            messages.getValue("field_owner_with_subtype Base.class"),
        )
        assertSuggestionsCompileInTheOracle(suggestions.values + fieldSuggestion)
    }

    fun testJdkOwnerNamesALibrarySubtypeWithoutAProjectSubtype() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        myFixture.configureFromExistingVirtualFile(addFile("ruleLint/ArchitectureRules.java").virtualFile)
        val throwable = JavaPsiFacade.getInstance(project).findClass("java.lang.Throwable", GlobalSearchScope.allScope(project))!!
        assertNull(DirectClassInheritorsSearch.search(throwable, GlobalSearchScope.projectScope(project), false).findFirst())

        val subtypeName = LibrarySubtypes.directSubtypeNames(throwable).first()
        val subtype = findClassByBinaryName(project, subtypeName, GlobalSearchScope.allScope(project))!!
        assertTrue(subtypeName, ProjectFileIndex.getInstance(project).isInLibrary(subtype.containingFile.virtualFile))
        val suggestion =
            "callMethodWhere(target(rawParameterTypes(new String[0])).and(target(owner(assignableTo(Throwable.class)))).and(target(name(\"printStackTrace\"))))"
        assertEquals(
            ArchUnitLensBundle.message("ruleLint.owner.subtypes.call", "java.lang.Throwable", subtypeName, suggestion),
            lintProblems().single { (_, field) -> field.name == "compiled_owner_with_subtype" }.first.description,
        )
        assertSuggestionsCompileInTheOracle(listOf(suggestion))
    }

    /** The oracle source set compiles [suggestions] against ArchUnit, which proves them valid ArchUnit. */
    private fun assertSuggestionsCompileInTheOracle(suggestions: Collection<String>) {
        val compiled = RULE_LINT_SUGGESTIONS.toFile().readText()
        suggestions.forEach { assertTrue("$it is not compiled in $RULE_LINT_SUGGESTIONS", it in compiled) }
    }

    fun testProjectOwnerHintFollowsAddedAndDeletedSubtypes() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        myFixture.addJavaFileAtPackagePath("Leaf.java", "package com.example.lint;\npublic class Leaf {\n    public void grow() {\n    }\n}\n")
        val rules = myFixture.addJavaFileAtPackagePath(
            "LeafRules.java",
            """
            package com.example.lint;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
            class LeafRules {
                @ArchTest static final ArchRule no_grow = noClasses().should().callMethod(Leaf.class, "grow");
            }
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(rules.virtualFile)
        assertEquals(emptyList<String>(), lintProblems().map { it.first.text })

        val subtype = myFixture.addJavaFileAtPackagePath("Branch.java", "package com.example.lint;\npublic class Branch extends Leaf {\n}\n")
        assertEquals(listOf("Leaf.class"), lintProblems().map { it.first.text })
        assertTrue(lintProblems().single().first.description.contains("com.example.lint.Branch"))

        WriteCommandAction.runWriteCommandAction(project) { subtype.delete() }
        assertEquals(emptyList<String>(), lintProblems().map { it.first.text })
    }

    fun testLibraryOwnerHintFollowsLibraryRootChanges() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        val ownerLibrary = compiledLibrary(LibraryClass("liblint/Owner", "java/lang/Object", abstractMethod = "run"))
        val subtypeLibrary = compiledLibrary(LibraryClass("liblint/sub/OwnerSub", "liblint/Owner"))
        withModuleLibrary("rule-lint-owner", ownerLibrary) {
            val rules = myFixture.addJavaFileAtPackagePath(
                "OwnerRules.java",
                """
                package com.example.lint;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import liblint.Owner;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                class OwnerRules {
                    @ArchTest static final ArchRule no_run = noClasses().should().callMethod(Owner.class, "run");
                }
                """.trimIndent(),
            )
            myFixture.configureFromExistingVirtualFile(rules.virtualFile)
            val owner = JavaPsiFacade.getInstance(project).findClass("liblint.Owner", GlobalSearchScope.allScope(project))!!
            assertEquals(emptyList<String>(), lintProblems().map { it.first.text })
            // The first pass cached that the library owner has no library subtype.
            assertEquals(emptyList<String>(), LibrarySubtypes.directSubtypeNames(owner))

            withModuleLibrary("rule-lint-subtype", subtypeLibrary) {
                assertEquals(listOf("Owner.class"), lintProblems().map { it.first.text })
                assertTrue(lintProblems().single().first.description.contains("liblint.sub.OwnerSub"))
            }
            assertEquals(emptyList<String>(), lintProblems().map { it.first.text })
        }
    }

    fun testLibrarySubtypesOfTheOwnerRootComeFirst() {
        val ownerLibrary = compiledLibrary(
            LibraryClass("liblint/Owner", "java/lang/Object", abstractMethod = "run"),
            LibraryClass("liblint/OwnRootSub", "liblint/Owner"),
        )
        val otherLibrary = compiledLibrary(*Array(20) { LibraryClass("libother/OtherSub$it", "liblint/Owner") })
        withModuleLibrary("rule-lint-other", otherLibrary) {
            withModuleLibrary("rule-lint-owner", ownerLibrary) {
                val owner = JavaPsiFacade.getInstance(project).findClass("liblint.Owner", GlobalSearchScope.allScope(project))!!

                val names = LibrarySubtypes.directSubtypeNames(owner)

                assertEquals("liblint.OwnRootSub", names.first())
                assertEquals(16, names.size)
                assertTrue(names.drop(1).all { it.startsWith("libother.OtherSub") })
            }
        }
    }

    fun testExcludedGeneratedAndLibraryRuleFilesGetTheEmptyVisitor() {
        val text = Path.of("src/test/testData/ruleLint/ArchitectureRules.java").toFile().readText()
        assertNotSame(PsiElementVisitor.EMPTY_VISITOR, buildVisitor(addFile("ruleLint/ArchitectureRules.java")))

        // `generated` is a default scan exclusion fragment.
        val excluded = myFixture.addFileToProject("generated/com/example/lint/ArchitectureRules.java", text)
        assertTrue(ProjectFileIndex.getInstance(project).isInSourceContent(excluded.virtualFile))
        assertSame(PsiElementVisitor.EMPTY_VISITOR, buildVisitor(excluded))

        myFixture.withContentRoot(module, "rule-lint-generated", ContentRootKind.GENERATED_PRODUCTION_SOURCE) { root ->
            val generated = VfsTestUtil.createFile(root, "com/example/lint/ArchitectureRules.java", text)
            assertTrue(ProjectFileIndex.getInstance(project).isInGeneratedSources(generated))
            assertSame(PsiElementVisitor.EMPTY_VISITOR, buildVisitor(psiManager.findFile(generated)!!))
        }

        // A library root inside a Java source root passes the source root check; only the library check skips it.
        for (libraryClasses in listOf(true, false)) {
            myFixture.withContentRoot(module, "rule-lint-library-$libraryClasses", ContentRootKind.TEST_SOURCE) { root ->
                val inLibrary = VfsTestUtil.createFile(root, "com/example/lint/ArchitectureRules.java", text)
                val classRoots = if (libraryClasses) listOf(root.url) else emptyList()
                val sourceRoots = if (libraryClasses) emptyList() else listOf(root.url)
                try {
                    ModuleRootModificationUtil.addModuleLibrary(module, "rule-lint-library", classRoots, sourceRoots)
                    IndexingTestUtil.waitUntilIndexesAreReady(project)
                    val fileIndex = ProjectFileIndex.getInstance(project)
                    assertTrue(fileIndex.isInJavaSourceRoot(inLibrary))
                    assertTrue(fileIndex.isInLibrary(inLibrary))
                    assertSame(PsiElementVisitor.EMPTY_VISITOR, buildVisitor(psiManager.findFile(inLibrary)!!))
                } finally {
                    ModuleRootModificationUtil.updateModel(module) { model ->
                        model.moduleLibraryTable.libraries.filter { it.name == "rule-lint-library" }.forEach(model.moduleLibraryTable::removeLibrary)
                    }
                }
            }
        }
    }

    fun testReportedPackageIdentifiersAreExactlyTheOnesArchUnitRejects() {
        val identifiers = ArchUnitPackageIdentifiers.ACCEPTED + ArchUnitPackageIdentifiers.REJECTED.keys
        val text = buildString {
            appendLine("package com.example.lint;")
            appendLine("import com.tngtech.archunit.junit.ArchTest;")
            appendLine("import com.tngtech.archunit.lang.ArchRule;")
            appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;")
            appendLine("class PackageRules {")
            identifiers.forEachIndexed { index, identifier ->
                val literal = "\"${StringUtil.escapeStringCharacters(identifier)}\""
                appendLine("    @ArchTest static final ArchRule rule_$index = classes().that().resideInAPackage($literal).should().bePublic();")
            }
            appendLine("}")
        }
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        myFixture.configureFromExistingVirtualFile(myFixture.addJavaFileAtPackagePath("PackageRules.java", text).virtualFile)

        val reported = lintProblems().map { (info, _) ->
            assertEquals(info.text, "ERROR", info.severity.name)
            PsiTreeUtil.getParentOfType(elementAt(info), PsiLiteralExpression::class.java, false)!!.value as String
        }.toSet()

        // The lint reports through PackagePattern.invalidReason, the port that PackagePatternTest compares with ArchUnit.
        assertEquals(identifiers.filter { PackagePattern.invalidReason(it) != null }.toSet(), reported)
        assertEquals(ArchUnitPackageIdentifiers.REJECTED.keys, reported)
    }

    fun testQuickFixReplacesTheDottedNameWithTheBinaryNameAndHasAPreview() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        myFixture.configureFromExistingVirtualFile(addFile("ruleLint/ArchitectureRules.java").virtualFile)
        val nestedDot = "\"com.example.lint.Outer.Nested\""
        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf(nestedDot) + 1)

        val fix = myFixture.findSingleIntention(ArchUnitLensBundle.message("quickfix.binaryName.name", "com.example.lint.Outer\$Nested"))
        myFixture.checkPreviewAndLaunchAction(fix)

        val text = myFixture.file.text
        assertTrue(text.contains("nested_dot = classes().should().beAssignableTo(\"com.example.lint.Outer\$Nested\")"))
        // Only the literal under the caret changes; the owner string of nested_owner_dot keeps its own problem.
        assertTrue(text.contains("callMethod(\"com.example.lint.Outer.Nested\", \"toString\")"))
        assertEquals(1, lintProblems().count { (info, _) -> info.text == nestedDot })
    }

    fun testQuickFixLeavesAReadOnlyFileUnchanged() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        myFixture.configureFromExistingVirtualFile(addFile("ruleLint/ArchitectureRules.java").virtualFile)
        myFixture.editor.caretModel.moveToOffset(myFixture.file.text.indexOf("\"com.example.lint.Outer.NestedMarker\"") + 1)
        val fix = myFixture.findSingleIntention(ArchUnitLensBundle.message("quickfix.binaryName.name", "com.example.lint.Outer\$NestedMarker"))
        val original = myFixture.file.text
        project.replaceService(ReadonlyStatusHandler::class.java, DenyingReadonlyStatusHandler(), testRootDisposable)

        ShowIntentionActionsHandler.chooseActionAndInvoke(myFixture.file, myFixture.editor, fix, fix.text)

        assertEquals(original, myFixture.file.text)
    }

    fun testTargetCodeInspectionIsUnchangedWhenTheRuleLintIsTurnedOffAndTheOtherWayRound() {
        val rules = addFile("ruleLint/ArchitectureRules.java")
        val target = myFixture.addJavaFileAtPackagePath(
            "Target.java",
            "package com.example.lint;\n@Deprecated\npublic class Target {\n}\n",
        )
        addFileText(
            "com/example/lint/TargetRules.java",
            """
            package com.example.lint;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
            class TargetRules {
                @ArchTest static final ArchRule no_deprecated = noClasses().that().resideInAPackage("..lint..").should().beAnnotatedWith(Deprecated.class);
            }
            """.trimIndent(),
        )
        val lens = ArchUnitLensInspection()
        val lint = ArchUnitLensRuleLintInspection()

        myFixture.enableInspections(lens, lint)
        val bothOn = listOf(rules, target).associateWith(::problemsByTool)
        myFixture.disableInspections(lint)
        val lintOff = listOf(rules, target).associateWith(::problemsByTool)
        myFixture.enableInspections(lint)
        myFixture.disableInspections(lens)
        val lensOff = listOf(rules, target).associateWith(::problemsByTool)

        listOf(rules, target).forEach { file ->
            assertEquals(bothOn.getValue(file)["ArchUnitLens"].orEmpty(), lintOff.getValue(file)["ArchUnitLens"].orEmpty())
            assertEquals(emptyList<String>(), lintOff.getValue(file)["ArchUnitLensRuleLint"].orEmpty())
            assertEquals(bothOn.getValue(file)["ArchUnitLensRuleLint"].orEmpty(), lensOff.getValue(file)["ArchUnitLensRuleLint"].orEmpty())
            assertEquals(emptyList<String>(), lensOff.getValue(file)["ArchUnitLens"].orEmpty())
        }
        // Positive controls: each inspection reports something in the configuration where it is on.
        assertTrue(bothOn.getValue(target)["ArchUnitLens"].orEmpty().isNotEmpty())
        assertTrue(bothOn.getValue(rules)["ArchUnitLensRuleLint"].orEmpty().isNotEmpty())
    }

    fun testFilesWithoutRuleCandidatesGetTheEmptyVisitor() {
        val plain = myFixture.addJavaFileAtPackagePath("Plain.java", "package com.example.lint; class Plain { String s = \"com...x\"; }")
        val rules = addFile("ruleLint/ArchitectureRules.java")

        assertSame(PsiElementVisitor.EMPTY_VISITOR, buildVisitor(plain))
        assertNotSame(PsiElementVisitor.EMPTY_VISITOR, buildVisitor(rules))
    }

    private class LibraryClass(
        val internalName: String,
        val superName: String,
        val abstractMethod: String? = null,
    )

    /** Writes abstract public classes, each with an optional abstract `void` method, to a new class root. */
    private fun compiledLibrary(vararg classes: LibraryClass): VirtualFile {
        val root = FileUtil.createTempDirectory("ruleLintLibrary", null, true)
        classes.forEach { libraryClass ->
            val bytes = ClassWriter(0).apply {
                visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT or Opcodes.ACC_SUPER, libraryClass.internalName, null, libraryClass.superName, null)
                libraryClass.abstractMethod?.let { visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, it, "()V", null, null).visitEnd() }
                visitEnd()
            }.toByteArray()
            File(root, "${libraryClass.internalName}.class").apply {
                parentFile.mkdirs()
                writeBytes(bytes)
            }
        }
        return requireNotNull(LocalFileSystem.getInstance().refreshAndFindFileByIoFile(root))
    }

    /** Adds a module library with [classRoot] for the duration of [action] and removes it again. */
    private fun withModuleLibrary(
        name: String,
        classRoot: VirtualFile,
        action: () -> Unit,
    ) {
        try {
            ModuleRootModificationUtil.addModuleLibrary(module, name, listOf(classRoot.url), emptyList())
            IndexingTestUtil.waitUntilIndexesAreReady(project)
            action()
        } finally {
            ModuleRootModificationUtil.updateModel(module) { model ->
                model.moduleLibraryTable.libraries.filter { it.name == name }.forEach(model.moduleLibraryTable::removeLibrary)
            }
            IndexingTestUtil.waitUntilIndexesAreReady(project)
        }
    }

    private fun buildVisitor(file: PsiFile): PsiElementVisitor = ArchUnitLensRuleLintInspection()
        .buildVisitor(ProblemsHolder(InspectionManager.getInstance(project), file, true), true)

    fun testRulesDeclaredInAnArchIgnoreClassAreNotLinted() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        addFileText(
            "com/tngtech/archunit/junit/ArchIgnore.java",
            "package com.tngtech.archunit.junit; public @interface ArchIgnore { String reason() default \"\"; }",
        )
        val rules = addFileText(
            "com/example/lint/IgnoredRules.java",
            """
            package com.example.lint;

            import com.tngtech.archunit.junit.ArchIgnore;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            class IgnoredRules {
                @ArchTest
                static final ArchRule linted_rule = classes().that().resideInAPackage("com...service").should().bePublic();

                @ArchIgnore
                static class Ignored {
                    @ArchTest
                    static final ArchRule ignored_rule = classes().that().resideInAPackage("com...service").should().bePublic();
                }
            }
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(rules.virtualFile)

        // Positive control: the same defect outside the ignored class is reported.
        assertEquals(listOf("linted_rule"), lintProblems().map { (_, field) -> field.name })
    }

    fun testRulesDeclaredInAClassWithAMetaAnnotatedArchIgnoreAreNotLinted() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        addFileText(
            "com/tngtech/archunit/junit/ArchIgnore.java",
            "package com.tngtech.archunit.junit; public @interface ArchIgnore { String reason() default \"\"; }",
        )
        addFileText(
            "com/example/lint/SkipRule.java",
            """
            package com.example.lint;

            import com.tngtech.archunit.junit.ArchIgnore;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;

            @Retention(RetentionPolicy.RUNTIME)
            @ArchIgnore
            public @interface SkipRule {
            }
            """.trimIndent(),
        )
        val rules = addFileText(
            "com/example/lint/MetaIgnoredRules.java",
            """
            package com.example.lint;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            class MetaIgnoredRules {
                @ArchTest
                static final ArchRule linted_rule = classes().that().resideInAPackage("com...service").should().bePublic();

                @SkipRule
                static class Ignored {
                    @ArchTest
                    static final ArchRule ignored_rule = classes().that().resideInAPackage("com...service").should().bePublic();
                }
            }
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(rules.virtualFile)

        // Positive control: the same defect outside the ignored class is reported.
        assertEquals(listOf("linted_rule"), lintProblems().map { (_, field) -> field.name })
    }

    private fun problemsByTool(file: PsiFile): Map<String, List<String>> {
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        return myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name])
            .filter { it.inspectionToolId != null }
            .sortedBy { it.startOffset }
            .groupBy({ it.inspectionToolId!! }, { "${it.severity.name} ${it.text}: ${it.description}" })
    }

    /** Problems of the rule lint in the current file with the field they are in, in source order. */
    private fun lintProblems(): List<Pair<HighlightInfo, PsiField>> = myFixture.checkedHighlighting(EXPECTED_ERRORS[myFixture.file.name])
        .filter { it.inspectionToolId == "ArchUnitLensRuleLint" }
        .sortedBy { it.startOffset }
        .map { info -> info to PsiTreeUtil.getParentOfType(elementAt(info), PsiField::class.java, false)!! }

    private fun elementAt(info: HighlightInfo): PsiElement = myFixture.file.findElementAt(info.startOffset)!!

    private fun addFile(path: String): PsiFile = myFixture.addJavaFileAtPackagePath(
        path.substringAfterLast('/'),
        Path.of("src/test/testData", path).toFile().readText(),
    )

    private fun addFileText(
        path: String,
        text: String,
    ): PsiFile = myFixture.addFileToProject(path, text)

    private class DenyingReadonlyStatusHandler : ReadonlyStatusHandler() {
        override fun ensureFilesWritable(files: Collection<VirtualFile>): OperationStatus = object : OperationStatus() {
            override fun getReadonlyFiles(): Array<VirtualFile> = files.toTypedArray()

            override fun hasReadonlyFiles(): Boolean = true

            override fun getReadonlyFilesMessage(): String = "read-only for test"
        }
    }
}

private val RULE_LINT_SUGGESTIONS: Path = Path.of("src/oracle/java/io/github/archunitlens/oracle/RuleLintSuggestions.java")

private val EXPECTED_ERRORS = mapOf(
    "ArchitectureRules.java" to ExpectedErrors("rules that name a class that does not exist", "MissingAnnotation.class", "MissingOwner.class"),
)
