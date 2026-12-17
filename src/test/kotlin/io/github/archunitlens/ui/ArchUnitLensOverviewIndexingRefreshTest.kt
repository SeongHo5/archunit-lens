package io.github.archunitlens.ui

import com.intellij.openapi.application.impl.NonBlockingReadActionImpl
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.IndexingTestUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes
import java.awt.Component
import java.awt.Container
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.swing.JPanel
import javax.swing.JTextArea
import javax.swing.Timer

/**
 * Whether the Rule Overview corrects the "ArchUnit is not on the classpath" cause without a manual refresh once a
 * library with ArchUnit is added and indexed (#310).
 *
 * The overview's PSI listener schedules a refresh for every change without a file: a root change publishes
 * `PsiTreeChangeEvent.PROP_ROOTS`, and entering and leaving dumb mode publish `PROP_FILE_TYPES` through
 * `FileManagerImpl`. The refresh runs `inSmartMode`, which also waits for a running scan.
 */
class ArchUnitLensOverviewIndexingRefreshTest : BasePlatformTestCase() {
    private val noArchUnitLine = ArchUnitLensBundle.message("overview.empty.cause.noArchUnit")

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
    }

    fun testAddedArchUnitLibraryClearsMissingArchUnitCause() {
        withOverview({ true }) { panel ->
            addArchUnitLibrary()

            awaitCondition { !overviewText(panel).contains(noArchUnitLine) }
        }
    }

    /**
     * The library is added while the overview is not showing and is not shown again, so only the end of dumb mode
     * can refresh the snapshot taken without ArchUnit.
     */
    fun testDumbModeWithArchUnitLibraryClearsMissingArchUnitCause() {
        var visible = true
        withOverview({ visible }) { panel ->
            visible = false
            addArchUnitLibrary()
            awaitQuiet(panel)
            assertTrue("the hidden overview keeps its snapshot", overviewText(panel).contains(noArchUnitLine))

            visible = true
            DumbModeTestUtils.runInDumbModeSynchronously(project) {}

            awaitCondition { !overviewText(panel).contains(noArchUnitLine) }
        }
    }

    /**
     * A root change and the scan and dumb indexing it starts publish several events without a file; the debounce
     * timer folds every burst into one refresh. Three bounds the bursts of one library change (the root change,
     * entering and leaving dumb mode), so a refresh per event would exceed it.
     */
    fun testLibraryChangeRefreshesBoundedNumberOfTimes() {
        withOverview({ true }) { panel ->
            val generation = refreshGeneration(panel)

            addArchUnitLibrary()
            awaitQuiet(panel)

            val refreshes = refreshGeneration(panel) - generation
            assertFalse(overviewText(panel).contains(noArchUnitLine))
            assertTrue("$refreshes refreshes for one library change", refreshes in 1..MAX_REFRESHES_PER_LIBRARY_CHANGE)
        }
    }

    private fun withOverview(
        isOverviewVisible: () -> Boolean,
        action: (JPanel) -> Unit,
    ) {
        val panel = ArchUnitLensRuleOverviewPanel(project, isOverviewVisible = isOverviewVisible)
        try {
            awaitRefresh()
            assertTrue(overviewText(panel).contains(noArchUnitLine))
            awaitQuiet(panel)
            action(panel)
        } finally {
            Disposer.dispose(panel)
        }
    }

    /** Adds a library with ArchUnit's `ArchRule` and waits until it is scanned and indexed. */
    private fun addArchUnitLibrary() {
        val directory = FileUtil.createTempDirectory("archunitlens-overview-indexing", null, true).toPath()
        JarOutputStream(Files.newOutputStream(directory.resolve(LIBRARY_JAR))).use { output ->
            output.putNextEntry(JarEntry("$ARCH_RULE_INTERNAL_NAME.class"))
            output.write(archRuleClass())
            output.closeEntry()
        }
        VfsRootAccess.allowRootAccess(testRootDisposable, directory.toString())
        PsiTestUtil.addLibrary(testRootDisposable, module, "overview-indexing", directory.toString(), LIBRARY_JAR)
        IndexingTestUtil.waitUntilIndexesAreReady(project)
    }

    private fun archRuleClass(): ByteArray = ClassWriter(0).apply {
        visit(Opcodes.V17, Opcodes.ACC_PUBLIC or Opcodes.ACC_INTERFACE or Opcodes.ACC_ABSTRACT, ARCH_RULE_INTERNAL_NAME, null, "java/lang/Object", null)
        visitEnd()
    }.toByteArray()

    /** Waits until the debounce timer fired or never started and the refresh it started ended. */
    private fun awaitQuiet(panel: JPanel) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        do {
            Thread.sleep(QUIET_MILLIS)
            awaitRefresh()
            assertTrue("The overview did not settle within 10 seconds", System.nanoTime() < deadline)
        } while (sourceChangeRefreshScheduled(panel))
        awaitRefresh()
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (true) {
            awaitRefresh()
            if (condition()) return
            assertTrue("Condition was not met within 10 seconds", System.nanoTime() < deadline)
            Thread.sleep(20)
        }
    }

    private fun awaitRefresh() {
        NonBlockingReadActionImpl.waitForAsyncTaskCompletion()
        UIUtil.dispatchAllInvocationEvents()
    }

    private fun refreshGeneration(panel: JPanel): Int = panel.javaClass.getDeclaredField("refreshGeneration").let {
        it.isAccessible = true
        it.getInt(panel)
    }

    private fun sourceChangeRefreshScheduled(panel: JPanel): Boolean = panel.javaClass
        .getDeclaredField("sourceChangeDebounceTimer")
        .let {
            it.isAccessible = true
            (it.get(panel) as Timer).isRunning
        }

    private fun overviewText(panel: JPanel): String = descendants(panel).filterIsInstance<JTextArea>().single().text

    private fun descendants(component: Component): List<Component> = listOf(component) +
        if (component is Container) component.components.flatMap(::descendants) else emptyList()

    private companion object {
        const val ARCH_RULE_INTERNAL_NAME = "com/tngtech/archunit/lang/ArchRule"
        const val LIBRARY_JAR = "overview-indexing.jar"
        const val MAX_REFRESHES_PER_LIBRARY_CHANGE = 3
        const val QUIET_MILLIS = 700L
    }
}
