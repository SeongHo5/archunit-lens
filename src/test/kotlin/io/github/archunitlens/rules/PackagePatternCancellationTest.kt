package io.github.archunitlens.rules

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A valid identifier such as [BACKTRACKING_IDENTIFIER] backtracks for seconds on [LONG_PACKAGE] in ArchUnit 1.4.1
 * (about 1.8 billion character reads), so package matching must stop when the surrounding progress is canceled.
 */
class PackagePatternCancellationTest : BasePlatformTestCase() {
    fun testCanceledProgressAbortsBacktrackingPackageMatch() {
        val pattern = PackagePattern.of(BACKTRACKING_IDENTIFIER)
        val indicator = EmptyProgressIndicator()
        indicator.cancel()
        var matchStarted = false

        val startedAt = System.nanoTime()
        val failure = runCatching {
            ProgressManager.getInstance().executeProcessUnderProgress(
                {
                    matchStarted = true
                    pattern.matches(LONG_PACKAGE)
                },
                indicator,
            )
        }.exceptionOrNull()

        assertTrue(matchStarted)
        assertTrue("Expected ProcessCanceledException but got $failure", failure is ProcessCanceledException)
        assertTrue(System.nanoTime() - startedAt < TimeUnit.SECONDS.toNanos(2))
    }

    fun testCancelingProgressDuringBacktrackingAbortsPackageMatch() {
        val pattern = PackagePattern.of(BACKTRACKING_IDENTIFIER)
        val indicator = EmptyProgressIndicator()
        val matchStarted = CountDownLatch(1)
        val outcome = ApplicationManager.getApplication().executeOnPooledThread<Throwable?> {
            runCatching {
                ProgressManager.getInstance().executeProcessUnderProgress(
                    {
                        matchStarted.countDown()
                        pattern.matches(LONG_PACKAGE)
                    },
                    indicator,
                )
            }.exceptionOrNull()
        }

        assertTrue(matchStarted.await(10, TimeUnit.SECONDS))
        // The uncanceled match runs for seconds, so it is still backtracking when the indicator is canceled.
        Thread.sleep(100)
        indicator.cancel()

        val failure = outcome.get(30, TimeUnit.SECONDS)
        assertTrue("Expected ProcessCanceledException but got $failure", failure is ProcessCanceledException)
    }

    fun testPackageMatchResultsAreUnchangedUnderProgress() {
        val cases = listOf(
            Triple("..service..", "com.example.service.order", true),
            Triple("..[api|web]..", "com.example.web.controller", true),
            Triple("..domain..", "한글.domain", false),
            // These matches read the package name more than 1,024 times, so they pass through cancellation checks.
            Triple("*..*..*..x", "com.mycompany.platform.billing.infrastructure", false),
            Triple("*..*..*..x", "com.mycompany.platform.billing.x", true),
            Triple("*..*..*..*..x", "com.mycompany.platform.billing.infrastructure", false),
            Triple("*..*..*..*..x", "com.mycompany.platform.billing.infrastructure.x", true),
        )

        cases.forEach { (identifier, packageName, expected) ->
            val pattern = PackagePattern.of(identifier)
            assertEquals("$identifier / $packageName outside progress", expected, pattern.matches(packageName))
            var underProgress: Boolean? = null
            ProgressManager.getInstance().executeProcessUnderProgress(
                { underProgress = pattern.matches(packageName) },
                EmptyProgressIndicator(),
            )
            assertEquals("$identifier / $packageName under progress", expected, underProgress)
        }
    }

    private companion object {
        const val BACKTRACKING_IDENTIFIER = "*..*..*..*..*..*..*..*..*..*..x"
        const val LONG_PACKAGE = "com.mycompany.platform.billing.infrastructure.persistence.jpa.repository.impl"
    }
}
