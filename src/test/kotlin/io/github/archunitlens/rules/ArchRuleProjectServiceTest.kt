package io.github.archunitlens.rules

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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
                service.rulesForPackage("com.example.ignoredfield").map { it.ruleName },
            )
            state.excludedPathFragments = "example"
            assertTrue(service.discoveries().isEmpty())
            state.excludedPathFragments = ""
            assertEquals(listOf("active_sibling", "active_nested"), service.discoveries().map { it.ruleName })
            assertEquals(
                listOf("active_sibling", "active_nested"),
                service.rulesForPackage("com.example.ignoredclass").map { it.ruleName },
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

    private fun addArchTestAnnotation(): PsiFile = myFixture.addFileToProject(
        "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
        testData("ruleFileDependencies/ArchTest.java"),
    )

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

                class ArchitectureRules {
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

                class ArchitectureRules {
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

                class MoreArchitectureRules {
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
        val firstRule = service.discoveries().single().liveRule as ClassNameSuffixRule
        assertEquals("Controller", firstRule.requiredSuffix)

        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile)
            ?: error("Expected document for ArchUnit rule file")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(classSuffixRule("Handler"))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        val secondRule = service.discoveries().single().liveRule as ClassNameSuffixRule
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
        assertEquals("AaService", (initialDiscovery.liveRule as ClassNameSuffixRule).requiredSuffix)
        assertEquals(
            "AaService",
            (service.rulesForPackage("com.example.controller").single() as ClassNameSuffixRule).requiredSuffix,
        )
        // Every name in the rule file resolves, so a Java edit elsewhere keeps the cached rule and only the
        // rule file's own content stamp can detect the equal-hash edit below.
        myFixture.addFileToProject("src/test/java/com/example/domain/Unrelated.java", "package com.example.domain; class Unrelated {}")
        assertEquals("AaService", (service.discoveries().single().liveRule as ClassNameSuffixRule).requiredSuffix)
        assertEquals(0, service.scanMetrics().parsedRuleCandidateFiles)

        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile)
            ?: error("Expected document for ArchUnit rule file")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(updatedSource)
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        val updatedDiscovery = service.discoveries().single()
        assertEquals("BBService", (updatedDiscovery.liveRule as ClassNameSuffixRule).requiredSuffix)
        assertEquals(
            "BBService",
            (service.discoveriesForPackage("com.example.controller").single().liveRule as ClassNameSuffixRule).requiredSuffix,
        )
        assertEquals(
            "BBService",
            (service.rulesForPackage("com.example.controller").single() as ClassNameSuffixRule).requiredSuffix,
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

    fun testDumbModeUsesCachedDiscoveriesAndMarksStaleFallback() {
        addArchitectureRules(
            "ArchitectureRules.java",
            classSuffixRule("Controller"),
        )

        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.discoveries().size)

        addArchitectureRules(
            "MoreArchitectureRules.java",
            classSuffixRule("Service", className = "MoreArchitectureRules"),
        )

        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            assertEquals(1, service.discoveries().size)
            val metrics = service.scanMetrics()
            assertEquals(ArchRuleIndexingStatus.INDEXING, metrics.indexingStatus)
            assertTrue(metrics.staleCacheFallback)
        }

        assertEquals(2, service.discoveries().size)
        assertEquals(ArchRuleIndexingStatus.SMART, service.scanMetrics().indexingStatus)
    }

    fun testDumbModeDoesNotResolveNewBoundedStaticClassFacts() {
        addArchitectureRules("ArchitectureRules.java", boundedRecordRule("ArchitectureRules", "initial_records"))
        val service = project.service<ArchRuleProjectService>()
        assertEquals(listOf("initial_records"), service.discoveries().map { it.ruleName })
        assertTrue(service.discoveries().single().liveRule is ClassConventionRule)

        addArchitectureRules("MoreArchitectureRules.java", boundedRecordRule("MoreArchitectureRules", "new_records"))

        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            assertEquals(listOf("initial_records"), service.discoveries().map { it.ruleName })
            assertEquals(ArchRuleIndexingStatus.INDEXING, service.scanMetrics().indexingStatus)
        }

        assertEquals(setOf("initial_records", "new_records"), service.discoveries().map { it.ruleName }.toSet())
    }

    fun testInlineMultiPackageClassRuleRevalidatesEntryPointOwnershipAfterJavaChanges() {
        addArchitectureRules(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                class ArchitectureRules {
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

                class MemberRules {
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

                class MemberRules {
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

                class ClassRules {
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

        val rule = service.rulesForPackage("com.example.app").single() as NoClassesCodeAccessRule
        assertTrue(rule.condition is ConditionExpr.Or)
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

            class $className {
                @ArchTest
                static final ArchRule controller_classes_should_end_with_controller =
                        classes()
                                .that()
                                .resideInAPackage("..controller..")
                                .should()
                                .haveSimpleNameEndingWith("$requiredSuffix");
            }
        """.trimIndent()

    private fun boundedRecordRule(
        className: String,
        ruleName: String,
    ): String =
        """
            package com.example;

            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            class $className {
                private static final String[] PACKAGES = {"..util.."};

                @ArchTest static final ArchRule $ruleName = classes().that()
                        .resideInAnyPackage(PACKAGES).should().beRecords();
            }
        """.trimIndent()

    private fun commentedClassLiteralAssignabilityRule(): String =
        """
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.lang.ArchRule;
            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

            class ArchitectureRules {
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

            class ArchitectureRules {
                @ArchTest
                static final ArchRule assignable_types = classes().that().areNotEnums()
                        .should().beAssignableTo /* gap */ ( "com.example.Base" );
            }
        """.trimIndent()
}

private const val TEST_TIMEOUT_SECONDS = 10L
