package io.github.archunitlens.rules

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.SmartPsiElementPointer
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class ArchRuleProjectServiceTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
    }

    fun testArchIgnoreChangesRefreshWarmDiscoveryAndPackageCaches() {
        addArchIgnoreAnnotation()
        val initialSource = testData("archIgnore/MutableRules.java")
        val ruleFile = addArchitectureRules("MutableRules.java", initialSource)
        val service = project.service<ArchRuleProjectService>()
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(ruleFile) ?: error("Expected rule document")
        fun assertRules(expected: List<String>) {
            assertEquals(expected, service.discoveries().map { it.ruleName })
            assertEquals(expected, service.rulesForPackage("com.example.active").map { it.ruleName })
            assertEquals(expected, service.discoveriesForPackage("com.example.active").map { it.ruleName })
        }
        fun updateSource(source: String) {
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(source)
                documentManager.commitDocument(document)
            }
        }

        val activeRules = listOf("mutable_rule", "active_sibling")
        assertRules(activeRules)
        updateSource(initialSource.replace("// FIELD_IGNORE", "@ArchIgnore"))
        assertRules(listOf("active_sibling"))
        updateSource(initialSource)
        assertRules(activeRules)
        updateSource(initialSource.replace("// CLASS_IGNORE", "@ArchIgnore"))
        assertRules(emptyList())
        updateSource(initialSource)
        assertRules(activeRules)
    }

    fun testArchIgnoreRemainsDisabledAfterDiscoverySettingsRefresh() {
        addArchIgnoreAnnotation()
        addArchitectureRules("Rules.java", testData("archIgnore/Rules.java"))
        val service = project.service<ArchRuleProjectService>()
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = ""
            assertEquals(listOf("active_sibling", "active_nested"), service.discoveries().map { it.ruleName })
            assertEquals(
                listOf("active_sibling", "active_nested"),
                service.rulesForPackage("com.example.ignoredfield.active.nested").map { it.ruleName },
            )
            state.excludedPathFragments = "example"
            assertTrue(service.discoveries().isEmpty())
            state.excludedPathFragments = ""
            assertEquals(listOf("active_sibling", "active_nested"), service.discoveries().map { it.ruleName })
            assertEquals(
                listOf("active_sibling", "active_nested"),
                service.rulesForPackage("com.example.ignoredclass.active.nested").map { it.ruleName },
            )
        } finally {
            state.excludedPathFragments = original
        }
    }

    fun testArchIgnoreResolutionChangesInvalidateUnchangedRuleFileCache() {
        val realAnnotation = addArchIgnoreAnnotation()
        val sourceRoot = myFixture.tempDirFixture.getFile("src/test/java") ?: error("Expected Java source root")
        PsiTestUtil.addSourceRoot(module, sourceRoot)
        try {
            addArchitectureRules("WildcardRules.java", testData("archIgnore/WildcardRules.java"))
            val service = project.service<ArchRuleProjectService>()
            assertTrue(service.discoveries().isEmpty())
            assertTrue(service.rulesForPackage("com.example.active").isEmpty())

            WriteCommandAction.runWriteCommandAction(project) { realAnnotation.delete() }
            val unrelatedAnnotation = myFixture.addFileToProject(
                "src/test/java/com/example/fake/ArchIgnore.java",
                testData("archIgnore/UnrelatedArchIgnore.java"),
            )
            assertEquals(listOf("wildcard_rule"), service.discoveries().map { it.ruleName })
            assertEquals(listOf("wildcard_rule"), service.rulesForPackage("com.example.active").map { it.ruleName })
            assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)

            WriteCommandAction.runWriteCommandAction(project) { unrelatedAnnotation.delete() }
            addArchIgnoreAnnotation()
            assertTrue(service.discoveries().isEmpty())
            assertTrue(service.rulesForPackage("com.example.active").isEmpty())
        } finally {
            PsiTestUtil.removeSourceRoot(module, sourceRoot)
        }
    }

    private fun addArchIgnoreAnnotation(): PsiFile = myFixture.addFileToProject(
        "src/test/java/com/tngtech/archunit/junit/ArchIgnore.java",
        testData("archIgnore/ArchIgnore.java"),
    )

    /** Declares `@ArchTest` and the `@AnalyzeClasses` the rule classes carry, so every name of a rule file resolves. */
    private fun addArchTestAnnotation(): PsiFile {
        myFixture.addFileToProject("src/test/java/com/tngtech/archunit/junit/AnalyzeClasses.java", testData("ruleFileDependencies/AnalyzeClasses.java"))
        return myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            testData("ruleFileDependencies/ArchTest.java"),
        )
    }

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

    fun testDeclaredRulesRestoreOnlyThePointersOfMembersWithTheLookedUpName() {
        addArchTestAnnotation()
        val file = addArchitectureRules("NamedRules.java", testData("archrules/membersWithSharedNames.java"))
        val service = project.service<ArchRuleProjectService>()
        val restores = AtomicInteger()
        val declaredRules = DeclaredRules(service.declaredRulesOf(file).map { it.countingPointerRestores(restores) })
        val members = PsiTreeUtil.findChildrenOfAnyType(file, PsiField::class.java, PsiMethod::class.java).toList()

        val found = members.associate { member -> member.memberLabel() to declaredRules.discoveryOf(member)?.id }

        assertEquals(
            mapOf(
                "NamedRules.first" to RuleId("NamedRules", RuleMemberKind.FIELD, "first"),
                "NamedRules.second" to RuleId("NamedRules", RuleMemberKind.FIELD, "second"),
                "NamedRules.third" to RuleId("NamedRules", RuleMemberKind.FIELD, "third"),
                "NamedRules.rule" to RuleId("NamedRules", RuleMemberKind.FIELD, "rule"),
                "NamedRules.rule()" to RuleId("NamedRules", RuleMemberKind.METHOD, "rule"),
                "Nested.rule" to RuleId("NamedRules\$Nested", RuleMemberKind.FIELD, "rule"),
            ),
            found,
        )
        // One restore per member with a unique name; Nested.rule also restores the field of the same name before it.
        // A scan over the file's discoveries in order would restore 1 + 2 + ... + 6 = 21 pointers.
        assertEquals(7, restores.get())
    }

    private fun ArchRuleProjectService.declaredRulesOf(file: PsiFile): List<DiscoveredArchRule> = discoveries().filter { it.descriptor.sourcePointer.virtualFile == file.virtualFile }

    private fun DiscoveredArchRule.countingPointerRestores(restores: AtomicInteger): DiscoveredArchRule {
        @Suppress("UNCHECKED_CAST")
        val pointer = descriptor.sourcePointer as SmartPsiElementPointer<PsiElement>
        val counting = object : SmartPsiElementPointer<PsiElement> by pointer {
            override fun getElement(): PsiElement? {
                restores.incrementAndGet()
                return pointer.element
            }
        }
        return copy(descriptor = descriptor.copy(sourcePointer = counting))
    }

    private fun PsiMember.memberLabel(): String = "${containingClass?.name}.$name" + if (this is PsiMethod) "()" else ""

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

    fun testDiscoverySkipsOrdinaryJavaFilesAndRevalidatesUnchangedRuleEntryPointOwnership() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controller_classes_should_end_with_controller =
                            classes()
                                    .that()
                                    .resideInAPackage("..controller..")
                                    .should()
                                    .haveSimpleNameEndingWith("Controller");
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/domain/OrderService.java",
            """
                package com.example.domain;

                class OrderService {
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.discoveries().size)
        val firstScan = service.scanMetrics()
        assertEquals(1, firstScan.indexedJavaCandidateFiles)
        assertEquals(1, firstScan.archRuleCandidateFiles)
        assertEquals(1, firstScan.parsedRuleCandidateFiles)

        myFixture.addFileToProject(
            "src/test/java/com/example/domain/AnotherService.java",
            """
                package com.example.domain;

                class AnotherService {
                }
            """.trimIndent(),
        )

        assertEquals(1, service.discoveries().size)
        val secondScan = service.scanMetrics()
        assertEquals(1, secondScan.indexedJavaCandidateFiles)
        assertEquals(1, secondScan.archRuleCandidateFiles)
        assertEquals(1, secondScan.parsedRuleCandidateFiles)
    }

    fun testDiscoveryRevalidatesExistingRuleOwnershipWhenNewCandidateAppears() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controller_classes_should_end_with_controller =
                            classes().that().resideInAPackage("..controller..")
                                    .should().haveSimpleNameEndingWith("Controller");
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.discoveries().size)

        addArchitectureRules(
            "MoreArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MoreArchitectureRules {
                    @ArchTest
                    static final ArchRule services_should_end_with_service =
                            classes().that().resideInAPackage("..service..")
                                    .should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
        )

        assertEquals(2, service.discoveries().size)
        val secondScan = service.scanMetrics()
        assertEquals(2, secondScan.indexedJavaCandidateFiles)
        assertEquals(2, secondScan.archRuleCandidateFiles)
        assertEquals(2, secondScan.parsedRuleCandidateFiles)
    }

    fun testDiscoveryReparsesEditedRuleCandidateBeforeFileSave() {
        val ruleFile = addArchitectureRules(
            "ArchitectureRules.java",
            classSuffixRule("Controller"),
        )

        val service = project.service<ArchRuleProjectService>()
        val firstRule = service.discoveries().single().liveRule
        assertEquals("Controller", firstRule.requiredSuffix)

        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile)
            ?: error("Expected document for ArchUnit rule file")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(classSuffixRule("Handler"))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        val secondRule = service.discoveries().single().liveRule
        val secondScan = service.scanMetrics()
        assertEquals("Handler", secondRule.requiredSuffix)
        assertEquals(1, secondScan.indexedJavaCandidateFiles)
        assertEquals(1, secondScan.archRuleCandidateFiles)
        assertEquals(1, secondScan.parsedRuleCandidateFiles)
    }

    fun testDiscoveryReparsesEditedRuleCandidateWhenTextHashesCollide() {
        val initialSource = classSuffixRule("AaService")
        val updatedSource = classSuffixRule("BBService")
        assertEquals(initialSource.length, updatedSource.length)
        assertEquals(initialSource.hashCode(), updatedSource.hashCode())

        addArchTestAnnotation()
        val ruleFile = addArchitectureRules("ArchitectureRules.java", initialSource)
        val service = project.service<ArchRuleProjectService>()
        val initialDiscovery = service.discoveries().single()
        assertEquals("AaService", initialDiscovery.liveRule.requiredSuffix)
        assertEquals(
            "AaService",
            service.rulesForPackage("com.example.controller").single().requiredSuffix,
        )
        // Every name in the rule file resolves, so a Java edit elsewhere keeps the cached rule and only the
        // rule file's own content stamp can detect the equal-hash edit below.
        myFixture.addFileToProject("src/test/java/com/example/domain/Unrelated.java", "package com.example.domain; class Unrelated {}")
        assertEquals("AaService", service.discoveries().single().liveRule.requiredSuffix)
        assertEquals(0, service.scanMetrics().parsedRuleCandidateFiles)

        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile)
            ?: error("Expected document for ArchUnit rule file")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(updatedSource)
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        val updatedDiscovery = service.discoveries().single()
        assertEquals("BBService", updatedDiscovery.liveRule.requiredSuffix)
        assertEquals(
            "BBService",
            service.discoveriesForPackage("com.example.controller").single().liveRule.requiredSuffix,
        )
        assertEquals(
            "BBService",
            service.rulesForPackage("com.example.controller").single().requiredSuffix,
        )
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)

        val overview = ArchUnitLensRuleOverviewFormatter.renderDetails(
            RuleOverviewItem(
                discovery = updatedDiscovery,
                sourceFileName = updatedDiscovery.descriptor.sourcePointer.element?.containingFile?.name,
            ),
            currentPackage = "com.example.controller",
        )
        assertTrue(overview.contains("BBService"))
        assertFalse(overview.contains("AaService"))
        assertTrue(overview.contains("ArchitectureRules.java"))
    }

    fun testRulesForPackageFiltersByAnalyzeScopeAndPackagePatternAndCachesLookups() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @AnalyzeClasses(packages = "com.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule controllers_should_end_with_controller =
                            classes().that().resideInAPackage("..controller..")
                                    .should().haveSimpleNameEndingWith("Controller");

                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val controllerRules = service.rulesForPackage("com.example.controller")
        assertEquals(listOf("controllers_should_end_with_controller"), controllerRules.map { it.ruleName })
        assertEquals(1, service.scanMetrics().packageLookupCacheMisses)
        assertEquals(1, service.scanMetrics().packageLookupCacheEntries)

        val cachedControllerRules = service.rulesForPackage("com.example.controller")
        assertEquals(controllerRules, cachedControllerRules)
        assertEquals(1, service.scanMetrics().packageLookupCacheHits)

        val domainRules = service.rulesForPackage("com.example.domain")
        assertEquals(listOf("domain_should_not_depend_on_infrastructure"), domainRules.map { it.ruleName })
        assertEquals(2, service.scanMetrics().packageLookupCacheEntries)
        assertEquals(2, service.scanMetrics().packageLookupCacheMisses)

        assertTrue(service.rulesForPackage("com.other.controller").isEmpty())
    }

    fun testAnalyzeClassesScopesPreservePackageLookupBoundaries() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        val service = project.service<ArchRuleProjectService>()
        val ruleFile = addArchitectureRules("ArchitectureRules.java", testData("archrules/analyzeScopeLiteral.java"))
        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile) ?: error("Expected rule document")
        val cases = mapOf(
            "analyzeScopeLiteral" to "com.allowed",
            "analyzeScopeConstant" to "com.allowed",
            "analyzeScopeBare" to "com.rules",
            "analyzeScopeEmpty" to "com.rules",
            "analyzeScopePackagesOf" to "com.allowed.domain",
        )
        cases.forEach { (fixture, packageName) ->
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(testData("archrules/$fixture.java"))
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }
            assertEquals(fixture, 1, service.rulesForPackage(packageName).size)
            assertEquals(fixture, 1, service.rulesForPackage("$packageName.child").size)
            assertTrue(fixture, service.rulesForPackage("${packageName}Other").isEmpty())
            assertTrue(fixture, service.rulesForPackage("com.outside").isEmpty())
        }
    }

    fun testAnalyzeClassesUnknownScopeRetainsDiscoveryWithoutPackageWarnings() {
        addArchitectureRules("ArchitectureRules.java", testData("archrules/analyzeScopeUnknownPackages.java"))
        val service = project.service<ArchRuleProjectService>()
        val discovery = service.discoveries().single()
        assertNull(discovery.liveRule)
        assertEquals(AnalyzeScope.Unknown, discovery.descriptor.scope)
        assertTrue(service.rulesForPackage("com.allowed").isEmpty())
        assertTrue(service.rulesForPackage("com.outside").isEmpty())
        assertTrue(service.discoveriesForPackage("com.allowed").isEmpty())
    }

    fun testAnalyzeClassesExternalConstantEditInvalidatesRuleAndPackageCaches() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        val constants = myFixture.addFileToProject("com/rules/ScopeConstants.java", testData("archrules/analyzeScopeConstants.java"))
        addArchitectureRules("ArchitectureRules.java", testData("archrules/analyzeScopeExternalConstant.java"))
        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.rulesForPackage("com.allowed").size)
        assertTrue(service.rulesForPackage("com.changed").isEmpty())
        val document = PsiDocumentManager.getInstance(project).getDocument(constants) ?: error("Expected constants document")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(testData("archrules/analyzeScopeConstants.java").replace("com.allowed", "com.changed"))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
        assertTrue(service.rulesForPackage("com.allowed").isEmpty())
        assertEquals(1, service.rulesForPackage("com.changed").size)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testBecauseExternalConstantEditRefreshesLiveRuleReason() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        val constants = myFixture.addFileToProject("com/rules/ReasonConstants.java", testData("archrules/becauseReasonConstants.java"))
        addArchitectureRules("ArchitectureRules.java", testData("archrules/becauseExternalConstant.java"))
        val service = project.service<ArchRuleProjectService>()
        assertEquals("Services stay explicit.", service.discoveries().single().descriptor.reason)
        assertEquals("Services stay explicit.", service.rulesForPackage("com.example.service").single().reason)

        replaceText(constants, "Services stay explicit.", "Services keep their suffix.")

        assertEquals("Services keep their suffix.", service.discoveries().single().descriptor.reason)
        assertEquals("Services keep their suffix.", service.rulesForPackage("com.example.service").single().reason)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testBecauseExternalConstantEditRefreshesRuleFileWithoutEntryPoints() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        val constants = myFixture.addFileToProject("com/rules/ReasonConstants.java", testData("archrules/becauseReasonConstants.java"))
        addArchitectureRules("LayerRules.java", testData("archrules/becauseExternalConstantWithoutEntryPoint.java"))
        val service = project.service<ArchRuleProjectService>()
        assertNull(service.discoveries().single().liveRule)
        assertEquals("Layers stay ordered.", service.discoveries().single().descriptor.reason)
        assertEquals("Layers stay ordered.", service.discoveriesForPackage("com.example.service").single().descriptor.reason)

        replaceText(constants, "Layers stay ordered.", "Layers stay acyclic.")

        assertEquals("Layers stay acyclic.", service.discoveries().single().descriptor.reason)
        assertEquals("Layers stay acyclic.", service.discoveriesForPackage("com.example.service").single().descriptor.reason)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testConcatenatedExternalConstantReasonRefreshesRuleFileWithoutEntryPoints() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        val constants = myFixture.addFileToProject("com/rules/ReasonConstants.java", testData("archrules/becauseReasonConstants.java"))
        addArchitectureRules("LayerRules.java", testData("archrules/becauseConcatenatedConstantWithoutEntryPoint.java"))
        val service = project.service<ArchRuleProjectService>()
        assertNull(service.discoveries().single().liveRule)
        assertEquals("Why: Layers stay ordered.", service.discoveries().single().descriptor.reason)

        replaceText(constants, "Layers stay ordered.", "Layers stay acyclic.")

        assertEquals("Why: Layers stay acyclic.", service.discoveries().single().descriptor.reason)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    private fun replaceText(
        file: PsiFile,
        oldValue: String,
        newValue: String,
    ) {
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(file) ?: error("Expected document for ${file.name}")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(document.text.replace(oldValue, newValue))
            documentManager.commitDocument(document)
        }
    }

    fun testAnalyzeClassesPackageRootEditInvalidatesProvenScope() {
        val anchor = myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        addArchitectureRules("ArchitectureRules.java", testData("archrules/analyzeScopePackagesOf.java"))
        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.rulesForPackage("com.allowed.domain").size)
        val document = PsiDocumentManager.getInstance(project).getDocument(anchor) ?: error("Expected anchor document")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(testData("archrules/analyzeScopeAnchor.java").replace("com.allowed.domain", "com.changed"))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
        assertTrue(service.rulesForPackage("com.allowed.domain").isEmpty())
        assertNull(service.discoveries().single().liveRule)
        assertEquals(AnalyzeScope.Unknown, service.discoveries().single().descriptor.scope)
    }

    fun testDiscoveriesForPackageRetainsUnsupportedMetadataByAnalyzeScope() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = "com.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule custom_proxy_helper_is_unsupported =
                            classes().that().areInterfaces()
                                    .should().notBeMetaAnnotatedWith(proxyAnnotations());
                }
            """.trimIndent(),
        )

        val service = project.service<ArchRuleProjectService>()
        val inScopeDiscoveries = service.discoveriesForPackage("com.example.api")
        assertEquals(listOf("custom_proxy_helper_is_unsupported"), inScopeDiscoveries.map { it.ruleName })
        assertTrue(inScopeDiscoveries.single().liveRule == null)

        assertTrue(service.discoveriesForPackage("com.other.api").isEmpty())
    }

    fun testHelperBackedCustomConditionsStayMetadataOnlyInPackageLookup() {
        addArchitectureRules(
            "HelperBackedCustomConditions.java",
            testData("archrules/helperBackedCustomConditions.java"),
        )

        val service = project.service<ArchRuleProjectService>()
        val discoveries = service.discoveriesForPackage("com.example.mapper")

        assertEquals(
            setOf(
                "class_helper_condition",
                "method_helper_condition",
                "constructor_helper_condition",
                "field_helper_condition",
            ),
            discoveries.map { it.ruleName }.toSet(),
        )
        assertTrue(discoveries.all { it.liveRule == null })
        assertTrue(
            discoveries.all {
                it.descriptor.supportStatus ==
                    SupportStatus.Unsupported(UnsupportedReason.HelperBackedCustomCondition)
            },
        )
        assertTrue(service.rulesForPackage("com.example.mapper").isEmpty())
        assertTrue(service.discoveriesForPackage("com.other.mapper").isEmpty())
    }

    fun testInlineMultiPackageClassRuleRevalidatesEntryPointOwnershipAfterJavaChanges() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule inline_packages = classes().that()
                            .resideInAnyPackage("..api..", "..application..").should().beRecords();
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()
        assertEquals(listOf("inline_packages"), service.discoveries().map { it.ruleName })

        myFixture.addFileToProject(
            "src/test/java/com/example/OrdinaryType.java",
            "package com.example; class OrdinaryType {}",
        )

        assertEquals(listOf("inline_packages"), service.discoveries().map { it.ruleName })
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testCommentedClassLiteralReparsesWhenTargetAppearsAfterCacheWarmup() {
        addArchitectureRules("ArchitectureRules.java", commentedClassLiteralAssignabilityRule())
        val service = project.service<ArchRuleProjectService>()

        assertNull(service.discoveries().single().liveRule)
        myFixture.addFileToProject(
            "src/test/java/com/example/Base.java",
            "package com.example; public class Base {}",
        )

        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testStringMemberConventionTargetsReparseWhenTypesAppearAfterCacheWarmup() {
        addArchitectureRules(
            "MemberRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MemberRules {
                    @ArchTest static final ArchRule mapped_methods = methods().that()
                            .areMetaAnnotatedWith("com.example.RequestMapping")
                            .should().haveRawReturnType("com.example.ResponseEntity");
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()

        assertNull(service.discoveries().single().liveRule)
        myFixture.addFileToProject(
            "src/test/java/com/example/RequestMapping.java",
            "package com.example; public @interface RequestMapping {}",
        )
        val responseEntity = myFixture.addFileToProject(
            "src/test/java/com/example/ResponseEntity.java",
            "package com.example; public class ResponseEntity<T> {}",
        )

        assertTrue(service.discoveries().single().liveRule is MemberConventionRule)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
        WriteCommandAction.runWriteCommandAction(project) { responseEntity.delete() }

        assertNull(service.discoveries().single().liveRule)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testStringMemberDeclaringClassAnnotationTargetReparsesWhenTypeAppearsAndDisappears() {
        addArchitectureRules(
            "MemberRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MemberRules {
                    @ArchTest static final ArchRule unannotated_methods_are_static = methods().that()
                            .areDeclaredInClassesThat().areNotAnnotatedWith("com.example.Component")
                            .should().beStatic();
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()

        assertNull(service.discoveries().single().liveRule)
        val component = myFixture.addFileToProject(
            "src/test/java/com/example/Component.java",
            "package com.example; public @interface Component {}",
        )

        assertTrue(service.discoveries().single().liveRule is MemberConventionRule)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
        WriteCommandAction.runWriteCommandAction(project) { component.delete() }

        assertNull(service.discoveries().single().liveRule)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testClassAnnotationStringRuleRevalidatesEntryPointOwnershipAfterJavaChanges() {
        addArchitectureRules(
            "ClassRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ClassRules {
                    @ArchTest static final ArchRule annotated = classes().that()
                            .areAnnotatedWith("com.example.Component")
                            .should().beEnums();
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.discoveries().size)
        myFixture.addFileToProject(
            "src/test/java/com/example/Unrelated.java",
            "package com.example; class Unrelated {}",
        )

        assertEquals(1, service.discoveries().size)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testSpacedAssignableCallReparsesWhenTargetDisappearsAfterCacheWarmup() {
        val target = myFixture.addFileToProject(
            "src/test/java/com/example/Base.java",
            "package com.example; public class Base {}",
        )
        addArchitectureRules("ArchitectureRules.java", spacedAssignabilityRule())
        val service = project.service<ArchRuleProjectService>()

        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
        WriteCommandAction.runWriteCommandAction(project) { target.delete() }

        assertNull(service.discoveries().single().liveRule)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
    }

    fun testSpacedAssignableCallReparsesWhenProjectRootsChange() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Base.java",
            "package com.example; public class Base {}",
        )
        addArchitectureRules("ArchitectureRules.java", spacedAssignabilityRule())
        val service = project.service<ArchRuleProjectService>()
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        val extraSourceRoot = myFixture.tempDirFixture.findOrCreateDir("alternate-source")
        PsiTestUtil.addSourceRoot(module, extraSourceRoot)
        try {
            assertTrue(service.discoveries().single().liveRule is ClassConventionRule)
            assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
        } finally {
            PsiTestUtil.removeSourceRoot(module, extraSourceRoot)
        }
    }

    fun testSettingsExcludeGeneratedRuleSourcesFromDiscovery() {
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = "generated-test"
            myFixture.addFileToProject(
                "generated-test/java/com/example/GeneratedArchitectureRules.java",
                classSuffixRule("Controller", className = "GeneratedArchitectureRules"),
            )

            assertTrue(project.service<ArchRuleProjectService>().discoveries().isEmpty())
        } finally {
            state.excludedPathFragments = original
        }
    }

    fun testChangingScanExclusionsInvalidatesDiscoveryCache() {
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = ""
            myFixture.addFileToProject(
                "generated-test/java/com/example/GeneratedArchitectureRules.java",
                classSuffixRule("Controller", className = "GeneratedArchitectureRules"),
            )

            val service = project.service<ArchRuleProjectService>()
            assertEquals(1, service.discoveries().size)

            state.excludedPathFragments = "generated-test"

            assertTrue(service.discoveries().isEmpty())
        } finally {
            state.excludedPathFragments = original
        }
    }

    fun testChangingScanExclusionsInvalidatesRulesForPackageCache() {
        val state = service<ArchUnitLensSettings>().state
        val original = state.excludedPathFragments
        try {
            state.excludedPathFragments = ""
            myFixture.addFileToProject(
                "generated-test/java/com/example/GeneratedArchitectureRules.java",
                classSuffixRule("Controller", className = "GeneratedArchitectureRules"),
            )

            val service = project.service<ArchRuleProjectService>()
            assertEquals(1, service.rulesForPackage("com.example.controller").size)
            assertEquals(1, service.scanMetrics().packageLookupCacheEntries)

            state.excludedPathFragments = "generated-test"

            assertTrue(service.rulesForPackage("com.example.controller").isEmpty())
            assertEquals(1, service.scanMetrics().packageLookupCacheMisses)
        } finally {
            state.excludedPathFragments = original
        }
    }

    fun testSignatureCodeAccessRuleUsesAnalyzeClassesPackageScope() {
        myFixture.addFileToProject(
            "src/test/java/java/lang/Throwable.java",
            "package java.lang; public class Throwable { public void printStackTrace() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/java/util/List.java",
            "package java.util; public interface List<E> {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/springframework/data/domain/PageImpl.java",
            "package org.springframework.data.domain; public class PageImpl<T> { public PageImpl(java.util.List<T> items) {} }",
        )
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @AnalyzeClasses(packages = "com.example.app")
                class ArchitectureRules {
                    @ArchTest static final ArchRule no_print_stack_trace = noClasses()
                            .should().callMethod(java.lang.Throwable.class, "printStackTrace")
                            .orShould().callConstructor(org.springframework.data.domain.PageImpl.class, java.util.List.class);
                }
            """.trimIndent(),
        )
        val service = project.service<ArchRuleProjectService>()

        val rule = service.rulesForPackage("com.example.app").single().asCodeAccessRule
        assertTrue(rule?.condition is ConditionExpr.Or)
        assertTrue(service.rulesForPackage("com.example.other").isEmpty())
    }

    private fun addArchitectureRules(
        fileName: String,
        code: String,
    ): PsiFile = myFixture.addFileToProject("src/test/java/com/example/$fileName", code)

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()

    private fun classSuffixRule(
        requiredSuffix: String,
        className: String = "ArchitectureRules",
    ): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class $className {
                @ArchTest
                static final ArchRule controller_classes_should_end_with_controller =
                        classes()
                                .that()
                                .resideInAPackage("..controller..")
                                .should()
                                .haveSimpleNameEndingWith("$requiredSuffix");
            }
        """.trimIndent()

    private fun commentedClassLiteralAssignabilityRule(): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                @ArchTest
                static final ArchRule assignable_types = classes().that().areNotEnums()
                        .should().beAssignableTo(com.example.Base /* target */ . /* token */ class);
            }
        """.trimIndent()

    private fun spacedAssignabilityRule(): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                @ArchTest
                static final ArchRule assignable_types = classes().that().areNotEnums()
                        .should().beAssignableTo /* gap */ ( "com.example.Base" );
            }
        """.trimIndent()
}

private const val TEST_TIMEOUT_SECONDS = 10L

/** The failure a test injects into a collection; nothing else in a collection throws it. */
private class InjectedCollectionFailure : RuntimeException("injected collection failure")
