package io.github.archunitlens.ui

import com.intellij.codeHighlighting.Pass
import com.intellij.codeInsight.daemon.impl.FileStatusMap
import com.intellij.codeInsight.daemon.impl.analysis.FileHighlightingSetting
import com.intellij.codeInsight.daemon.impl.analysis.HighlightLevelUtil
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.EditorNotificationPanel
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.inspections.EvaluationStatus
import io.github.archunitlens.inspections.EvaluationStatusKind
import io.github.archunitlens.inspections.EvaluationStatusResolver
import io.github.archunitlens.inspections.EvaluationStatusStore
import io.github.archunitlens.inspections.archUnitLensWarningsByRule
import io.github.archunitlens.rules.addArchUnitArchitecturesDeclaration
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.EvaluationTrace
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.waitForDaemonFileStatusUpdate
import io.github.archunitlens.testing.withContentRoot
import java.nio.file.Path
import java.util.function.Function
import javax.swing.JComponent

/**
 * The evaluation status banner (#182): what it says for each status of a Java file, and that it says nothing for a file
 * whose applicable rules were all evaluated, for a file that no rule applies to, or when the setting turns it off. Every
 * file without a banner has a file with a banner or a warning from the same rules asserted in the same test.
 */
class EvaluationStatusNotificationProviderTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
        myFixture.addFileToProject("src/test/java/com/rules/StatusRules.java", testData("StatusRules.java"))
        myFixture.addFileToProject(
            "src/main/java/com/withheld/annotations/Marker.java",
            "package com.withheld.annotations; public @interface Marker {}",
        )
        myFixture.addFileToProject("src/main/java/com/helper/Helper.java", "package com.helper; public class Helper { public static void touch() {} }")
        myFixture.addFileToProject("src/main/java/com/helper/Base.java", "package com.helper; public class Base {}")
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testNoBannerForFileWhoseRulesWereAllEvaluated() {
        val compliant = javaFile("com/compliant/OrderService.java", "package com.compliant; public class OrderService {}")
        val violating = javaFile("com/compliant/OrderHelper.java", "package com.compliant; public class OrderHelper {}")

        assertEquals(EvaluationStatus(EvaluationStatusKind.COMPLIANT, applicableRules = 1), statusOf(compliant))
        assertNull(bannerText(compliant))
        assertEmpty(warnedRules(compliant))
        // The same rule is evaluated in the same package: it warns about a class that breaks it.
        assertEquals(listOf("compliant_classes_end_with_Service"), warnedRules(violating))
        assertNull(bannerText(violating))
    }

    /** No rule applies, so nothing is missing; the positive control is a metadata-only rule of another package. */
    fun testNoBannerWhenNoRuleApplies() {
        val plain = javaFile("com/none/Plain.java", "package com.none; public class Plain {}")
        val metadataOnly = javaFile("com/meta/Anything.java", "package com.meta; public class Anything {}")

        assertEquals(EvaluationStatus(EvaluationStatusKind.NO_APPLICABLE_RULE), statusOf(plain))
        assertNull(bannerText(plain))
        assertNotNull(bannerText(metadataOnly))
    }

    fun testOnlyMetadataOnlyRules() {
        val file = javaFile("com/meta/Anything.java", "package com.meta; public class Anything {}")

        assertEquals(EvaluationStatus(EvaluationStatusKind.ONLY_METADATA_ONLY, applicableRules = 1, notEvaluatedRules = 1), statusOf(file))
        assertEquals(ArchUnitLensBundle.message("status.banner.onlyMetadataOnly", 1), bannerText(file))
    }

    fun testPartlyMetadataOnlyRules() {
        val file = javaFile("com/mixed/MixedService.java", "package com.mixed; public class MixedService {}")

        assertEquals(EvaluationStatus(EvaluationStatusKind.PARTLY_METADATA_ONLY, applicableRules = 2, notEvaluatedRules = 1), statusOf(file))
        assertEquals(ArchUnitLensBundle.message("status.banner.partlyMetadataOnly", 1, 2), bannerText(file))
    }

    /**
     * Issue #168: the anonymous class of `Pages` may be the one that the layer rule ignores, because javac numbers it, so the
     * verdict on its call is withheld. `Menu` makes the same call in a named class, and the same rule warns about it.
     */
    fun testWithheldVerdictOfALayerRule() {
        myFixture.addArchUnitArchitecturesDeclaration()
        myFixture.addJdkStubs("java.lang.Runnable")
        myFixture.addFileToProject(
            "src/test/java/com/rules/LayerStatusRules.java",
            """
                package com.rules;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "com.layers") class LayerStatusRules {
                    @ArchTest static final ArchRule web_accesses_no_layer = layeredArchitecture().consideringOnlyDependenciesInLayers()
                            .layer("Web").definedBy("..web..").layer("Service").definedBy("..service..")
                            .whereLayer("Web").mayNotAccessAnyLayer()
                            .ignoreDependency("com.layers.web.Pages$1", "com.layers.service.Shop");
                }
            """.trimIndent(),
        )
        javaFile("com/layers/service/Shop.java", "package com.layers.service; public class Shop { public static void sell() {} }")
        val pages = javaFile(
            "com/layers/web/Pages.java",
            "package com.layers.web; interface Pages { Runnable RUN = new Runnable() { public void run() { com.layers.service.Shop.sell(); } }; }",
        )
        val menu = javaFile("com/layers/web/Menu.java", "package com.layers.web; interface Menu { static void run() { com.layers.service.Shop.sell(); } }")

        assertEmpty(warnedRules(pages))
        assertEquals(EvaluationStatus(EvaluationStatusKind.WITHHELD_UNKNOWN, applicableRules = 1, withheldRules = 1), statusOf(pages))
        assertEquals(ArchUnitLensBundle.message("status.banner.withheldUnknown", 1), bannerText(pages))
        assertEquals(listOf("web_accesses_no_layer"), warnedRules(menu))
        assertNull(bannerText(menu))
    }

    /**
     * The annotation of `Widget` does not resolve, so the inspection withholds the selector of the rule there, and the
     * banner says so after highlighting. `Gadget` names the annotation fully, so the same rule warns about it.
     */
    fun testVerdictWithheldBecauseOfResolveFailure() {
        val widget = javaFile("com/withheld/Widget.java", "package com.withheld; @Marker public class Widget { void run() { int a = 1; } }")
        val gadget = javaFile("com/withheld/Gadget.java", "package com.withheld; @com.withheld.annotations.Marker public class Gadget {}")

        assertEmpty(warnedRules(widget, UNRESOLVED_MARKER))
        assertEquals(EvaluationStatus(EvaluationStatusKind.WITHHELD_UNKNOWN, applicableRules = 1, withheldRules = 1), statusOf(widget))
        assertEquals(ArchUnitLensBundle.message("status.banner.withheldUnknown", 1), bannerText(widget))
        assertEquals(listOf("marked_classes_end_with_Service"), warnedRules(gadget))
        assertEquals(EvaluationStatus(EvaluationStatusKind.COMPLIANT, applicableRules = 1), statusOf(gadget))
    }

    /**
     * Commenting out the only call in `run()` leaves its body without references, so the daemon re-inspects only that
     * method and the elements around it (`JavaChangeLocalityDetector`). The class, around the range, is visited again
     * and its withheld selector found again; `other()`, outside the range, is not visited, and its withheld member
     * selector must be kept. `shown()`, whose annotation resolves, is the positive control of the member rule. An edit
     * of the imports re-inspects the whole file, and the annotation that now resolves clears both.
     */
    fun testWithheldVerdictFollowsPartialAndWholeFilePasses() {
        val widget = javaFile(
            "com/partial/Widget.java",
            """
                package com.partial;
                import com.helper.Helper;
                @Marker public class Widget {
                    @Marker void other() {}
                    @com.withheld.annotations.Marker void shown() {}
                    void run() {
                        Helper.touch();
                    }
                }
            """.trimIndent(),
        )
        val bothRules = setOf("partial_marked_classes_end_with_Service", "marked_methods_are_static")
        assertEquals(listOf("marked_methods_are_static"), highlight(UNRESOLVED_MARKER))
        assertEquals(bothRules, withheldRuleNames(widget))
        assertEquals(EvaluationStatus(EvaluationStatusKind.WITHHELD_UNKNOWN, applicableRules = 2, withheldRules = 2), statusOf(widget))

        val document = myFixture.editor.document
        val call = document.text.indexOf("Helper.touch();")
        WriteCommandAction.runWriteCommandAction(project) { document.insertString(call, "// ") }
        PsiDocumentManager.getInstance(project).commitAllDocuments()
        waitForDaemonFileStatusUpdate(project)
        val dirty = requireNotNull(FileStatusMap.getDirtyTextRange(myFixture.editor, Pass.LOCAL_INSPECTIONS))
        val run = methodRange("run")
        assertTrue("dirty $dirty within run() $run", run.contains(dirty))
        assertFalse("dirty $dirty does not reach other()", dirty.intersects(methodRange("other")))

        assertEquals(listOf("marked_methods_are_static"), highlight(UNRESOLVED_MARKER))
        assertEquals(bothRules, withheldRuleNames(widget))
        assertEquals(EvaluationStatusKind.WITHHELD_UNKNOWN, statusOf(widget)?.kind)

        edit(widget, "import com.helper.Helper;", "import com.helper.Helper; import com.withheld.annotations.Marker;")
        assertEquals(setOf("partial_marked_classes_end_with_Service", "marked_methods_are_static"), highlight().toSet())
        assertEmpty(withheldRuleNames(widget))
        assertEquals(EvaluationStatus(EvaluationStatusKind.COMPLIANT, applicableRules = 2), statusOf(widget))
        assertNull(bannerText(widget))
    }

    /** The selector of a code access rule that cannot be decided for the class that holds the access withholds it. */
    fun testWithheldCodeAccessSelector() {
        val caller = javaFile(
            "com/access/Caller.java",
            "package com.access; @Marker public class Caller { void a() { com.helper.Helper.touch(); com.helper.Helper.touch(); } }",
        )
        val shown = javaFile(
            "com/access/Shown.java",
            "package com.access; @com.withheld.annotations.Marker public class Shown { void a() { com.helper.Helper.touch(); } }",
        )

        assertEmpty(warnedRules(caller, UNRESOLVED_MARKER))
        assertEquals(EvaluationStatus(EvaluationStatusKind.WITHHELD_UNKNOWN, applicableRules = 1, withheldRules = 1), statusOf(caller))
        assertEquals(setOf("marked_classes_do_not_touch"), withheldRuleNames(caller))
        assertEquals(listOf("marked_classes_do_not_touch"), warnedRules(shown))
        assertEquals(EvaluationStatusKind.COMPLIANT, statusOf(shown)?.kind)
    }

    /** A condition that cannot be decided, here a superclass that does not resolve, withholds the verdict. */
    fun testWithheldCondition() {
        val unresolved = javaFile("com/entity/OrderEntity.java", "package com.entity; public class OrderEntity extends Missing {}")
        val unrelated = javaFile("com/entity/CustomerEntity.java", "package com.entity; public class CustomerEntity {}")

        assertEmpty(warnedRules(unresolved, ExpectedErrors("a superclass that does not resolve", "Missing")))
        assertEquals(EvaluationStatus(EvaluationStatusKind.WITHHELD_UNKNOWN, applicableRules = 1, withheldRules = 1), statusOf(unresolved))
        assertEquals(listOf("entities_extend_Base"), warnedRules(unrelated))
        assertEquals(EvaluationStatusKind.COMPLIANT, statusOf(unrelated)?.kind)
    }

    /**
     * Indexing pauses the evaluation of a file whose rules the inspection evaluated. A file whose rules are not evaluated
     * after indexing either, metadata-only or with the inspection turned off by its highlighting level, and a file
     * that no rule applies to, show nothing while the IDE indexes.
     */
    fun testSkippedDuringIndexing() {
        val evaluated = javaFile("com/compliant/OrderService.java", "package com.compliant; public class OrderService {}")
        assertEquals(EvaluationStatusKind.COMPLIANT, statusOf(evaluated)?.kind)
        val metadataOnly = javaFile("com/meta/Anything.java", "package com.meta; public class Anything {}")
        assertNotNull(bannerText(metadataOnly))
        val plain = javaFile("com/none/Plain.java", "package com.none; public class Plain {}")
        assertNull(bannerText(plain))
        val skipped = javaFile("com/compliant/OrderHelper.java", "package com.compliant; public class OrderHelper {}")
        val skippedPsi = requireNotNull(psiManager.findFile(skipped))
        HighlightLevelUtil.forceRootHighlighting(skippedPsi, FileHighlightingSetting.SKIP_INSPECTION)
        try {
            assertEquals(ArchUnitLensBundle.message("status.banner.inspectionOff", 1), bannerText(skipped))
            val tracesBefore = EvaluationTrace.createdCount()

            DumbModeTestUtils.runInDumbModeSynchronously(project) {
                assertEquals(EvaluationStatus(EvaluationStatusKind.SKIPPED_DURING_INDEXING), statusOf(evaluated))
                assertEquals(ArchUnitLensBundle.message("status.banner.skippedDuringIndexing"), bannerText(evaluated))
                assertNull(statusOf(metadataOnly))
                assertNull(statusOf(skipped))
                assertNull(statusOf(plain))
            }
            assertEquals(tracesBefore, EvaluationTrace.createdCount())
        } finally {
            HighlightLevelUtil.forceRootHighlighting(skippedPsi, FileHighlightingSetting.FORCE_HIGHLIGHTING)
        }
    }

    /** A Java file outside every Java source root, in a package that a rule's scope includes. */
    fun testExcludedFromScanning() {
        val control = javaFile("com/compliant/OrderHelper.java", "package com.compliant; public class OrderHelper {}")
        assertEquals(listOf("compliant_classes_end_with_Service"), warnedRules(control))

        myFixture.withContentRoot(module, "status-content", ContentRootKind.CONTENT) { root ->
            val excluded = VfsTestUtil.createFile(root, "com/compliant/OrderHelper.java", "package com.compliant; public class OrderHelper {}")
            myFixture.openFileInEditor(excluded)

            assertEquals(EvaluationStatus(EvaluationStatusKind.EXCLUDED_FROM_SCANNING, applicableRules = 1, notEvaluatedRules = 1), statusOf(excluded))
            assertEquals(ArchUnitLensBundle.message("status.banner.excludedFromScanning", 1), bannerText(excluded))
        }
    }

    fun testInspectionOffByProfile() {
        val file = javaFile("com/compliant/OrderHelper.java", "package com.compliant; public class OrderHelper {}")
        assertEquals(listOf("compliant_classes_end_with_Service"), warnedRules(file))
        assertNull(bannerText(file))

        myFixture.disableInspections(ArchUnitLensInspection())

        assertEquals(EvaluationStatus(EvaluationStatusKind.INSPECTION_OFF, applicableRules = 1, notEvaluatedRules = 1), statusOf(file))
        assertEquals(ArchUnitLensBundle.message("status.banner.inspectionOff", 1), bannerText(file))
    }

    fun testSettingTurnsTheBannerOff() {
        val file = javaFile("com/meta/Anything.java", "package com.meta; public class Anything {}")
        assertNotNull(bannerText(file))

        service<ArchUnitLensSettings>().update { it.showEvaluationStatusBanner = false }

        assertNull(bannerText(file))
        assertEquals(EvaluationStatusKind.ONLY_METADATA_ONLY, statusOf(file)?.kind)
    }

    fun testLinksOfTheBanner() {
        val links = evaluationStatusLinks(EvaluationStatus(EvaluationStatusKind.ONLY_METADATA_ONLY, 1, 1), hasEditor = true)
        assertEquals(
            listOf("status.banner.explain", "status.banner.overview", "status.banner.dontShowAgain", "status.banner.settings")
                .map { ArchUnitLensBundle.message(it) },
            links,
        )
        assertEquals(
            listOf("status.banner.dontShowAgain", "status.banner.settings").map { ArchUnitLensBundle.message(it) },
            evaluationStatusLinks(EvaluationStatus(EvaluationStatusKind.SKIPPED_DURING_INDEXING), hasEditor = true),
        )
    }

    /** The banner of a withheld verdict also counts the metadata-only rules that apply. */
    fun testWithheldTextAlsoCountsMetadataOnlyRules() {
        assertEquals(
            ArchUnitLensBundle.message("status.banner.withheldUnknown", 2) + " " + ArchUnitLensBundle.message("status.banner.alsoNotEvaluated", 1),
            evaluationStatusText(EvaluationStatus(EvaluationStatusKind.WITHHELD_UNKNOWN, applicableRules = 4, notEvaluatedRules = 1, withheldRules = 2)),
        )
    }

    /** Closing the last editor of a file forgets its withheld verdicts. */
    fun testClosingTheFileForgetsItsStatus() {
        val widget = javaFile("com/withheld/Widget.java", "package com.withheld; @Marker public class Widget {}")
        assertEmpty(warnedRules(widget, UNRESOLVED_MARKER))
        val store = project.service<EvaluationStatusStore>()
        assertFalse(store.withheldRules(widget).isEmpty())

        FileEditorManager.getInstance(project).closeFile(widget)

        assertEmpty(store.withheldRules(widget))
        assertNull(store.rulesEvaluated(widget))
    }

    private fun javaFile(
        path: String,
        text: String,
    ): VirtualFile {
        val file = myFixture.addFileToProject("src/main/java/$path", text).virtualFile
        myFixture.configureFromExistingVirtualFile(file)
        return file
    }

    /** Highlights [file] in its editor, as the daemon does, and returns the names of the rules it warns about. */
    private fun warnedRules(
        file: VirtualFile,
        expected: ExpectedErrors? = null,
    ): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.checkedHighlighting(expected).archUnitLensWarningsByRule().map { it.first }.distinct()
    }

    /** Highlights the file of the fixture's editor as it stands, with the daemon's dirty range, and returns the rules it warns about. */
    private fun highlight(expected: ExpectedErrors? = null): List<String> = myFixture.checkedHighlighting(expected).archUnitLensWarningsByRule().map { it.first }.distinct()

    private fun withheldRuleNames(file: VirtualFile): Set<String> = project.service<EvaluationStatusStore>().withheldRules(file).mapTo(HashSet()) { it.name }

    private fun methodRange(name: String): TextRange = ReadAction.compute<TextRange, RuntimeException> {
        val psiFile = requireNotNull(PsiDocumentManager.getInstance(project).getPsiFile(myFixture.editor.document)) as PsiJavaFile
        psiFile.classes.single().findMethodsByName(name, false).single().textRange
    }

    private fun statusOf(file: VirtualFile): EvaluationStatus? = ReadAction.compute<EvaluationStatus?, RuntimeException> {
        EvaluationStatusResolver.statusOf(project, file)
    }

    /** The text of the banner the provider shows above the editor of [file], or `null` when it shows none. */
    private fun bannerText(file: VirtualFile): String? {
        val data = ReadAction.compute<Function<in FileEditor, out JComponent?>?, RuntimeException> {
            EvaluationStatusNotificationProvider().collectNotificationData(project, file)
        } ?: return null
        val editor = requireNotNull(FileEditorManager.getInstance(project).getSelectedEditor(file)) { "Expected an editor of $file" }
        return (data.apply(editor) as EditorNotificationPanel).text
    }

    private fun edit(
        file: VirtualFile,
        old: String,
        new: String,
    ) {
        val document = requireNotNull(PsiDocumentManager.getInstance(project).getDocument(psiManager.findFile(file)!!))
        WriteCommandAction.runWriteCommandAction(project) {
            val start = document.text.indexOf(old)
            assertTrue("Expected '$old' in the file", start >= 0)
            document.replaceString(start, start + old.length, new)
        }
        PsiDocumentManager.getInstance(project).commitAllDocuments()
    }

    private fun testData(name: String): String = Path.of("src/test/testData/evaluationStatus", name).toFile().readText()
}

private val UNRESOLVED_MARKER = ExpectedErrors("an annotation that does not resolve withholds the verdict", "@Marker")
