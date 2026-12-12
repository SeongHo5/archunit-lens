package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInsight.intention.impl.ShowIntentionActionsHandler
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.ReadonlyStatusHandler
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.rules.ArchUnitPackageIdentifiers
import io.github.archunitlens.rules.PackagePattern
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.ui.hint
import io.github.archunitlens.ui.label
import java.nio.file.Path

/**
 * Runs the rule lint on rules that resolve against the real ArchUnit JAR, because every check requires the call to
 * resolve to an ArchUnit method. `@ArchTest` comes from the `archunit-junit` source stub of the real-library fixtures.
 */
class ArchUnitLensRuleLintInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        addFile("realLibrary/junit/ArchTest.java")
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
                "source_class_literal: WARNING SourceOnly.class",
                "source_name: WARNING \"com.example.lint.SourceOnly\"",
                "source_meta: WARNING SourceOnly.class",
                "source_compiled: WARNING Override.class",
                "nested_dot: WARNING \"com.example.lint.Outer.Nested\"",
                "nested_annotation_dot: WARNING \"com.example.lint.Outer.NestedMarker\"",
                "nested_owner_dot: WARNING \"com.example.lint.Outer.Nested\"",
                "owner_with_subtype: WEAK WARNING Base.class",
                "field_owner_with_subtype: WEAK WARNING Base.class",
                "string_owner_with_subtype: WEAK WARNING \"com.example.lint.Base\"",
                "compiled_owner_with_subtype: WEAK WARNING Throwable.class",
                "interface_owner: WEAK WARNING Api.class",
                "not_final: INFORMATION not_final",
                "not_static: INFORMATION not_static",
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
        assertEquals(
            ArchUnitLensBundle.message(
                "ruleLint.owner.subtypes",
                "com.example.lint.Base",
                "com.example.lint.Sub",
                "callMethodWhere(target(owner(assignableTo(Base.class))).and(target(name(\"work\"))))",
            ),
            messages.getValue("owner_with_subtype Base.class"),
        )
        assertEquals(
            ArchUnitLensBundle.message(
                "ruleLint.owner.subtypes",
                "com.example.lint.Base",
                "com.example.lint.Sub",
                "accessFieldWhere(target(owner(assignableTo(Base.class))).and(target(name(\"counter\"))))",
            ),
            messages.getValue("field_owner_with_subtype Base.class"),
        )
    }

    fun testDeclarationNoticeUsesTheRuleOverviewReasonOfTheSameField() {
        myFixture.enableInspections(ArchUnitLensRuleLintInspection())
        val rules = addFile("ruleLint/ArchitectureRules.java")
        myFixture.configureFromExistingVirtualFile(rules.virtualFile)
        val discoveries = ArchRuleSourceFinder.findInFile(myFixture.file).associate { it.ruleName to ArchRuleParser.discover(it) }

        val notices = lintProblems().filter { (info, _) -> info.severity.name == "INFORMATION" }
        assertEquals(listOf("not_final", "not_static"), notices.map { it.second.name })
        notices.forEach { (info, field) ->
            val reason = (discoveries.getValue(field.name)!!.descriptor.supportStatus as SupportStatus.Unsupported).reason
            assertEquals(ArchUnitLensBundle.message("ruleLint.archTestField", reason.label(), reason.hint()!!), info.description)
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

    private fun buildVisitor(file: PsiFile): PsiElementVisitor = ArchUnitLensRuleLintInspection()
        .buildVisitor(ProblemsHolder(InspectionManager.getInstance(project), file, true), true)

    private fun problemsByTool(file: PsiFile): Map<String, List<String>> {
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        return myFixture.doHighlighting()
            .filter { it.inspectionToolId != null }
            .sortedBy { it.startOffset }
            .groupBy({ it.inspectionToolId!! }, { "${it.severity.name} ${it.text}: ${it.description}" })
    }

    /** Problems of the rule lint in the current file with the field they are in, in source order. */
    private fun lintProblems(): List<Pair<HighlightInfo, PsiField>> = myFixture.doHighlighting()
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
