package io.github.archunitlens.testing

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.openapi.project.Project
import java.lang.reflect.InvocationTargetException

/**
 * Waits until the daemon of [project] has applied the PSI changes committed so far to its file status map, so that
 * `FileStatusMap.getDirtyTextRange` returns the range that the next highlighting re-inspects. A commit only queues the
 * changed PSI, and `PsiChangeHandler` marks its scope dirty later in a pooled-thread alarm. Until then the map holds
 * the defensive whole-file mark of the change, and a read turns that mark into a whole-file dirty scope, so the read
 * cannot be retried until it gives the narrower range. Highlighting in a test waits for that queue itself, so only a
 * test that reads the dirty range before highlighting needs this.
 *
 * The platform offers the wait only as test-only implementation API, which moved between the release lines that the
 * scheduled checks test (`.github/workflows/scheduled-checks.yml`):
 * - up to 2025.3, `DaemonCodeAnalyzerImpl.waitForUpdateFileStatusBackgroundQueueInTests()`;
 * - from 2026.1 on, `TestDaemonCodeAnalyzerImpl(project).waitForUpdateFileStatusBackgroundQueueInTests()`.
 *
 * The tests compile against each of those lines, so neither can be called directly: this looks the method up by name
 * on whichever class the running platform has and fails when neither has it, instead of reading the map unsynchronized.
 * Call the `TestDaemonCodeAnalyzerImpl` method directly once the `since-build` of the plugin reaches 2026.1.
 */
fun waitForDaemonFileStatusUpdate(project: Project) {
    val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
    val (receiver, wait) = daemon.javaClass.methods.firstOrNull { it.name == WAIT_METHOD && it.parameterCount == 0 }
        ?.let { daemon to it }
        ?: testDaemonClass()?.let { testDaemon ->
            testDaemon.getConstructor(Project::class.java).newInstance(project) to testDaemon.getMethod(WAIT_METHOD)
        }
        ?: throw AssertionError(
            "Neither DaemonCodeAnalyzerImpl nor $TEST_DAEMON_CLASS has $WAIT_METHOD(); find the wait of this platform release",
        )
    try {
        wait.invoke(receiver)
    } catch (e: InvocationTargetException) {
        throw e.cause ?: e
    }
}

private fun testDaemonClass(): Class<*>? = try {
    Class.forName(TEST_DAEMON_CLASS, true, DaemonCodeAnalyzerImpl::class.java.classLoader)
} catch (_: ClassNotFoundException) {
    null
}

private const val WAIT_METHOD = "waitForUpdateFileStatusBackgroundQueueInTests"
private const val TEST_DAEMON_CLASS = "com.intellij.codeInsight.daemon.impl.TestDaemonCodeAnalyzerImpl"
