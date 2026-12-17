package io.github.archunitlens.inspections.quickfix

import com.intellij.codeInsight.intention.IntentionAction
import com.intellij.codeInsight.intention.impl.ShowIntentionActionsHandler
import com.intellij.codeInspection.ex.QuickFixWrapper
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.vfs.ReadonlyStatusHandler
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.inspections.ArchUnitLensInspection
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import java.nio.file.Path

class GoToArchRuleQuickFixTest : BasePlatformTestCase() {
    override fun getTestDataPath(): String = "src/test/testData"

    override fun setUp() {
        super.setUp()
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
        myFixture.addFileToProject(
            "com/example/ArchitectureRules.java",
            testData("archrules/classSuffixQuickFix.java"),
        )
        val targetFile = myFixture.addFileToProject(
            "com/example/Target.java",
            testData("javaSources/classSuffixQuickFix/Target.java"),
        )
        myFixture.configureFromExistingVirtualFile(targetFile.virtualFile)
    }

    fun testFixDoesNotInheritModifyingQuickFixDefaults() {
        val wrapper = goToRuleWrapper()
        val fix = QuickFixWrapper.unwrap(wrapper) as GoToArchRuleQuickFix

        assertFalse(fix.startInWriteAction())
        assertFalse(fix.availableInBatchMode())
        assertNull(fix.getElementToMakeWritable(myFixture.file))
        assertFalse(wrapper.startInWriteAction())
        assertNull(wrapper.getElementToMakeWritable(myFixture.file))
    }

    fun testFixNavigatesToRuleFile() {
        myFixture.launchAction(goToRuleWrapper())
        UIUtil.dispatchAllInvocationEvents()

        assertEquals("ArchitectureRules.java", FileEditorManager.getInstance(project).selectedEditor?.file?.name)
    }

    fun testNavigationDoesNotPromptForReadOnlyCurrentFile() {
        val wrapper = goToRuleWrapper()
        val prompted = mutableListOf<VirtualFile>()
        project.replaceService(
            ReadonlyStatusHandler::class.java,
            object : ReadonlyStatusHandler() {
                override fun ensureFilesWritable(files: Collection<VirtualFile>): OperationStatus {
                    prompted += files
                    return object : OperationStatus() {
                        override fun getReadonlyFiles(): Array<VirtualFile> = files.toTypedArray()

                        override fun hasReadonlyFiles(): Boolean = true

                        override fun getReadonlyFilesMessage(): String = "read-only for test"
                    }
                }
            },
            testRootDisposable,
        )

        ShowIntentionActionsHandler.chooseActionAndInvoke(myFixture.file, myFixture.editor, wrapper, wrapper.text)
        UIUtil.dispatchAllInvocationEvents()

        assertTrue(prompted.isEmpty())
        assertEquals("ArchitectureRules.java", FileEditorManager.getInstance(project).selectedEditor?.file?.name)
    }

    private fun goToRuleWrapper(): IntentionAction = myFixture.getAllQuickFixes()
        .single { it.text.contains("Go to ArchUnit rule") }

    private fun testData(path: String): String = Path
        .of("src/test/testData", path)
        .toFile()
        .readText()
}
