package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInspection.ContainerBasedSuppressQuickFix
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.LocalInspectionTool
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.codeInspection.SuppressQuickFix
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.WriteAction
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.withContentRoot
import java.nio.file.Path

/**
 * Pins which suppression forms the platform honors for the two inspections of this plugin, and that the
 * `ArchUnitLensSuppression` notice marks exactly the ids of those forms. Every top-level class of
 * `suppression/Targets.java` and `suppression/LintRules.java` is one form, next to an unsuppressed control.
 * `java.lang.SuppressWarnings` must resolve for the annotation forms, so the fixture attaches the real JDK.
 */
class ArchUnitLensSuppressionInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        listOf(
            "realLibrary/junit/ArchTest.java",
            "suppression/ArchitectureRules.java",
            "suppression/Api.java",
            "suppression/Ids.java",
            "suppression/fake/SuppressWarnings.java",
        ).forEach(::addFile)
        myFixture.enableInspections(ArchUnitLensInspection(), ArchUnitLensRuleLintInspection(), ArchUnitLensSuppressionInspection())
    }

    fun testPlatformSuppressesTheArchUnitLensWarningOnlyInTheseForms() {
        val targets = addFile("suppression/Targets.java")

        assertEquals(
            mapOf(
                "Unsuppressed" to 1,
                "ClassAnnotation" to 0,
                "ClassAnnotationArray" to 0,
                "ClassAnnotationNamedValue" to 0,
                "ClassAnnotationCommaList" to 0,
                "ClassAnnotationConstant" to 0,
                "ClassAnnotationWithNoticeId" to 0,
                "ClassAnnotationAll" to 0,
                "ClassAnnotationLowerCaseAll" to 0,
                "ClassAnnotationOtherId" to 1,
                "ClassAnnotationRuleLintId" to 1,
                "MethodAnnotation" to 0,
                "FieldAnnotation" to 0,
                "LocalVariableAnnotation" to 0,
                "ParameterAnnotation" to 0,
                "StatementComment" to 0,
                "StatementCommentList" to 0,
                "StatementCommentAll" to 0,
                "StatementCommentOtherId" to 1,
                "StatementBlockComment" to 1,
                "OuterStatementComment" to 1,
                "DeclarationStatementComment" to 0,
                "FieldComment" to 1,
                "MethodComment" to 1,
                "ClassComment" to 1,
                "ClassDocTag" to 0,
                "MethodDocTag" to 0,
                "FieldDocTag" to 0,
                "FieldDocTagAll" to 0,
                "ClassAnnotationAllWithId" to 0,
                "ClassAnnotationOtherConstant" to 1,
                "ClassAnnotationLongerId" to 1,
                "ClassAnnotationNotJavaLang" to 1,
                "ClassAnnotationSecondAttribute" to 1,
                "TypeParameterAnnotation" to 1,
                "ParameterAnnotationBody" to 1,
                "RecordComponentUnsuppressed" to 1,
                "RecordComponentAnnotation" to 0,
                "StatementCommentBlankSeparated" to 1,
                "FieldSecondDocTag" to 1,
                "LocalClassDocTag" to 0,
                "GeneratedClass" to 0,
            ),
            highlightsPerClass(targets, MAIN_ID).mapValues { it.value.size },
        )
    }

    fun testAnImportGetsNoWarningNextToASuppressedClass() {
        val target = addFile("suppression/imported/ImportTarget.java")
        myFixture.configureFromExistingVirtualFile(target.virtualFile)
        val warnings = myFixture.doHighlighting().filter { it.inspectionToolId == MAIN_ID }
        val control = (target as PsiJavaFile).classes.single { it.name == "ImportControl" }.textRange

        assertEquals(listOf("Api"), warnings.map { it.text })
        assertTrue(control.containsOffset(warnings.single().startOffset))
        assertEquals(listOf("ImportTarget: \"ArchUnitLens\" inspection"), notices(target))
    }

    fun testSuppressWarningsOnThePackageStatementDoesNotReachItsOwnWarning() {
        val packageInfo = addFile("suppression/convention/package-info.java")
        val classes = addFile("suppression/convention/Widget.java")

        assertEquals(mapOf("Widget" to 1, "Gadget" to 0), highlightsPerClass(classes, MAIN_ID).mapValues { it.value.size })
        assertEquals(listOf("Gadget: \"ArchUnitLens\" inspection"), notices(classes))
        myFixture.configureFromExistingVirtualFile(packageInfo.virtualFile)
        val highlights = myFixture.doHighlighting()
        assertEquals(listOf("com.example.suppression.convention"), highlights.filter { it.inspectionToolId == MAIN_ID }.map { it.text })
        assertEmpty(highlights.filter { it.inspectionToolId == NOTICE_ID })
    }

    /**
     * Issue #263: a warning on the package name of `package-info.java` lies in no declaration and no statement, so
     * a `//noinspection` comment before the package statement does not hide it, and no suppress action is available on it
     * on any release line: from 2026.2 the platform "Suppress for field" action would write a doc comment there. The
     * Inspect Code results view reuses the actions of one element for the others, so the actions of a class warning,
     * which include that action, must not be available on the package statement either.
     */
    fun testNoSuppressionReachesTheWarningOnThePackageStatement() {
        val packageInfo = addFile("suppression/commented/package-info.java")
        myFixture.configureFromExistingVirtualFile(packageInfo.virtualFile)
        val highlights = myFixture.doHighlighting()
        val warnings = highlights.filter { it.inspectionToolId == MAIN_ID }
        assertEquals(listOf("com.example.suppression.commented"), warnings.map { it.text })
        assertEmpty(highlights.filter { it.inspectionToolId == NOTICE_ID })
        assertEmpty(offeredSuppressActions(warnings.single().startOffset))
        val packageAnchor = checkNotNull(myFixture.file.findElementAt(warnings.single().startOffset))

        val classes = addFile("suppression/convention/Widget.java")
        val classWarning = highlightsPerClass(classes, MAIN_ID).getValue("Widget").single()
        assertTrue(offeredSuppressActions(classWarning.startOffset).contains("Suppress for class"))
        val classActions = ArchUnitLensInspection().getBatchSuppressActions(myFixture.file.findElementAt(classWarning.startOffset))
        assertEmpty(classActions.filter { it.isAvailable(project, packageAnchor) }.map { it.name })
        assertEmpty(classActions.mapNotNull { (it as? ContainerBasedSuppressQuickFix)?.getContainer(packageAnchor) })
    }

    /** The results view may also take the actions from the package statement first and reuse them for every declaration. */
    fun testActionsTakenOnThePackageStatementServeEveryDeclaration() {
        val packageInfo = addFile("suppression/commented/package-info.java")
        myFixture.configureFromExistingVirtualFile(packageInfo.virtualFile)
        val packageActions = ArchUnitLensInspection().getBatchSuppressActions(myFixture.file.findElementAt(myFixture.file.text.indexOf("com.")))

        val holder = addHolder()
        for (declaration in HOLDER_DECLARATIONS) {
            val anchor = checkNotNull(holder.findElementAt(holder.text.indexOf(declaration)))
            val platformNames = availableNames(PlatformSuppressTool().getBatchSuppressActions(anchor), anchor)
            assertNotEmpty(platformNames)
            assertEquals(declaration, platformNames, availableNames(packageActions, anchor))
        }
    }

    /**
     * From IntelliJ IDEA 2026.2 (build 262) `PsiPackageStatement` is a `PsiJavaDocumentedElement`, so the platform suppressor
     * reads an `@noinspection` tag in a doc comment before the package statement; earlier lines ignore it. The notice does not
     * mark that comment (#327). The branch before 262 goes away when `since-build` reaches 262.
     */
    fun testNoinspectionDocCommentOnThePackageStatementFollowsTheReleaseLine() {
        val plain = "@Deprecated\npackage com.example.suppression.commented;\n"
        val packageInfo = myFixture.addJavaFileAtPackagePath("package-info.java", plain)
        myFixture.configureFromExistingVirtualFile(packageInfo.virtualFile)
        assertEquals(listOf("com.example.suppression.commented"), packageWarnings(MAIN_ID))

        WriteAction.runAndWait<Throwable> {
            VfsUtil.saveText(packageInfo.virtualFile, "/** @noinspection ArchUnitLens */\n$plain")
        }
        myFixture.configureFromExistingVirtualFile(packageInfo.virtualFile)
        if (ApplicationInfo.getInstance().build.baselineVersion >= 262) {
            assertEmpty(packageWarnings(MAIN_ID))
        } else {
            assertEquals(listOf("com.example.suppression.commented"), packageWarnings(MAIN_ID))
        }
        assertEmpty(packageWarnings(NOTICE_ID))
    }

    private fun packageWarnings(toolId: String): List<String> = myFixture.doHighlighting().filter { it.inspectionToolId == toolId }.map { it.text }

    fun testDeclarationsKeepThePlatformSuppressActions() {
        val holder = addHolder()
        for (declaration in HOLDER_DECLARATIONS) {
            val anchor = checkNotNull(holder.findElementAt(holder.text.indexOf(declaration)))
            val platformNames = availableNames(PlatformSuppressTool().getBatchSuppressActions(anchor), anchor)
            assertEquals(declaration, platformNames, availableNames(ArchUnitLensInspection().getBatchSuppressActions(anchor), anchor))
        }
        myFixture.configureFromExistingVirtualFile(holder.virtualFile)
        val text = holder.text
        assertTrue(offeredSuppressActions(text.indexOf("Holder {")).contains("Suppress for class"))
        assertTrue(offeredSuppressActions(text.indexOf("count")).contains("Suppress for field"))
        assertTrue(offeredSuppressActions(text.indexOf("Holder()")).contains("Suppress for method"))
        assertTrue(offeredSuppressActions(text.indexOf("run")).contains("Suppress for method"))
    }

    fun testWrappedSuppressForClassWritesTheAnnotationAndHidesTheWarning() {
        assertEquals("@SuppressWarnings(\"ArchUnitLens\")", applySuppressActionOnWidget("Suppress for class", suppressAll = false))
    }

    fun testWrappedSuppressAllForClassWritesTheAnnotationAndHidesTheWarning() {
        assertEquals("@SuppressWarnings(\"ALL\")", applySuppressActionOnWidget("Suppress all inspections for class", suppressAll = true))
    }

    /** Applies the action named [name] on the warning of `Widget` through Alt+Enter and returns the annotation it wrote. */
    private fun applySuppressActionOnWidget(
        name: String,
        suppressAll: Boolean,
    ): String {
        val widget = addFile("suppression/convention/Widget.java")
        val warning = highlightsPerClass(widget, MAIN_ID).getValue("Widget").single()
        val anchor = checkNotNull(myFixture.file.findElementAt(warning.startOffset))
        val action = ArchUnitLensInspection().getBatchSuppressActions(anchor).filter { it.isAvailable(project, anchor) }.single { it.name == name }
        assertInstanceOf(action, PackageStatementSuppressGuard::class.java)
        assertEquals(suppressAll, action.isSuppressAll)

        myFixture.editor.caretModel.moveToOffset(warning.startOffset)
        myFixture.launchAction(myFixture.filterAvailableIntentions(name).first { it.text == name })
        assertEmpty(highlightsPerClass(widget, MAIN_ID).getValue("Widget"))
        val widgetClass = (myFixture.file as PsiJavaFile).classes.single { it.name == "Widget" }
        return checkNotNull(widgetClass.modifierList).annotations.single().text
    }

    private fun addHolder(): PsiFile = myFixture.addJavaFileAtPackagePath(
        "Holder.java",
        """
        package com.example.suppression.holder;

        public class Holder {
            private int count;

            public Holder() {
            }

            void run() {
            }
        }
        """.trimIndent(),
    )

    private fun availableNames(
        actions: Array<SuppressQuickFix>,
        anchor: PsiElement,
    ): List<String> = actions.filter { it.isAvailable(project, anchor) }.map { it.name }

    private fun offeredSuppressActions(offset: Int): List<String> {
        val anchor = checkNotNull(myFixture.file.findElementAt(offset))
        return availableNames(ArchUnitLensInspection().getBatchSuppressActions(anchor), anchor)
    }

    /** The same inspection id without the plugin's actions: the platform's own suppress actions. */
    private class PlatformSuppressTool : LocalInspectionTool() {
        override fun getShortName() = MAIN_ID

        override fun buildVisitor(
            holder: ProblemsHolder,
            isOnTheFly: Boolean,
        ): PsiElementVisitor = PsiElementVisitor.EMPTY_VISITOR
    }

    fun testGeneratedOnThePackageSuppressesEveryInspectionWithoutNotice() {
        val packageInfo = addFile("suppression/generated/package-info.java")
        val target = addFile("suppression/generated/GeneratedPackageTarget.java")
        val control = addFile("suppression/Targets.java")

        assertEquals(mapOf("GeneratedPackageTarget" to 0), highlightsPerClass(target, MAIN_ID).mapValues { it.value.size })
        assertEquals(1, highlightsPerClass(control, MAIN_ID).getValue("Unsuppressed").size)
        myFixture.configureFromExistingVirtualFile(packageInfo.virtualFile)
        assertEmpty(myFixture.doHighlighting().filter { it.inspectionToolId == NOTICE_ID })
    }

    fun testSuppressWarningsInPackageInfoSuppressesNothingAndGetsNoNotice() {
        val packageInfo = addFile("suppression/packaged/package-info.java")
        val target = addFile("suppression/packaged/PackagedTarget.java")

        assertEquals(
            mapOf("PackagedTarget" to 1, "PackagedSuppressed" to 0),
            highlightsPerClass(target, MAIN_ID).mapValues { it.value.size },
        )
        assertEquals(listOf("PackagedSuppressed: \"ArchUnitLens\" inspection"), notices(target))
        myFixture.configureFromExistingVirtualFile(packageInfo.virtualFile)
        assertEmpty(myFixture.doHighlighting().filter { it.inspectionToolId == NOTICE_ID })
    }

    fun testPlatformSuppressesTheRuleLintWarningOnlyInTheseForms() {
        val rules = addFile("suppression/LintRules.java")

        assertEquals(
            mapOf(
                "LintUnsuppressed" to 1,
                "LintClassAnnotation" to 0,
                "LintFieldAnnotation" to 0,
                "LintFieldAnnotationArray" to 0,
                "LintFieldComment" to 1,
                "LintFieldDocTag" to 0,
                "LintClassComment" to 1,
                "LintAll" to 0,
                "LintMainId" to 1,
            ),
            highlightsPerClass(rules, RULE_LINT_ID).mapValues { it.value.size },
        )
    }

    fun testNoticeMarksEachIdOfThisPluginInAFormThatSuppresses() {
        val targets = addFile("suppression/Targets.java")

        assertEquals(
            listOf(
                "ClassAnnotation: \"ArchUnitLens\" inspection",
                "ClassAnnotationArray: \"ArchUnitLens\" inspection",
                "ClassAnnotationNamedValue: \"ArchUnitLens\" inspection",
                "ClassAnnotationCommaList: \"unchecked, ArchUnitLens\" inspection",
                "ClassAnnotationConstant: Ids.LENS inspection",
                "ClassAnnotationRuleLintId: \"ArchUnitLensRuleLint\" ruleLint",
                "MethodAnnotation: \"ArchUnitLens\" inspection",
                "FieldAnnotation: \"ArchUnitLens\" inspection",
                "LocalVariableAnnotation: \"ArchUnitLens\" inspection",
                "ParameterAnnotation: \"ArchUnitLens\" inspection",
                "StatementComment: ArchUnitLens inspection",
                "StatementCommentList: ArchUnitLens inspection",
                "OuterStatementComment: ArchUnitLens inspection",
                "DeclarationStatementComment: ArchUnitLens inspection",
                "ClassDocTag: ArchUnitLens inspection",
                "MethodDocTag: ArchUnitLens inspection",
                "FieldDocTag: ArchUnitLens inspection",
                "ParameterAnnotationBody: \"ArchUnitLens\" inspection",
                "RecordComponentAnnotation: \"ArchUnitLens\" inspection",
                "LocalClassDocTag: ArchUnitLens inspection",
            ),
            notices(targets),
        )
        // ALL also suppresses the notice itself, so the visitor's own decision is read without the platform's filter.
        assertEquals(
            listOf(
                "ClassAnnotation", "ClassAnnotationArray", "ClassAnnotationNamedValue", "ClassAnnotationCommaList",
                "ClassAnnotationConstant", "ClassAnnotationWithNoticeId", "ClassAnnotationRuleLintId", "MethodAnnotation",
                "FieldAnnotation", "LocalVariableAnnotation", "ParameterAnnotation", "StatementComment", "StatementCommentList",
                "OuterStatementComment", "DeclarationStatementComment", "ClassDocTag", "MethodDocTag", "FieldDocTag",
                "ClassAnnotationAllWithId", "ParameterAnnotationBody", "RecordComponentAnnotation", "LocalClassDocTag",
            ),
            unfilteredNoticeClasses(targets),
        )

        val rules = addFile("suppression/LintRules.java")
        assertEquals(
            listOf(
                "LintClassAnnotation: \"ArchUnitLensRuleLint\" ruleLint",
                "LintFieldAnnotation: \"ArchUnitLensRuleLint\" ruleLint",
                "LintFieldAnnotationArray: \"ArchUnitLensRuleLint\" ruleLint",
                "LintFieldDocTag: ArchUnitLensRuleLint ruleLint",
                "LintMainId: \"ArchUnitLens\" inspection",
            ),
            notices(rules),
        )
    }

    fun testNoticeIsAWeakWarningWithTheMessageOfTheSuppressedInspection() {
        myFixture.configureFromExistingVirtualFile(addFile("suppression/LintRules.java").virtualFile)
        val notices = myFixture.doHighlighting().filter { it.inspectionToolId == NOTICE_ID }

        assertEquals(setOf(HighlightSeverity.WEAK_WARNING), notices.mapTo(HashSet()) { it.severity })
        assertEquals(
            setOf(ArchUnitLensBundle.message("suppression.notice.ruleLint"), ArchUnitLensBundle.message("suppression.notice.inspection")),
            notices.mapTo(HashSet()) { it.description },
        )
    }

    fun testNoticeOnlyInJavaSourceRoots() {
        val suppressed = "package com.example.suppression;\n\n@SuppressWarnings(\"ArchUnitLens\")\nclass Elsewhere {\n}\n"
        assertEquals(1, noticeCount(myFixture.addFileToProject("com/example/suppression/Elsewhere.java", suppressed).virtualFile))

        myFixture.withContentRoot(module, "suppression-test-source", ContentRootKind.TEST_SOURCE) { root ->
            assertEquals(1, noticeCount(VfsTestUtil.createFile(root, "com/example/suppression/Elsewhere.java", suppressed)))
        }
        myFixture.withContentRoot(module, "suppression-content", ContentRootKind.CONTENT) { root ->
            assertEquals(0, noticeCount(VfsTestUtil.createFile(root, "com/example/suppression/Elsewhere.java", suppressed)))
        }
    }

    /** The top-level classes that the visitor reports in, in file order, without the suppression filter of the platform. */
    private fun unfilteredNoticeClasses(file: PsiFile): List<String> {
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensSuppressionInspection().buildVisitor(holder, false)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        val offsets = holder.results.map { it.psiElement.textRange.startOffset + (it.textRangeInElement?.startOffset ?: 0) }
        return (file as PsiJavaFile).classes.filter { psiClass -> offsets.any(psiClass.textRange::containsOffset) }.map { it.name!! }
    }

    /** Drives the visitor directly: the Java highlighting filter of the platform already skips files outside source roots. */
    private fun noticeCount(virtualFile: VirtualFile): Int {
        val file = requireNotNull(psiManager.findFile(virtualFile)) { "Expected PSI for $virtualFile" }
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensSuppressionInspection().buildVisitor(holder, false)
        PsiTreeUtil.processElements(file) { element ->
            element.accept(visitor)
            true
        }
        return holder.results.size
    }

    /** The notices of [file] as `class: highlighted text message`, where the message names the suppressed inspection. */
    private fun notices(file: PsiFile): List<String> {
        val messages = mapOf(
            ArchUnitLensBundle.message("suppression.notice.inspection") to "inspection",
            ArchUnitLensBundle.message("suppression.notice.ruleLint") to "ruleLint",
        )
        return highlightsPerClass(file, NOTICE_ID).flatMap { (className, infos) ->
            infos.map { "$className: ${it.text} ${messages[it.description]}" }
        }
    }

    private fun highlightsPerClass(
        file: PsiFile,
        toolId: String,
    ): Map<String, List<HighlightInfo>> {
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        val infos = myFixture.doHighlighting().filter { it.inspectionToolId == toolId }.sortedBy { it.startOffset }
        return (file as PsiJavaFile).classes.associate { psiClass ->
            psiClass.name!! to infos.filter { psiClass.textRange.containsOffset(it.startOffset) }
        }
    }

    private fun addFile(path: String): PsiFile = myFixture.addJavaFileAtPackagePath(
        path.substringAfterLast('/'),
        Path.of("src/test/testData", path).toFile().readText(),
    )
}

private const val MAIN_ID = "ArchUnitLens"
private val HOLDER_DECLARATIONS = listOf("Holder {", "count", "Holder()", "run")
private const val RULE_LINT_ID = "ArchUnitLensRuleLint"
private const val NOTICE_ID = "ArchUnitLensSuppression"
