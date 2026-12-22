package io.github.archunitlens.inspections.quickfix

import com.intellij.codeInsight.intention.LowPriorityAction
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo
import com.intellij.codeInspection.ex.QuickFixWrapper
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.assertSamplesCoverSealedLeaves
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.ArchUnitViolation
import io.github.archunitlens.inspections.ViolationTarget
import io.github.archunitlens.inspections.quickFixes
import io.github.archunitlens.inspections.violationLine
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ClassModifier
import io.github.archunitlens.rules.ClassPosition
import io.github.archunitlens.rules.ClassVisibility
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.unresolvedSourcePointer
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * Pins that a missing-suffix violation of a class convention rule offers the same rename as the exact suffix rule,
 * ahead of the rule navigation, and that no other failed class condition offers it.
 */
class ConventionSuffixQuickFixTest : BasePlatformTestCase() {
    override fun getTestDataPath(): String = "src/test/testData"

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject("org/stereotype/Service.java", testData("javaSources/conventionSuffixQuickFix/Service.java"))
        myFixture.addFileToProject("com/example/Caller.java", testData("javaSources/conventionSuffixQuickFix/Caller.java"))
        myFixture.addFileToProject("com/example/OrderService.java", testData("javaSources/conventionSuffixQuickFix/OrderService.java"))
    }

    fun testOnlyAMissingSuffixOffersTheRenameAheadOfTheNavigation() {
        val rule = ClassConventionRule(
            id = RuleId(null, RuleMemberKind.FIELD, "rule_name"),
            predicate = PredicateExpr.All,
            condition = ConditionExpr.HaveSimpleNameEndingWith("Service", required = true),
            sourcePointer = unresolvedSourcePointer(),
        )
        val details = listOf(
            ClassConditionViolation.MissingAnnotation("com.example.A"),
            ClassConditionViolation.ForbiddenAnnotation("com.example.A"),
            ClassConditionViolation.OutsidePackages(listOf("..p..")),
            ClassConditionViolation.InsidePackages(listOf("..p..")),
            ClassConditionViolation.MissingSuffix("Service"),
            ClassConditionViolation.ForbiddenSuffix("Service"),
            ClassConditionViolation.MissingSimpleName("Name"),
            ClassConditionViolation.ForbiddenSimpleName("Name"),
            ClassConditionViolation.MissingPrefix("Prefix"),
            ClassConditionViolation.ForbiddenPrefix("Prefix"),
            ClassConditionViolation.MissingInfix("Infix"),
            ClassConditionViolation.ForbiddenInfix("Infix"),
            ClassConditionViolation.MissingFullyQualifiedName("a.B"),
            ClassConditionViolation.ForbiddenFullyQualifiedName("a.B"),
            ClassConditionViolation.MissingNamePattern(".*B"),
            ClassConditionViolation.ForbiddenNamePattern(".*B"),
            ClassConditionViolation.MissingPosition(ClassPosition.TOP_LEVEL),
            ClassConditionViolation.ForbiddenPosition(ClassPosition.TOP_LEVEL),
            ClassConditionViolation.MissingVisibility(ClassVisibility.PUBLIC),
            ClassConditionViolation.ForbiddenVisibility(ClassVisibility.PUBLIC),
            ClassConditionViolation.ForbiddenAssignableType("com.example.A"),
            ClassConditionViolation.MissingAssignableFrom("com.example.A"),
            ClassConditionViolation.ForbiddenAssignableFrom("com.example.A"),
            ClassConditionViolation.MissingImplementation("com.example.A"),
            ClassConditionViolation.ForbiddenImplementation("com.example.A"),
            ClassConditionViolation.MustBeInterface,
            ClassConditionViolation.MustNotBeInterface,
            ClassConditionViolation.MustBeEnum,
            ClassConditionViolation.MustNotBeEnum,
            ClassConditionViolation.MustBeRecord,
            ClassConditionViolation.MustNotBeRecord,
            ClassConditionViolation.MissingModifier(ClassModifier.FINAL),
            ClassConditionViolation.ForbiddenModifier(ClassModifier.FINAL),
            ClassConditionViolation.MissingMetaAnnotation("com.example.A"),
            ClassConditionViolation.ForbiddenMetaAnnotation("com.example.A"),
            ClassConditionViolation.MissingAssignableType("com.example.A"),
            ClassConditionViolation.UnmetAlternatives(ConditionExpr.Or(ConditionExpr.BeInterfaces(true), ConditionExpr.BeEnums(true))),
            ClassConditionViolation.ForbiddenCondition(ConditionExpr.Or(ConditionExpr.BeInterfaces(true), ConditionExpr.BeEnums(true))),
        )
        assertSamplesCoverSealedLeaves(ClassConditionViolation::class.java, details)

        details.forEach { detail ->
            val fixes = ArchUnitViolation.ClassConvention(rule, detail, canAppendSuffix = true).quickFixes()
            if (detail is ClassConditionViolation.MissingSuffix) {
                assertEquals(detail.toString(), 2, fixes.size)
                assertTrue(detail.toString(), fixes[0] is AppendClassSuffixQuickFix)
                assertEquals(appendServiceSuffixFixText(), fixes[0].name)
                assertTrue(detail.toString(), fixes[1] is GoToArchRuleQuickFix && fixes[1] is LowPriorityAction)
            } else {
                assertTrue(detail.toString(), fixes.single() is GoToArchRuleQuickFix)
            }
        }
        val missingSuffix = ArchUnitViolation.ClassConvention(rule, ClassConditionViolation.MissingSuffix("Service"))
        assertTrue(missingSuffix.copy(canAppendSuffix = false).quickFixes().single() is GoToArchRuleQuickFix)
        assertTrue(missingSuffix.quickFixes().single() is GoToArchRuleQuickFix)
        val anonymous = ArchUnitViolation.UndeclaredTarget(
            missingSuffix.copy(canAppendSuffix = true),
            ViolationTarget.AnonymousClass("Runnable", "com.example.A"),
        )
        assertTrue(anonymous.quickFixes().single() is GoToArchRuleQuickFix)
    }

    fun testAnnotationSelectorRuleOffersRenameThatAppliesAndUndoes() {
        configureTarget("conventionSuffixQuickFixAnnotated")

        assertEquals(listOf(missingServiceSuffix()), targetWarningDetails())
        assertRenameAppliesAndUndoes()
    }

    fun testAndSelectorRuleOffersRenameThatAppliesAndUndoes() {
        configureTarget("conventionSuffixQuickFixAndSelector")

        assertEquals(listOf(missingServiceSuffix()), targetWarningDetails())
        assertRenameAppliesAndUndoes()
    }

    fun testAndShouldRuleOffersRenameOnlyForTheSuffixAndKeepsTheOtherFailure() {
        configureTarget("conventionSuffixQuickFixAndShould")

        assertEquals(
            setOf(missingServiceSuffix(), ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")),
            targetWarningDetails().toSet(),
        )
        assertEquals(1, myFixture.getAllQuickFixes().count { it.text == appendServiceSuffixFixText() })
        assertRenameAppliesAndUndoes()
    }

    fun testAnnotationSelectorRulePreviewDeclinesRefactoringAndLeavesPsiUnchanged() {
        configureTarget("conventionSuffixQuickFixAnnotated")
        assertPreviewIsEmptyAndLeavesPsiUnchanged()
    }

    fun testAndSelectorRulePreviewDeclinesRefactoringAndLeavesPsiUnchanged() {
        configureTarget("conventionSuffixQuickFixAndSelector")
        assertPreviewIsEmptyAndLeavesPsiUnchanged()
    }

    fun testAndShouldRulePreviewDeclinesRefactoringAndLeavesPsiUnchanged() {
        configureTarget("conventionSuffixQuickFixAndShould")
        assertPreviewIsEmptyAndLeavesPsiUnchanged()
    }

    fun testRenameComesBeforeTheRuleNavigation() {
        configureTarget("conventionSuffixQuickFixAndSelector")

        val fixes = myFixture.getAllQuickFixes().map { it.text }
        assertEquals(listOf(appendServiceSuffixFixText(), goToRuleFixText("services_end_with_Service")), fixes)
    }

    fun testClassThatAlreadyEndsWithTheSuffixGetsNoRename() {
        configureTarget("conventionSuffixQuickFixAndShould")
        assertTrue(myFixture.getAllQuickFixes().any { it.text == appendServiceSuffixFixText() })

        myFixture.configureFromExistingVirtualFile(findClass("com.example.OrderService")!!.containingFile.virtualFile)

        assertEquals(listOf(ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")), targetWarningDetails())
        assertFalse(myFixture.getAllQuickFixes().any { it.text == appendServiceSuffixFixText() })
        assertTrue(myFixture.getAllQuickFixes().any { it.text == goToRuleFixText("services_are_named_interfaces") })
    }

    fun testForbiddenSuffixGetsNoRename() {
        configureTarget("conventionSuffixQuickFixForbiddenSuffix")
        assertEquals(listOf(missingServiceSuffix()), targetWarningDetails())
        assertTrue(myFixture.getAllQuickFixes().any { it.text == appendServiceSuffixFixText() })

        myFixture.configureFromExistingVirtualFile(findClass("com.example.OrderService")!!.containingFile.virtualFile)

        assertEquals(
            listOf(ArchUnitLensBundle.message("inspection.problem.class.forbiddenSuffix", "Service")),
            targetWarningDetails(),
        )
        val fixes = myFixture.getAllQuickFixes().map { it.text }
        assertFalse(fixes.toString(), fixes.any { it.startsWith(appendSuffixFixPrefix()) })
        assertEquals(listOf(goToRuleFixText("services_do_not_end_with_Service")), fixes)
    }

    fun testConventionSuffixThatCannotEndAnIdentifierGetsNavigationOnly() {
        configureTarget("conventionSuffixQuickFixInvalidIdentifier")

        assertEquals(
            setOf(
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "-Impl"),
                ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Impl"),
            ),
            targetWarningDetails().toSet(),
        )
        val fixes = myFixture.getAllQuickFixes().map { it.text }
        assertTrue(fixes.toString(), ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Impl") in fixes)
        assertFalse(fixes.toString(), ArchUnitLensBundle.message("quickfix.appendSuffix.name", "-Impl") in fixes)
        assertTrue(fixes.toString(), goToRuleFixText("services_end_with_dash_Impl") in fixes)
    }

    fun testExactSuffixThatCannotEndAnIdentifierGetsNavigationOnly() {
        myFixture.addFileToProject("com/example/ArchitectureRules.java", testData("archrules/classSuffixQuickFixInvalidIdentifier.java"))
        val dashTarget = myFixture.addFileToProject(
            "com/example/dash/DashTarget.java",
            testData("javaSources/classSuffixQuickFixInvalidIdentifier/DashTarget.java"),
        )
        val plainTarget = myFixture.addFileToProject(
            "com/example/plain/PlainTarget.java",
            testData("javaSources/classSuffixQuickFixInvalidIdentifier/PlainTarget.java"),
        )

        myFixture.configureFromExistingVirtualFile(plainTarget.virtualFile)
        assertEquals(listOf(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Impl")), targetWarningDetails())
        assertEquals(
            listOf(ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Impl"), goToRuleFixText("plain_classes_end_with_Impl")),
            myFixture.getAllQuickFixes().map { it.text },
        )

        myFixture.configureFromExistingVirtualFile(dashTarget.virtualFile)
        assertEquals(listOf(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "-Impl")), targetWarningDetails())
        assertEquals(listOf(goToRuleFixText("dash_classes_end_with_dash_Impl")), myFixture.getAllQuickFixes().map { it.text })
    }

    private fun configureTarget(rulesFixture: String) {
        myFixture.addFileToProject("com/example/ArchitectureRules.java", testData("archrules/$rulesFixture.java"))
        val targetFile = myFixture.addFileToProject("com/example/Target.java", testData("javaSources/conventionSuffixQuickFix/Target.java"))
        myFixture.configureFromExistingVirtualFile(targetFile.virtualFile)
    }

    private fun assertRenameAppliesAndUndoes() {
        val fix = myFixture.getAllQuickFixes().single { it.text == appendServiceSuffixFixText() }
        assertFalse((fix as QuickFixWrapper).startInWriteAction())

        myFixture.launchAction(fix)

        assertNotNull(findClass("com.example.TargetService"))
        assertNull(findClass("com.example.Target"))
        assertTrue(findClass("com.example.Caller")!!.containingFile.text.contains("TargetService"))

        TestDialogManager.setTestDialog(TestDialog.OK, testRootDisposable)
        UndoManager.getInstance(project).undo(null)
        PsiDocumentManager.getInstance(project).commitAllDocuments()

        assertNotNull(findClass("com.example.Target"))
        assertNull(findClass("com.example.TargetService"))
        assertFalse(findClass("com.example.Caller")!!.containingFile.text.contains("TargetService"))
    }

    private fun assertPreviewIsEmptyAndLeavesPsiUnchanged() {
        val fix = myFixture.getAllQuickFixes().single { it.text == appendServiceSuffixFixText() } as QuickFixWrapper
        val originalText = myFixture.file.text
        val originalCallerText = findClass("com.example.Caller")!!.containingFile.text

        val preview = ApplicationManager.getApplication().executeOnPooledThread<IntentionPreviewInfo?> {
            ApplicationManager.getApplication().runReadAction<IntentionPreviewInfo?> {
                fix.generatePreview(project, myFixture.editor, myFixture.file)
            }
        }.get(10, TimeUnit.SECONDS)

        assertEquals(IntentionPreviewInfo.EMPTY, preview)
        assertEquals(originalText, myFixture.file.text)
        assertEquals(originalCallerText, findClass("com.example.Caller")!!.containingFile.text)
        assertNotNull(findClass("com.example.Target"))
        assertNull(findClass("com.example.TargetService"))
    }

    /** Detail lines of the warnings in the configured file, without the rule line and the reason line. */
    private fun targetWarningDetails(): List<String> = myFixture.checkedHighlighting()
        .filter { it.severity == HighlightSeverity.WARNING }
        .mapNotNull { violationLine(it.description) }

    private fun missingServiceSuffix(): String = ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Service")

    private fun appendServiceSuffixFixText(): String = ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Service")

    private fun appendSuffixFixPrefix(): String = appendServiceSuffixFixText().substringBefore("'")

    private fun goToRuleFixText(ruleName: String): String = ArchUnitLensBundle.message("quickfix.goto.name", "ArchitectureRules.$ruleName")

    private fun testData(path: String): String = Path
        .of("src/test/testData", path)
        .toFile()
        .readText()

    private fun findClass(name: String): PsiClass? = JavaPsiFacade.getInstance(project)
        .findClass(name, GlobalSearchScope.allScope(project))
}
