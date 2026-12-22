package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.PsiTestUtil
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.testData
import io.github.archunitlens.ui.ArchUnitLensRuleOverviewFormatter
import io.github.archunitlens.ui.RuleOverviewItem

/** Which edits of the project make the service parse a rule file or filter a package again. */
class ArchRuleCacheInvalidationTest : ArchRuleProjectServiceTestCase() {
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
            "package com.example.domain; class OrderService {}",
        )

        val service = project.service<ArchRuleProjectService>()
        assertEquals(1, service.discoveries().size)
        val firstScan = service.scanMetrics()
        assertEquals(1, firstScan.indexedJavaCandidateFiles)
        assertEquals(1, firstScan.archRuleCandidateFiles)
        assertEquals(1, firstScan.parsedRuleCandidateFiles)

        myFixture.addFileToProject(
            "src/test/java/com/example/domain/AnotherService.java",
            "package com.example.domain; class AnotherService {}",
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

    fun testAnalyzeClassesExternalConstantEditInvalidatesRuleAndPackageCaches() {
        myFixture.addJdkStubs("java.lang.String")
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
        myFixture.addJdkStubs("java.lang.String")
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
        myFixture.addJdkStubs("java.lang.String")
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
        myFixture.addJdkStubs("java.lang.String")
        val constants = myFixture.addFileToProject("com/rules/ReasonConstants.java", testData("archrules/becauseReasonConstants.java"))
        addArchitectureRules("LayerRules.java", testData("archrules/becauseConcatenatedConstantWithoutEntryPoint.java"))
        val service = project.service<ArchRuleProjectService>()
        assertNull(service.discoveries().single().liveRule)
        assertEquals("Why: Layers stay ordered.", service.discoveries().single().descriptor.reason)

        replaceText(constants, "Layers stay ordered.", "Layers stay acyclic.")

        assertEquals("Why: Layers stay acyclic.", service.discoveries().single().descriptor.reason)
        assertEquals(1, service.scanMetrics().parsedRuleCandidateFiles)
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
