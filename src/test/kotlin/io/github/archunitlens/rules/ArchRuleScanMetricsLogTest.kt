package io.github.archunitlens.rules

import com.intellij.diagnostic.logs.DebugLogLevel
import com.intellij.diagnostic.logs.LogCategory
import com.intellij.diagnostic.logs.LogLevelConfigurationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord

/**
 * Pins that the `ArchUnit Lens scan completed` line is a debug record of the category that the README tells users to
 * enable in Help | Diagnostic Tools | Debug Log Settings.
 *
 * Records are captured with a `java.util.logging` handler on the category's logger, which is where the platform's
 * `idea.log` handler receives them too. The test logger reports debug as enabled for every category, so the message is
 * always built, but a debug record reaches the logger's handlers only when the category's level allows it, as in the
 * IDE. The platform writes records on a background queue, so each check first waits for a marker logged afterwards.
 */
class ArchRuleScanMetricsLogTest : BasePlatformTestCase() {
    private val records = CopyOnWriteArrayList<LogRecord>()

    @Volatile
    private var marker: Pair<String, CountDownLatch>? = null
    private val categoryLogger: java.util.logging.Logger = java.util.logging.Logger.getLogger(DEBUG_CATEGORY)
    private val handler = object : Handler() {
        override fun publish(record: LogRecord) {
            val pending = marker
            if (pending != null && record.message == pending.first) {
                pending.second.countDown()
            } else {
                records += record
            }
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            Path.of("src/test/testData/ruleFileDependencies/ArchTest.java").toFile().readText(),
        )
        myFixture.addFileToProject("src/test/java/com/example/ArchitectureRules.java", RULE_FILE)
        handler.level = Level.ALL
        categoryLogger.addHandler(handler)
        Disposer.register(testRootDisposable) { categoryLogger.removeHandler(handler) }
    }

    fun testDebugCategoryIsTheCategoryOfTheProjectService() {
        assertEquals(DEBUG_CATEGORY, "#" + ArchRuleProjectService::class.java.name)
    }

    fun testScanMetricsLineIsNotWrittenWithDefaultLogSettings() {
        assertFalse(categoryLogger.isLoggable(Level.FINE))
        val service = project.service<ArchRuleProjectService>()

        assertEquals(listOf("services_are_interfaces"), service.discoveries().map { it.ruleName })
        myFixture.addFileToProject("src/main/java/com/example/service/OrderService.java", ORDER_SERVICE)
        assertEquals(listOf("services_are_interfaces"), service.discoveries().map { it.ruleName })

        awaitLoggedRecords()
        assertEmpty(scanCompletedRecords().map { "${it.level}: ${it.message}" })
    }

    fun testRestoringTheDebugLogSettingsStopsTheLine() {
        val restore = enableDebugCategoryUntilDisposed()
        val service = project.service<ArchRuleProjectService>()
        service.discoveries()
        awaitLoggedRecords()
        assertEquals(1, scanCompletedRecords().size)

        restore()

        assertNull(categoryLogger.level)
        assertFalse(categoryLogger.isLoggable(Level.FINE))
        myFixture.addFileToProject("src/main/java/com/example/service/OrderService.java", ORDER_SERVICE)
        service.discoveries()
        awaitLoggedRecords()
        assertEquals(1, scanCompletedRecords().size)
    }

    fun testScanMetricsLineIsWrittenAtDebugOncePerRecollectionWhenTheCategoryIsEnabled() {
        enableDebugCategoryUntilDisposed()
        val service = project.service<ArchRuleProjectService>()

        service.discoveries()
        awaitLoggedRecords()
        assertEquals(1, scanCompletedRecords().size)

        service.discoveries()
        service.rulesForPackage("com.example.service")
        awaitLoggedRecords()
        assertEquals(1, scanCompletedRecords().size)

        myFixture.addFileToProject("src/main/java/com/example/service/OrderService.java", ORDER_SERVICE)
        service.discoveries()
        awaitLoggedRecords()
        val written = scanCompletedRecords()
        assertEquals(2, written.size)
        written.forEach { record ->
            assertEquals(Level.FINE, record.level)
            assertEquals(DEBUG_CATEGORY, record.loggerName)
            assertTrue(record.message, Regex("executionGraphSearchMs=\\d+, executionGraphBuildMs=\\d+, durationMs=\\d+$").containsMatchIn(record.message))
        }
    }

    /**
     * Enables the category the way Debug Log Settings applies its text. The returned function, which also runs when
     * the test is disposed, restores the previous categories and asserts that the category no longer logs debug, so
     * later tests in the same JVM see the default level.
     */
    private fun enableDebugCategoryUntilDisposed(): () -> Unit {
        val manager = LogLevelConfigurationManager.getInstance()
        val previous = manager.getCategories()
        manager.addCategories(listOf(LogCategory(DEBUG_CATEGORY, DebugLogLevel.DEBUG)))
        assertTrue(categoryLogger.isLoggable(Level.FINE))
        val restore = {
            manager.setCategories(previous)
            assertFalse("Debug still enabled for $DEBUG_CATEGORY", categoryLogger.isLoggable(Level.FINE))
        }
        Disposer.register(testRootDisposable) { restore() }
        return restore
    }

    /** Logs a marker after the records under test and waits until the background log queue has delivered it. */
    private fun awaitLoggedRecords() {
        val pending = "scan metrics log test marker ${System.nanoTime()}" to CountDownLatch(1)
        marker = pending
        Logger.getInstance(DEBUG_CATEGORY).info(pending.first)
        assertTrue("Marker record was not delivered", pending.second.await(LOG_QUEUE_TIMEOUT_SECONDS, TimeUnit.SECONDS))
    }

    private fun scanCompletedRecords(): List<LogRecord> = records.filter { it.message?.contains(SCAN_COMPLETED) == true }

    private companion object {
        const val DEBUG_CATEGORY = "#io.github.archunitlens.rules.ArchRuleProjectService"
        const val SCAN_COMPLETED = "ArchUnit Lens scan completed"
        const val LOG_QUEUE_TIMEOUT_SECONDS = 10L

        val RULE_FILE =
            """
            package com.example;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            class ArchitectureRules {
                @ArchTest
                static final ArchRule services_are_interfaces =
                    classes().that().resideInAPackage("..service..").should().beInterfaces();
            }
            """.trimIndent()

        val ORDER_SERVICE =
            """
            package com.example.service;

            interface OrderService {}
            """.trimIndent()
    }
}
