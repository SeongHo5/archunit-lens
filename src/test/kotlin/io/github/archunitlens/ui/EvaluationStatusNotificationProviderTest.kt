package io.github.archunitlens.ui

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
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
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.evaluator.EvaluationTrace
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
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
     * The annotation of `Widget` does not resolve, so the inspection withholds the selector of the rule there, and the
     * banner says so after highlighting. `Gadget` names the annotation fully, so the same rule warns about it.
     */
    fun testVerdictWithheldBecauseOfResolveFailure() {
        val widget = javaFile("com/withheld/Widget.java", "package com.withheld; @Marker public class Widget { void run() { int a = 1; } }")
        val gadget = javaFile("com/withheld/Gadget.java", "package com.withheld; @com.withheld.annotations.Marker public class Gadget {}")

        assertEmpty(warnedRules(widget))
        assertEquals(EvaluationStatus(EvaluationStatusKind.WITHHELD_UNKNOWN, applicableRules = 1, withheldRules = 1), statusOf(widget))
        assertEquals(ArchUnitLensBundle.message("status.banner.withheldUnknown", 1), bannerText(widget))
        assertEquals(listOf("marked_classes_end_with_Service"), warnedRules(gadget))
        assertEquals(EvaluationStatus(EvaluationStatusKind.COMPLIANT, applicableRules = 1), statusOf(gadget))
    }

    /**
     * An edit inside a method body re-inspects only that part of the file and the elements around it; the withheld
     * verdict of the class is found again. An edit that makes the annotation resolve clears it.
     */
    fun testWithheldVerdictFollowsPartialAndWholeFilePasses() {
        val widget = javaFile("com/withheld/Widget.java", "package com.withheld; @Marker public class Widget { void run() { int a = 1; } }")
        assertEmpty(warnedRules(widget))
        assertEquals(EvaluationStatusKind.WITHHELD_UNKNOWN, statusOf(widget)?.kind)

        edit(widget, "int a = 1;", "int a = 2;")
        assertEmpty(warnedRules(widget))
        assertEquals(EvaluationStatusKind.WITHHELD_UNKNOWN, statusOf(widget)?.kind)

        edit(widget, "package com.withheld;", "package com.withheld; import com.withheld.annotations.Marker;")
        assertEquals(listOf("marked_classes_end_with_Service"), warnedRules(widget))
        assertEquals(EvaluationStatusKind.COMPLIANT, statusOf(widget)?.kind)
        assertNull(bannerText(widget))
    }

    fun testSkippedDuringIndexing() {
        val metadataOnly = javaFile("com/meta/Anything.java", "package com.meta; public class Anything {}")
        assertNotNull(bannerText(metadataOnly))
        val plain = javaFile("com/none/Plain.java", "package com.none; public class Plain {}")
        assertNull(bannerText(plain))
        val tracesBefore = EvaluationTrace.createdCount()

        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            assertEquals(EvaluationStatus(EvaluationStatusKind.SKIPPED_DURING_INDEXING), statusOf(metadataOnly))
            assertEquals(ArchUnitLensBundle.message("status.banner.skippedDuringIndexing"), bannerText(metadataOnly))
            // Nothing applied to the file before indexing started, so there is nothing to pause.
            assertNull(statusOf(plain))
        }
        assertEquals(tracesBefore, EvaluationTrace.createdCount())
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
        assertEmpty(warnedRules(widget))
        val store = project.service<EvaluationStatusStore>()
        assertFalse(store.withheldRules(widget).isEmpty())

        FileEditorManager.getInstance(project).closeFile(widget)

        assertEmpty(store.withheldRules(widget))
        assertNull(store.rulesApplied(widget))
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
    private fun warnedRules(file: VirtualFile): List<String> {
        myFixture.configureFromExistingVirtualFile(file)
        return myFixture.doHighlighting().archUnitLensWarningsByRule().map { it.first }.distinct()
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
