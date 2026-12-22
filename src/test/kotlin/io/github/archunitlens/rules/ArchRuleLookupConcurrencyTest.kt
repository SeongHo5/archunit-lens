package io.github.archunitlens.rules

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import io.github.archunitlens.settings.ArchUnitLensSettings
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Lookups of rules from several threads: which one collects, which ones wait, and what a cancelled or failed collection leaves. */
class ArchRuleLookupConcurrencyTest : ArchRuleProjectServiceTestCase() {
    fun testDiscoveriesRequireReadAccess() {
        val service = project.service<ArchRuleProjectService>()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val failure = executor.submit<Throwable?> {
                runCatching { service.discoveries() }.exceptionOrNull()
            }.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)

            assertTrue(failure is AssertionError)
        } finally {
            executor.shutdownNowAndAwaitTermination()
        }
    }

    fun testConcurrentReadActionsPublishCompletePackageLookupSnapshot() {
        addArchitectureRules(
            "ArchitectureRules.java",
            classSuffixRule("Controller"),
        )

        val service = project.service<ArchRuleProjectService>()
        val readersReady = CountDownLatch(2)
        val startReaders = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val snapshots = (1..2).map {
                executor.submit<ArchRuleDiscoverySnapshot> {
                    ApplicationManager.getApplication().runReadAction<ArchRuleDiscoverySnapshot> {
                        readersReady.countDown()
                        check(startReaders.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                        service.discoverySnapshot("com.example.controller")
                    }
                }
            }
            assertTrue(readersReady.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            startReaders.countDown()

            snapshots.map { it.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS) }.forEach { snapshot ->
                assertEquals(listOf("controller_classes_should_end_with_controller"), snapshot.discoveries.map { it.ruleName })
                assertEquals(1, snapshot.scanMetrics.packageLookupCacheEntries)
            }
            val metrics = service.scanMetrics()
            assertEquals(1, metrics.packageLookupCacheEntries)
            assertEquals(2, metrics.packageLookupCacheHits + metrics.packageLookupCacheMisses)
        } finally {
            startReaders.countDown()
            executor.shutdownNowAndAwaitTermination()
        }
    }

    fun testConcurrentLookupsOfAStaleSnapshotShareOneCollection() {
        addArchitectureRules("ArchitectureRules.java", classSuffixRule("Controller"))
        val service = project.service<ArchRuleProjectService>()
        val readers = 4
        val otherReadersWaiting = CountDownLatch(readers - 1)
        val collections = AtomicInteger()
        service.observeCollectionsUntilDisposed(
            object : CollectionObserver {
                override fun collectionStarted() {
                    collections.incrementAndGet()
                    // The collection goes on only once every other reader waits for it, so none of them collected first.
                    check(otherReadersWaiting.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "The other readers did not wait for the collection" }
                }

                override fun waitingForCollection() {
                    otherReadersWaiting.countDown()
                }
            },
            testRootDisposable,
        )
        val executor = Executors.newFixedThreadPool(readers)
        try {
            val results = (1..readers)
                .map { executor.submit<List<DiscoveredArchRule>> { readAction { service.discoveries() } } }
                .map { it.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS) }

            assertEquals(1, collections.get())
            results.forEach { assertSame(results.first(), it) }
            assertEquals(listOf("controller_classes_should_end_with_controller"), results.first().map { it.ruleName })
            service.discoveries()
            assertEquals("the shared collection was published", 1, collections.get())
        } finally {
            executor.shutdownNowAndAwaitTermination()
        }
    }

    fun testCancelledCollectionLeavesWaitingLookupToCollectItself() {
        assertWaitingLookupCollectsAfterCollectingThreadFails(ProcessCanceledException::class.java) { collectorIndicator ->
            // What the platform does to the read action of a highlighting pass when a write action is pending.
            collectorIndicator.cancel()
            ProgressManager.checkCanceled()
        }
    }

    fun testFailedCollectionLeavesWaitingLookupToCollectItself() {
        assertWaitingLookupCollectsAfterCollectingThreadFails(InjectedCollectionFailure::class.java) {
            throw InjectedCollectionFailure()
        }
    }

    fun testWaitingLookupCancelledWhileTheCollectionFailsLeavesWithoutCollecting() {
        runLookupWaitingForAFailingCollection(
            fail = { _, waiterIndicator ->
                // A pending write action cancels both read actions; the collecting one happens to fail first.
                waiterIndicator.cancel()
                throw InjectedCollectionFailure()
            },
        ) { collector, waiter, collections ->
            assertInstanceOf(waiter.failure(), ProcessCanceledException::class.java)
            assertInstanceOf(collector.failure(), InjectedCollectionFailure::class.java)
            assertEquals("the cancelled lookup started no collection", 1, collections.get())
        }
    }

    fun testWaitingLookupLeavesWhenItsReadActionIsCancelled() {
        addArchitectureRules("ArchitectureRules.java", classSuffixRule("Controller"))
        val service = project.service<ArchRuleProjectService>()
        val collectionStarted = CountDownLatch(1)
        val releaseCollection = CountDownLatch(1)
        val lookupWaiting = CountDownLatch(1)
        val collections = AtomicInteger()
        service.observeCollectionsUntilDisposed(
            object : CollectionObserver {
                override fun collectionStarted() {
                    collections.incrementAndGet()
                    collectionStarted.countDown()
                    check(releaseCollection.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "The collection was not released" }
                }

                override fun waitingForCollection() {
                    lookupWaiting.countDown()
                }
            },
            testRootDisposable,
        )
        val waiterIndicator = EmptyProgressIndicator()
        val executor = Executors.newFixedThreadPool(2)
        try {
            val collector = executor.submit<List<DiscoveredArchRule>> { readAction { service.discoveries() } }
            assertTrue(collectionStarted.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            val waiter = executor.submit<List<DiscoveredArchRule>> {
                ProgressManager.getInstance().runProcess<List<DiscoveredArchRule>>({ readAction { service.discoveries() } }, waiterIndicator)
            }
            assertTrue(lookupWaiting.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))

            // A pending write action cancels the read action of a highlighting pass this way; the wait must end with it.
            waiterIndicator.cancel()
            assertInstanceOf(waiter.failure(), ProcessCanceledException::class.java)
            assertFalse("the collection goes on without the cancelled lookup", collector.isDone)

            releaseCollection.countDown()
            assertEquals(listOf("controller_classes_should_end_with_controller"), collector.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).map { it.ruleName })
            assertEquals(1, collections.get())
        } finally {
            releaseCollection.countDown()
            executor.shutdownNowAndAwaitTermination()
        }
    }

    fun testLookupWithChangedScanExclusionsNeitherWaitsForNorKeepsTheStaleCollection() {
        addArchitectureRules("ArchitectureRules.java", classSuffixRule("Controller"))
        val service = project.service<ArchRuleProjectService>()
        val settings = service<ArchUnitLensSettings>().state
        val originalExclusions = settings.excludedPathFragments
        val firstCollectionStarted = CountDownLatch(1)
        val releaseFirstCollection = CountDownLatch(1)
        val collections = AtomicInteger()
        service.observeCollectionsUntilDisposed(
            object : CollectionObserver {
                override fun collectionStarted() {
                    if (collections.incrementAndGet() == 1) {
                        firstCollectionStarted.countDown()
                        check(releaseFirstCollection.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "The first collection was not released" }
                    }
                }

                override fun waitingForCollection() {
                    error("A lookup with other scan exclusions waited for the collection of the old ones")
                }
            },
            testRootDisposable,
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val staleLookup = executor.submit<List<DiscoveredArchRule>> { readAction { service.discoveries() } }
            assertTrue(firstCollectionStarted.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))

            settings.excludedPathFragments = "$originalExclusions,com/example"
            val currentLookup = executor.submit<List<DiscoveredArchRule>> { readAction { service.discoveries() } }

            assertEquals(emptyList<String>(), currentLookup.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).map { it.ruleName })
            assertFalse("the current lookup did not wait for the stale collection", staleLookup.isDone)
            releaseFirstCollection.countDown()
            assertEquals(listOf("controller_classes_should_end_with_controller"), staleLookup.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).map { it.ruleName })

            assertEquals(emptyList<String>(), service.discoveries().map { it.ruleName })
            assertEquals("the stale collection did not replace the current one", 2, collections.get())
        } finally {
            releaseFirstCollection.countDown()
            executor.shutdownNowAndAwaitTermination()
            settings.excludedPathFragments = originalExclusions
        }
    }

    fun testLookupFromTheCollectingThreadDoesNotWaitForItself() {
        addArchitectureRules("ArchitectureRules.java", classSuffixRule("Controller"))
        val service = project.service<ArchRuleProjectService>()
        val nestedLookup = AtomicReference<List<DiscoveredArchRule>>()
        val collections = AtomicInteger()
        service.observeCollectionsUntilDisposed(
            object : CollectionObserver {
                override fun collectionStarted() {
                    if (collections.incrementAndGet() == 1) nestedLookup.set(service.discoveries())
                }
            },
            testRootDisposable,
        )
        val executor = Executors.newSingleThreadExecutor()
        try {
            val outerLookup = executor.submit<List<DiscoveredArchRule>> { readAction { service.discoveries() } }

            assertEquals(listOf("controller_classes_should_end_with_controller"), outerLookup.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).map { it.ruleName })
            assertEquals(listOf("controller_classes_should_end_with_controller"), nestedLookup.get().map { it.ruleName })
            assertEquals(2, collections.get())
        } finally {
            executor.shutdownNowAndAwaitTermination()
        }
    }

    fun testConcurrentFirstLookupsOfDistinctPackagesFilterEachPackageOnce() {
        addArchitectureRules("ArchitectureRules.java", classSuffixRule("Controller"))
        val service = project.service<ArchRuleProjectService>()
        service.discoveries()
        val readers = 4
        val packagesPerReader = 25
        val startReaders = CountDownLatch(1)
        val filterRuns = ConcurrentHashMap<String, AtomicInteger>()
        service.observeCollectionsUntilDisposed(
            object : CollectionObserver {
                override fun packageFilterStarted(packageName: String) {
                    filterRuns.computeIfAbsent(packageName) { AtomicInteger() }.incrementAndGet()
                }
            },
            testRootDisposable,
        )
        val executor = Executors.newFixedThreadPool(readers)
        try {
            val lookups = (0 until readers).map { reader ->
                executor.submit {
                    readAction {
                        check(startReaders.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                        repeat(packagesPerReader) { index ->
                            val packageName = "com.example.controller.r$reader.p$index"
                            val first = service.discoverySnapshot(packageName).discoveries
                            assertSame(first, service.discoverySnapshot(packageName).discoveries)
                            assertEquals(listOf("controller_classes_should_end_with_controller"), first.map { it.ruleName })
                        }
                    }
                }
            }
            startReaders.countDown()
            lookups.forEach { it.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS) }

            // A lookup that failed to publish its package would filter it again; each package is filtered exactly once.
            val packages = (0 until readers).flatMap { reader -> (0 until packagesPerReader).map { "com.example.controller.r$reader.p$it" } }
            assertEquals(packages.associateWith { 1 }, filterRuns.mapValues { it.value.get() })
            val metrics = service.scanMetrics()
            assertEquals(readers * packagesPerReader, metrics.packageLookupCacheEntries)
            assertEquals(readers * packagesPerReader, metrics.packageLookupCacheMisses)
            assertEquals(readers * packagesPerReader, metrics.packageLookupCacheHits)
            assertSame("unchanged figures keep the metrics instance", metrics, service.scanMetrics())
        } finally {
            startReaders.countDown()
            executor.shutdownNowAndAwaitTermination()
        }
    }

    fun testConcurrentFirstLookupsOfOnePackageEachFilterItAndReturnTheStoredList() {
        addArchitectureRules("ArchitectureRules.java", classSuffixRule("Controller"))
        val service = project.service<ArchRuleProjectService>()
        service.discoveries()
        val readers = 4
        val sharedPackage = "com.example.controller.shared"
        val allFiltering = CountDownLatch(readers)
        service.observeCollectionsUntilDisposed(
            object : CollectionObserver {
                override fun packageFilterStarted(packageName: String) {
                    if (packageName != sharedPackage) return
                    allFiltering.countDown()
                    // No reader goes on before every reader missed, so each first lookup races the others.
                    check(allFiltering.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "Not every first lookup filtered the package" }
                }
            },
            testRootDisposable,
        )
        val executor = Executors.newFixedThreadPool(readers)
        try {
            val results = (1..readers)
                .map { executor.submit<List<DiscoveredArchRule>> { readAction { service.discoverySnapshot(sharedPackage).discoveries } } }
                .map { it.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS) }

            results.forEach { assertSame("every racer returns the list stored first", results.first(), it) }
            assertEquals(listOf("controller_classes_should_end_with_controller"), results.first().map { it.ruleName })
            val metrics = service.scanMetrics()
            assertEquals(1, metrics.packageLookupCacheEntries)
            assertEquals("each racer counts its filter run as a miss", readers, metrics.packageLookupCacheMisses)
            assertEquals(0, metrics.packageLookupCacheHits)

            assertSame(results.first(), service.discoverySnapshot(sharedPackage).discoveries)
            assertEquals(1, service.scanMetrics().packageLookupCacheHits)
        } finally {
            repeat(readers) { allFiltering.countDown() }
            executor.shutdownNowAndAwaitTermination()
        }
    }

    /**
     * Runs a collection on a thread with its own progress indicator and makes [fail] end it once another lookup waits for
     * it. The failure must reach the collecting thread only, and the waiting lookup must collect and publish on its own.
     */
    private fun assertWaitingLookupCollectsAfterCollectingThreadFails(
        expectedFailure: Class<out Throwable>,
        fail: (collectorIndicator: ProgressIndicator) -> Unit,
    ) {
        runLookupWaitingForAFailingCollection(fail = { collectorIndicator, _ -> fail(collectorIndicator) }) { collector, waiter, collections ->
            assertEquals(listOf("controller_classes_should_end_with_controller"), waiter.get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS).map { it.ruleName })
            assertInstanceOf(collector.failure(), expectedFailure)
            assertEquals(2, collections.get())
            project.service<ArchRuleProjectService>().discoveries()
            assertEquals("the waiting lookup published its collection", 2, collections.get())
        }
    }

    /**
     * Starts a collection on one thread and, once it runs, a lookup on another; each runs under its own progress
     * indicator. The collection calls [fail] with both indicators once the lookup waits for it, then [assertOutcome]
     * checks the two futures and the number of collections started, and the lookup must have waited.
     */
    private fun runLookupWaitingForAFailingCollection(
        fail: (collectorIndicator: ProgressIndicator, waiterIndicator: ProgressIndicator) -> Unit,
        assertOutcome: (collector: Future<List<DiscoveredArchRule>>, waiter: Future<List<DiscoveredArchRule>>, collections: AtomicInteger) -> Unit,
    ) {
        addArchitectureRules("ArchitectureRules.java", classSuffixRule("Controller"))
        val service = project.service<ArchRuleProjectService>()
        val collectorIndicator = EmptyProgressIndicator()
        val waiterIndicator = EmptyProgressIndicator()
        val firstCollectionStarted = CountDownLatch(1)
        val lookupWaiting = CountDownLatch(1)
        val collections = AtomicInteger()
        service.observeCollectionsUntilDisposed(
            object : CollectionObserver {
                override fun collectionStarted() {
                    if (collections.incrementAndGet() == 1) {
                        firstCollectionStarted.countDown()
                        check(lookupWaiting.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "The other lookup did not wait for the collection" }
                        fail(collectorIndicator, waiterIndicator)
                    }
                }

                override fun waitingForCollection() {
                    lookupWaiting.countDown()
                }
            },
            testRootDisposable,
        )
        val executor = Executors.newFixedThreadPool(2)
        try {
            val collector = executor.submit<List<DiscoveredArchRule>> {
                ProgressManager.getInstance().runProcess<List<DiscoveredArchRule>>({ readAction { service.discoveries() } }, collectorIndicator)
            }
            assertTrue(firstCollectionStarted.await(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            val waiter = executor.submit<List<DiscoveredArchRule>> {
                ProgressManager.getInstance().runProcess<List<DiscoveredArchRule>>({ readAction { service.discoveries() } }, waiterIndicator)
            }

            assertOutcome(collector, waiter, collections)
            assertEquals("the lookup waited for the collection", 0L, lookupWaiting.count)
        } finally {
            executor.shutdownNowAndAwaitTermination()
        }
    }

    private fun <T> readAction(action: () -> T): T = ApplicationManager.getApplication().runReadAction<T>(action)

    /** What the task of this future threw, or `null` when it completed. */
    private fun Future<*>.failure(): Throwable? = try {
        get(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        null
    } catch (e: ExecutionException) {
        e.cause
    }

    private fun ExecutorService.shutdownNowAndAwaitTermination() {
        shutdownNow()
        assertTrue("Executor threads did not terminate", awaitTermination(TEST_TIMEOUT_SECONDS, TimeUnit.SECONDS))
    }
}

private const val TEST_TIMEOUT_SECONDS = 10L

/** The failure a test injects into a collection; nothing else in a collection throws it. */
private class InjectedCollectionFailure : RuntimeException("injected collection failure")
