package io.github.archunitlens.inspections

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.codeInsight.intention.LowPriorityAction
import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.util.TextRange
import com.intellij.psi.JavaElementVisitor
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.JavaResolveResult
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaCodeReferenceElement
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiMethodCallExpression
import com.intellij.psi.PsiNewExpression
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.SmartPointerManager
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.DumbModeTestUtils
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.ui.UIUtil
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ClassConventionRule
import io.github.archunitlens.rules.ConditionExpr
import io.github.archunitlens.rules.MemberConventionRule
import io.github.archunitlens.rules.PredicateExpr
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.RulePolarity
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.rules.addArchUnitJavaModifierDeclaration
import io.github.archunitlens.rules.asCodeAccessRule
import io.github.archunitlens.rules.asDependencyRule
import io.github.archunitlens.rules.evaluator.ClassConditionViolation
import io.github.archunitlens.rules.evaluator.ExactCodeAccessEvaluator
import io.github.archunitlens.rules.evaluator.MemberSubjectEvaluator
import io.github.archunitlens.rules.requiredSuffix
import io.github.archunitlens.rules.suffixConventionRule
import io.github.archunitlens.settings.ArchUnitLensConfigurable
import io.github.archunitlens.settings.ArchUnitLensProjectSettings
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.BOX_TYPES
import io.github.archunitlens.testing.ExpectedErrors
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.checkedHighlighting
import io.github.archunitlens.testing.useDefaultProjectSettingsUntilDisposed
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.nio.file.Path
import javax.swing.JCheckBox
import javax.swing.JPanel
import javax.swing.JTextField

class ArchUnitLensInspectionTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testSettingsApplyRestartsActiveDiagnosticsWithoutSourceEdit() {
        val configurable = ArchUnitLensConfigurable()
        try {
            addControllerSuffixRule()
            configureJavaFixture("UserApi.java", "javaSources/settingsRefresh/UserApi.java")
            assertEquals(1, warningHighlights().size)
            val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
            assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
            val sourceStamp = myFixture.file.modificationStamp
            val component = configurable.createComponent() as JPanel
            val naming = component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.ruleFamily.classNaming")
            }

            naming.isSelected = false
            configurable.apply()

            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertTrue(warningHighlights().isEmpty())
            assertEquals(sourceStamp, myFixture.file.modificationStamp)

            naming.isSelected = true
            configurable.apply()
            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertEquals(1, warningHighlights().size)

            component.components.filterIsInstance<JTextField>().single().text = "src/test/java"
            configurable.apply()
            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertTrue(warningHighlights().isEmpty())
            assertEquals(sourceStamp, myFixture.file.modificationStamp)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testProjectSettingsApplyRestartsActiveDiagnosticsWithoutSourceEdit() {
        useDefaultProjectSettingsUntilDisposed(project, testRootDisposable)
        val projectSettings = project.service<ArchUnitLensProjectSettings>()
        addControllerSuffixRule()
        configureJavaFixture("UserApi.java", "javaSources/settingsRefresh/UserApi.java")
        assertEquals(1, warningHighlights().size)
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
        val sourceStamp = myFixture.file.modificationStamp

        projectSettings.update { it.classNamingRulesEnabled = false }
        assertTrue("Project values that do not hold do not restart", daemon.isAllAnalysisFinished(myFixture.file))

        projectSettings.update { it.useProjectSettings = true }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertTrue(warningHighlights().isEmpty())

        service<ArchUnitLensSettings>().update { it.classNamingRulesEnabled = false }
        assertTrue("Application values do not hold for the project", daemon.isAllAnalysisFinished(myFixture.file))

        projectSettings.update {
            it.classNamingRulesEnabled = true
            it.excludedPathFragments = "src/test/java"
        }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertTrue(warningHighlights().isEmpty())

        projectSettings.update { it.excludedPathFragments = "generated" }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(1, warningHighlights().size)

        projectSettings.update { it.useProjectSettings = false }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertTrue(warningHighlights().isEmpty())
        assertEquals(sourceStamp, myFixture.file.modificationStamp)
    }

    fun testPresentationSettingsApplyDoesNotRestartActiveDiagnostics() {
        val configurable = ArchUnitLensConfigurable()
        try {
            configureJavaFixture("Plain.java", "javaSources/settingsRefresh/Plain.java")
            warningHighlights()
            val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
            assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
            val component = configurable.createComponent() as JPanel
            component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.overview.showDiagnostics")
            }.isSelected = false
            component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.overview.showSupported")
            }.isSelected = false

            configurable.apply()

            assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testArchIgnoreSuppressesFieldAndClassWarningsButKeepsActiveSiblings() {
        addArchIgnoreAnnotation()
        addArchitectureRules(testData("archIgnore/Rules.java"))
        val target = testData("archIgnore/Target.java")
        listOf("ignoredfield", "ignoredclass").forEach { packageName ->
            myFixture.configureByText("Target.java", target.replace("com.example.active", "com.example.$packageName"))
            assertTrue(warningDescriptions().isEmpty())
        }
        myFixture.configureByText("Target.java", target)
        assertEquals(1, warningDescriptions().size)
        assertTrue(warningDescriptions().single().startsWith(problemMessageOf("FieldRules", "active_sibling")))
    }

    fun testArchIgnoreRemovalRestoresWarningsAfterWarmCache() {
        addArchIgnoreAnnotation()
        val initialSource = testData("archIgnore/MutableRules.java")
        val ruleFile = myFixture.addFileToProject("src/test/java/com/example/MutableRules.java", initialSource)
        val documentManager = PsiDocumentManager.getInstance(project)
        val document = documentManager.getDocument(ruleFile) ?: error("Expected rule document")
        myFixture.configureByText("Target.java", testData("archIgnore/Target.java"))
        assertEquals(2, warnedRuleNames().size)

        listOf("// FIELD_IGNORE", "// CLASS_IGNORE").forEach { marker ->
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(initialSource.replace(marker, "@ArchIgnore"))
                documentManager.commitDocument(document)
            }
            val expectedCount = if (marker == "// FIELD_IGNORE") 1 else 0
            assertEquals(expectedCount, warnedRuleNames().size)
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(initialSource)
                documentManager.commitDocument(document)
            }
            assertEquals(2, warnedRuleNames().size)
        }
    }

    fun testUnrelatedArchIgnoreAnnotationsPreserveWarnings() {
        addArchIgnoreAnnotation()
        myFixture.addFileToProject("src/test/java/com/example/fake/ArchIgnore.java", testData("archIgnore/UnrelatedArchIgnore.java"))
        addArchitectureRules(testData("archIgnore/UnrelatedRules.java"))
        myFixture.configureByText("Target.java", testData("archIgnore/Target.java"))
        assertEquals(listOf("active_shadowed", "active_unrelated"), warnedRuleNames().sorted())
    }

    private fun addArchIgnoreAnnotation() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchIgnore.java",
            testData("archIgnore/ArchIgnore.java"),
        )
    }

    fun testPackageDependencyBanHighlightsTheUseOfAForbiddenClassAndNotItsImport() {
        myFixture.addJdkStubs("java.util.List")
        addArchitectureRulesFixture("packageDependencyBan")
        addDependencyReferenceStubs()

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                import com.example.infrastructure.persistence.OrderJpaRepository;
                import java.util.List;

                class OrderService {
                    private OrderJpaRepository repository;
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights()
        assertEquals(listOf("OrderJpaRepository"), warnings.map(::highlightedText))
        assertTrue(myFixture.file.text.indexOf("private OrderJpaRepository") < warnings.single().startOffset)
        assertTrue(warnings.single().description.orEmpty().startsWith(problemMessage("domain_should_not_depend_on_infrastructure")))
        assertTrue(
            myFixture.getAllQuickFixes().any {
                it.text.contains(goToRuleFixText("domain_should_not_depend_on_infrastructure"))
            },
        )
    }

    fun testSettingsCanDisableDependencyRuleWarnings() {
        addArchitectureRulesFixture("packageDependencyBan")
        addDependencyReferenceStubs()
        val state = service<ArchUnitLensSettings>().state
        val original = state.dependencyRulesEnabled
        val orderService = """
            package com.example.domain.order;

            import com.example.infrastructure.persistence.OrderJpaRepository;

            class OrderService {
                private OrderJpaRepository repository;
            }
        """.trimIndent()
        try {
            state.dependencyRulesEnabled = true
            myFixture.configureByText("OrderService.java", orderService)
            assertTrue(warningDescriptions().any { it.startsWith(problemMessage("domain_should_not_depend_on_infrastructure")) })

            state.dependencyRulesEnabled = false
            myFixture.configureByText("OrderService.java", orderService)

            assertTrue(warningDescriptions().isEmpty())
        } finally {
            state.dependencyRulesEnabled = original
        }
    }

    fun testClassOnlyRulesDoNotResolveJavaReferences() {
        addControllerSuffixRule()
        val file = myFixture.configureByText(
            "OrderController.java",
            """
                package com.example.presentation.controller;

                import java.util.List;

                class OrderController {
                    private List<String> orders;

                    int count() {
                        return orders.size();
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val activeRules = project
            .service<ArchRuleProjectService>()
            .rulesForPackage(file.packageName)
        assertTrue(activeRules.any { it.requiredSuffix == "Controller" })
        assertFalse(activeRules.any { it.asDependencyRule != null })

        val references = PsiTreeUtil.findChildrenOfType(file, PsiJavaCodeReferenceElement::class.java)
        assertTrue(references.isNotEmpty())

        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        var resolutionCount = 0
        references.forEach { reference ->
            val countingReference = object : PsiJavaCodeReferenceElement by reference {
                override fun resolve(): PsiElement? {
                    resolutionCount += 1
                    return reference.resolve()
                }
            }
            visitor.visitReferenceElement(countingReference)
        }

        assertEquals(0, resolutionCount)
        assertEquals(0, countInspectionResolutions(file).total)
    }

    fun testGoToArchUnitRuleQuickFixNavigatesToRuleFile() {
        addDependencyReferenceStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_depend_on_infrastructure =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
        )

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                import com.example.infrastructure.persistence.OrderJpaRepository;

                class OrderService {
                    private OrderJpaRepository repository;
                }
            """.trimIndent(),
        )

        val fix = myFixture.getAllQuickFixes().single {
            it.text.contains(goToRuleFixText("domain_should_not_depend_on_infrastructure"))
        }
        myFixture.launchAction(fix)
        UIUtil.dispatchAllInvocationEvents()

        assertEquals("ArchitectureRules.java", FileEditorManager.getInstance(project).selectedEditor?.file?.name)
    }

    fun testPackageDependencyBanIgnoresSegmentSubstring() {
        addPackageDependencyBanRule()
        addDependencyReferenceStubs()

        myFixture.configureByText(
            "DomainService.java",
            """
                package com.example.domain.order;

                import com.example.infrastructure.persistence.OrderJpaRepository;

                class DomainService {
                    private OrderJpaRepository repository;
                }
            """.trimIndent(),
        )
        assertTrue(warningDescriptions().any { it.startsWith(problemMessage("domain_should_not_depend_on_infrastructure")) })

        myFixture.configureByText(
            "NotDomainService.java",
            """
                package com.example.notdomain.order;

                import com.example.infrastructure.persistence.OrderJpaRepository;

                class NotDomainService {
                    private OrderJpaRepository repository;
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testPackageDependencyBanIgnoresAllowedTargets() {
        myFixture.addJdkStubs("java.util.List")
        addPackageDependencyBanRule()
        addDependencyReferenceStubs()
        myFixture.addFileToProject(
            "src/test/java/com/example/domain/shared/Money.java",
            "package com.example.domain.shared; public class Money {}",
        )

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                import com.example.domain.shared.Money;
                import com.example.infrastructure.persistence.OrderJpaRepository;

                class OrderService {
                    private Money total;
                    private OrderJpaRepository repository;
                }
            """.trimIndent(),
        )
        val controlWarnings = warningDescriptions()
        assertTrue(controlWarnings.any { it.contains("com.example.infrastructure.persistence.OrderJpaRepository") })
        assertFalse(controlWarnings.any { it.contains("com.example.domain.shared.Money") })

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                import com.example.domain.shared.Money;
                import java.util.List;

                class OrderService {
                    private Money total;
                    private List<Money> payments;
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testPackageDependencyBanReportsClassesImportedOnDemandOnlyWhereTheyAreUsed() {
        addPackageDependencyBanRule()
        myFixture.addFileToProject(
            "com/example/infrastructure/persistence/OrderJpaRepository.java",
            "package com.example.infrastructure.persistence; public class OrderJpaRepository {}",
        )
        assertNotNull(JavaPsiFacade.getInstance(project).findPackage("com.example.infrastructure.persistence"))

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                import com.example.infrastructure.persistence.*;

                class OrderService {
                    private OrderJpaRepository repository;
                }
            """.trimIndent(),
        )
        assertEquals(listOf("OrderJpaRepository"), warningHighlights().map(::highlightedText))

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                import com.example.infrastructure.persistence.*;

                class OrderService {
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testPackageDependencyBanSupportsResideInAnyPackageSourceAndTarget() {
        addArchitectureRulesFixture("resideInAnyPackageDependencyBan")
        myFixture.addFileToProject(
            "src/test/java/com/example/adapter/http/OrderController.java",
            "package com.example.adapter.http; public class OrderController {}",
        )

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.application.order;

                import com.example.adapter.http.OrderController;

                class OrderService {
                    private OrderController controller;
                }
            """.trimIndent(),
        )

        val warnings = warningDescriptions()
        assertTrue(warnings.any { it.startsWith(problemMessage("application_should_not_depend_on_adapters")) })
        assertTrue(warnings.any { it.contains("com.example.adapter.http.OrderController") })
        assertTrue(warnings.any { it.contains("..adapter..") })
    }

    fun testPackageDependencyBanHighlightsResolvedReferenceKindsWithoutImports() {
        addArchitectureRulesFixture("resideInAnyPackageDependencyBan")
        addDependencyReferenceStubs()

        configureJavaFixture("OrderService.java", "javaSources/dependencyReferences/OrderService.java")

        val warnings = warningDescriptions()
        assertTrue(warnings.any { it.contains("com.example.infrastructure.persistence.BaseRepository") })
        assertTrue(warnings.any { it.contains("com.example.adapter.ExternalPort") })
        assertTrue(warnings.any { it.contains("com.example.infrastructure.persistence.OrderJpaRepository") })
        assertTrue(warnings.any { it.contains("com.example.infrastructure.persistence.OrderDto") })
        assertTrue(warnings.any { it.contains("com.example.adapter.ExternalRequest") })
    }

    fun testPackageDependencyBanReportsEachElementOncePerRequirement() {
        addPackageDependencyBanRule()
        addDependencyReferenceStubs()

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                import com.example.infrastructure.persistence.OrderJpaRepository;

                class OrderService {
                    private OrderJpaRepository[] repositories;
                }
            """.trimIndent(),
        )

        // The field type is a dependency on both OrderJpaRepository and OrderJpaRepository[], reported once.
        val warnings = warningHighlights()
        assertEquals(listOf("OrderJpaRepository"), warnings.map(::highlightedText))
        assertTrue(violationLine(warnings.single().description).orEmpty().contains(dependencyKind("fieldType")))
        assertTrue(violationLine(warnings.single().description).orEmpty().contains("'com.example.infrastructure.persistence.OrderJpaRepository'"))

        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class SecondRules {
                    @ArchTest
                    static final ArchRule order_should_not_depend_on_persistence =
                            noClasses().that().resideInAPackage("..order..")
                                    .should().dependOnClassesThat().resideInAPackage("..persistence..");
                }
            """.trimIndent(),
            "SecondRules.java",
        )
        // The rules ban the dependency through different packages, so the warnings differ in detail and stay apart.
        val warningsOfTwoRules = warningHighlights()
        assertEquals(listOf("OrderJpaRepository", "OrderJpaRepository"), warningsOfTwoRules.map(::highlightedText))
        assertEquals(
            setOf(listOf("domain_should_not_depend_on_infrastructure"), listOf("order_should_not_depend_on_persistence")),
            warningsOfTwoRules.mapTo(mutableSetOf()) { violatedRuleNames(it.description) },
        )

        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ThirdRules {
                    @ArchTest
                    static final ArchRule order_should_not_depend_on_infrastructure =
                            noClasses().that().resideInAPackage("..order..")
                                    .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
                }
            """.trimIndent(),
            "ThirdRules.java",
        )
        // A rule that bans the same dependency through the same package shares the warning of the first rule.
        val warningsOfThreeRules = warningHighlights()
        assertOneWarningPerElementAndRequirement(warningsOfThreeRules)
        assertEquals(listOf("OrderJpaRepository", "OrderJpaRepository"), warningsOfThreeRules.map(::highlightedText))
        assertEquals(
            setOf(
                listOf("domain_should_not_depend_on_infrastructure", "order_should_not_depend_on_infrastructure"),
                listOf("order_should_not_depend_on_persistence"),
            ),
            warningsOfThreeRules.mapTo(mutableSetOf()) { violatedRuleNames(it.description) },
        )
    }

    fun testPackageDependencyBanIgnoresUnresolvedReferences() {
        addPackageDependencyBanRule()

        myFixture.configureByText(
            "OrderService.java",
            """
                package com.example.domain.order;

                class OrderService {
                    private MissingInfrastructureType repository;
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions(ExpectedErrors("an unresolved type is no dependency", "MissingInfrastructureType")).isEmpty())
    }

    fun testClassNameSuffixHighlightsMissingSuffix() {
        addControllerSuffixRule()

        myFixture.configureByText(
            "UserApi.java",
            """
                package com.example.presentation.controller;

                class UserApi {
                }
            """.trimIndent(),
        )

        val warnings = warningDescriptions()
        assertEquals(
            listOf(
                problemMessage(
                    "controller_classes_should_end_with_controller",
                    ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Controller"),
                ),
            ),
            warnings,
        )
        assertTrue(myFixture.getAllQuickFixes().any { it.text.contains(appendControllerSuffixFixText()) })
        assertCorrectiveFixAndNavigationAvailable(
            appendControllerSuffixFixText(),
            goToRuleFixText("controller_classes_should_end_with_controller"),
        )
    }

    fun testClassNameSuffixIgnoresCompliantAndOutsidePackageClasses() {
        addControllerSuffixRule()

        myFixture.configureByText(
            "UserController.java",
            """
                package com.example.presentation.controller;

                class UserController {
                }
            """.trimIndent(),
        )
        assertTrue(warningDescriptions().isEmpty())

        myFixture.configureByText(
            "UserApi.java",
            """
                package com.example.presentation.api;

                class UserApi {
                }
            """.trimIndent(),
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testClassNameSuffixQuickFixAppendsRequiredSuffix() {
        addControllerSuffixRule()

        myFixture.configureByText(
            "UserApi.java",
            """
                package com.example.presentation.controller;

                class UserApi {
                }
            """.trimIndent(),
        )

        val fix = myFixture.getAllQuickFixes().single { it.text.contains(appendControllerSuffixFixText()) }
        myFixture.launchAction(fix)

        myFixture.checkResult(
            """
                package com.example.presentation.controller;

                class UserApiController {
                }
            """.trimIndent(),
        )
    }

    fun testForbiddenAnnotationHighlightsAndOffersRemoval() {
        addForbiddenServiceRule()
        addSpringServiceAnnotationStub()

        myFixture.configureByText(
            "OrderPolicy.java",
            """
                package com.example.domain.order;

                import org.springframework.stereotype.Service;

                @Service
                class OrderPolicy {
                }
            """.trimIndent(),
        )

        val warnings = warningDescriptions()
        assertEquals(
            listOf(
                problemMessage(
                    "domain_should_not_be_service",
                    ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "org.springframework.stereotype.Service"),
                ),
            ),
            warnings,
        )
        assertTrue(myFixture.getAllQuickFixes().any { it.text.contains(removeAnnotationFixText("Service")) })
        assertCorrectiveFixAndNavigationAvailable(
            removeAnnotationFixText("Service"),
            goToRuleFixText("domain_should_not_be_service"),
        )
    }

    fun testCorrectiveQuickFixesPrecedeLowPriorityRuleNavigation() {
        val file = myFixture.addFileToProject(
            "src/test/java/com/example/ArchitectureRules.java",
            """
                package com.example;

                class ArchitectureRules {
                }
            """.trimIndent(),
        )
        val sourcePointer = SmartPointerManager.createPointer<PsiElement>(file)
        val suffixRule = suffixConventionRule(
            RuleId("com.example.ArchitectureRules", RuleMemberKind.FIELD, "sample_rule"),
            "..controller..",
            "Controller",
            sourcePointer,
        )
        val annotationRule = ClassConventionRule(
            id = RuleId("com.example.ArchitectureRules", RuleMemberKind.FIELD, "sample_rule"),
            predicate = PredicateExpr.ResideInPackages(listOf("..domain..")),
            condition = ConditionExpr.BeAnnotatedWith("org.springframework.stereotype.Service", required = true),
            sourcePointer = sourcePointer,
            analyzeScope = AnalyzeScope.All,
            polarity = RulePolarity.NEGATIVE,
        )

        val suffixFixes = ArchUnitViolation.ClassConvention(
            suffixRule,
            ClassConditionViolation.MissingSuffix("Controller"),
            canAppendSuffix = true,
        ).quickFixes()
        assertTrue(suffixFixes.first().name.contains(appendControllerSuffixFixText()))
        assertTrue(suffixFixes.last() is LowPriorityAction)
        assertTrue(suffixFixes.last().name.contains(goToRuleFixText("sample_rule")))

        val annotationFixes = ArchUnitViolation.ClassConvention(
            annotationRule,
            ClassConditionViolation.ForbiddenAnnotation("org.springframework.stereotype.Service"),
            removableAnnotation = "Service",
        ).quickFixes()
        assertTrue(annotationFixes.first().name.contains(removeAnnotationFixText("Service")))
        assertTrue(annotationFixes.last() is LowPriorityAction)
        assertTrue(annotationFixes.last().name.contains(goToRuleFixText("sample_rule")))
    }

    fun testForbiddenAnnotationQuickFixRemovesOnlyForbiddenAnnotation() {
        addForbiddenServiceRule()
        addSpringServiceAnnotationStub()

        myFixture.configureByText(
            "OrderPolicy.java",
            """
                package com.example.domain.order;

                import org.springframework.stereotype.Service;

                @Deprecated
                @Service
                class OrderPolicy {
                }
            """.trimIndent(),
        )

        val fix = myFixture.getAllQuickFixes().single { it.text.contains(removeAnnotationFixText("Service")) }
        myFixture.launchAction(fix)

        myFixture.checkResult(
            """
                package com.example.domain.order;

                import org.springframework.stereotype.Service;

                @Deprecated
                class OrderPolicy {
                }
            """.trimIndent(),
        )
    }

    fun testForbiddenAnnotationIgnoresOutsidePackage() {
        addForbiddenServiceRule()
        addSpringServiceAnnotationStub()

        myFixture.configureByText(
            "InfrastructureService.java",
            """
                package com.example.infrastructure;

                import org.springframework.stereotype.Service;

                @Service
                class InfrastructureService {
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testForbiddenAnnotationIgnoresDifferentAnnotationInMatchingPackage() {
        addForbiddenServiceRule()
        addSpringServiceAnnotationStub()
        myFixture.addFileToProject(
            "src/test/java/org/springframework/stereotype/Component.java",
            """
                package org.springframework.stereotype;

                public @interface Component {
                }
            """.trimIndent(),
        )

        myFixture.configureByText(
            "OrderPolicy.java",
            """
                package com.example.domain.order;

                import org.springframework.stereotype.Component;

                @Component
                class OrderPolicy {
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testForbiddenAnnotationIgnoresMethodAndFieldAnnotations() {
        myFixture.addJdkStubs("java.lang.String")
        addForbiddenServiceRule()
        addSpringServiceAnnotationStub()

        myFixture.configureByText(
            "OrderPolicy.java",
            """
                package com.example.domain.order;

                import org.springframework.stereotype.Service;

                class OrderPolicy {
                    @Service
                    private String cachedPolicy;

                    @Service
                    void apply() {
                    }
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testAnalyzeClassesScopePreventsWarningOutsideScope() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import org.springframework.stereotype.Service;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @AnalyzeClasses(packages = "com.example.domain")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_be_service =
                            noClasses().that().resideInAPackage("..other..")
                                    .should().beAnnotatedWith(Service.class);
                }
            """.trimIndent(),
        )
        addSpringServiceAnnotationStub()

        myFixture.configureByText(
            "OtherPolicy.java",
            """
                package com.example.other;

                import org.springframework.stereotype.Service;

                @Service
                class OtherPolicy {
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testAnalyzeClassesResolvedScopesWarnOnlyInsideImportedPackages() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        val cases = mapOf(
            "analyzeScopeLiteral" to listOf("com.allowed"),
            "analyzeScopeConstant" to listOf("com.allowed"),
            "analyzeScopeMixedConstants" to listOf("com.literal", "com.allowed", "com.concatenated"),
            "analyzeScopeBare" to listOf("com.rules"),
            "analyzeScopeEmpty" to listOf("com.rules"),
            "analyzeScopePackagesOf" to listOf("com.allowed.domain"),
            "analyzeScopeCombinedPackages" to listOf("com.literal", "com.allowed.domain", "com.rules"),
        )
        val ruleFile = myFixture.addFileToProject("com/rules/ArchitectureRules.java", testData("archrules/analyzeScopeLiteral.java"))
        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile) ?: error("Expected rule document")
        cases.forEach { (fixture, packages) ->
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(testData("archrules/$fixture.java"))
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }
            packages.forEach { packageName ->
                listOf(packageName, "$packageName.child").forEach {
                    myFixture.configureByText("Target.java", testData("archrules/analyzeScopeTarget.java").replace("com.scopeTarget", it))
                    assertEquals("$fixture in $it", 1, warningDescriptions().size)
                }
                myFixture.configureByText("Target.java", testData("archrules/analyzeScopeTarget.java").replace("com.scopeTarget", "${packageName}Other"))
                assertTrue(fixture, warningDescriptions().isEmpty())
            }
            myFixture.configureByText("Target.java", testData("archrules/analyzeScopeTarget.java").replace("com.scopeTarget", "com.outside"))
            assertTrue(fixture, warningDescriptions().isEmpty())
        }
    }

    fun testAnalyzeClassesUnknownAndCustomScopesNeverProducePartialWarnings() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        myFixture.addFileToProject("com/allowed/domain/ScopeAnchor.java", testData("archrules/analyzeScopeAnchor.java"))
        val ruleFile = myFixture.addFileToProject("com/rules/ArchitectureRules.java", testData("archrules/analyzeScopeUnknownPackages.java"))
        val document = PsiDocumentManager.getInstance(project).getDocument(ruleFile) ?: error("Expected rule document")
        listOf(
            "analyzeScopeUnknownPackages", "analyzeScopeMissingPackage", "analyzeScopeMutablePackage", "analyzeScopeDynamicPackage", "analyzeScopeUnknownPackagesOf",
            "analyzeScopePrimitivePackagesOf", "analyzeScopeLocations", "analyzeScopeImportOptions",
            "analyzeScopeWholeClasspath", "analyzeScopeUnknownWholeClasspath", "analyzeScopeClasses",
        ).forEach { fixture ->
            WriteCommandAction.runWriteCommandAction(project) {
                document.setText(testData("archrules/$fixture.java"))
                PsiDocumentManager.getInstance(project).commitDocument(document)
            }
            listOf("com.allowed", "com.rules", "com.outside").forEach { packageName ->
                myFixture.configureByText("Target.java", testData("archrules/analyzeScopeTarget.java").replace("com.scopeTarget", packageName))
                assertTrue("$fixture in $packageName", warningDescriptions().isEmpty())
            }
            assertNull(fixture, project.service<ArchRuleProjectService>().discoveries().single().liveRule)
        }
    }

    fun testAnnotationExclusivityHighlightsForbiddenAnnotationWithBecauseReason() {
        addArchitectureRulesFixture("annotationExclusivityBecause")
        addMapperAnnotationStubs()

        myFixture.configureByText(
            "IndoorMapper.java",
            """
                package org.example.persistence;

                import org.example.SecondaryMapper;
                import org.apache.ibatis.annotations.Mapper;

                @Mapper
                @SecondaryMapper
                interface IndoorMapper {
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                problemMessage(
                    "mapper_annotation_must_be_exclusive",
                    ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "org.example.SecondaryMapper"),
                    ArchUnitLensBundle.message("inspection.problem.reason", "Primary and secondary mapper annotations must be exclusive."),
                ),
            ),
            warningDescriptions(),
        )
        assertTrue(
            myFixture.getAllQuickFixes().first().text.contains(removeAnnotationFixText("SecondaryMapper")),
        )
        assertTrue(
            myFixture.getAllQuickFixes().any {
                it.text.contains(goToRuleFixText("mapper_annotation_must_be_exclusive"))
            },
        )
    }

    fun testAnnotationExclusivityQuickFixRemovesForbiddenAnnotation() {
        addMapperExclusivityRule()
        addMapperAnnotationStubs()

        myFixture.configureByText(
            "IndoorMapper.java",
            """
                package org.example.persistence;

                import org.example.SecondaryMapper;
                import org.apache.ibatis.annotations.Mapper;

                @Mapper
                @SecondaryMapper
                interface IndoorMapper {
                }
            """.trimIndent(),
        )

        val fix = myFixture.getAllQuickFixes().single {
            it.text.contains(removeAnnotationFixText("SecondaryMapper"))
        }
        myFixture.checkPreviewAndLaunchAction(fix)

        myFixture.checkResult(
            """
                package org.example.persistence;

                import org.example.SecondaryMapper;
                import org.apache.ibatis.annotations.Mapper;

                @Mapper
                interface IndoorMapper {
                }
            """.trimIndent(),
        )
    }

    fun testAnnotationExclusivityIgnoresClassOutsideAnalyzeScope() {
        addMapperExclusivityRule()
        addMapperAnnotationStubs()

        myFixture.configureByText(
            "OutdoorMapper.java",
            """
                package com.example.persistence;

                import org.example.SecondaryMapper;
                import org.apache.ibatis.annotations.Mapper;

                @Mapper
                @SecondaryMapper
                interface OutdoorMapper {
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testQueryMapperRuleHighlightsClassesAndNonAssignableInterfaces() {
        addArchitectureRulesFixture("queryMapperInterface")
        addQueryMapperStub()

        myFixture.configureByText(
            "OrderQueryMapper.java",
            """
                package com.example.persistence;

                class OrderQueryMapper {
                }
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                problemMessage(
                    "query_mappers_should_be_interfaces",
                    ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface"),
                ),
                problemMessage(
                    "query_mappers_should_be_interfaces",
                    ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.QueryMapper"),
                ),
            ),
            warningDescriptions(),
        )

        myFixture.configureByText(
            "UserQueryMapper.java",
            """
                package com.example.persistence;

                interface UserQueryMapper {
                }
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                problemMessage(
                    "query_mappers_should_be_interfaces",
                    ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.QueryMapper"),
                ),
            ),
            warningDescriptions(),
        )
    }

    fun testQueryMapperRuleAcceptsAssignableInterfaceAndScope() {
        addArchitectureRulesFixture("queryMapperInterface")
        addQueryMapperStub()

        myFixture.configureByText(
            "OrderQueryMapper.java",
            """
                package com.example.persistence;

                import com.example.QueryMapper;

                interface OrderQueryMapper extends QueryMapper {
                }
            """.trimIndent(),
        )
        assertTrue(warningDescriptions().isEmpty())

        myFixture.configureByText(
            "ExternalQueryMapper.java",
            """
                package com.other.persistence;

                class ExternalQueryMapper {
                }
            """.trimIndent(),
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testClassMetaAnnotationRuleMatchesDirectAndRecursiveAnnotations() {
        addArchitectureRulesFixture("literalClassMetaAnnotation")
        addProxyAnnotationStubs()

        val cases = listOf(
            "com.example.Proxy" to true,
            "com.example.Transactional" to true,
            "com.example.ComposedTransactional" to true,
            "com.example.DeepComposedTransactional" to true,
            "com.example.CyclicProxyA" to true,
            "com.example.CyclicUnrelatedA" to false,
            "com.example.Unrelated" to false,
            "com.example.missing.Unresolved" to false,
        )
        cases.forEach { (annotation, expectedWarning) ->
            myFixture.configureByText(
                "RemoteGateway.java",
                """
                    package com.example.api;

                    @$annotation
                    interface RemoteGateway {
                    }
                """.trimIndent(),
            )
            assertEquals(
                annotation,
                if (expectedWarning) {
                    listOf(
                        problemMessage(
                            "proxy_annotations_belong_on_concrete_classes",
                            ArchUnitLensBundle.message("inspection.problem.class.forbiddenMetaAnnotation", "com.example.Proxy"),
                        ),
                    )
                } else {
                    emptyList()
                },
                warningDescriptions(ExpectedErrors("an unresolved annotation gets no warning", annotation).takeIf { annotation == "com.example.missing.Unresolved" }),
            )
        }
    }

    fun testClassMetaAnnotationRuleHighlightsOnlyInterfaces() {
        addArchitectureRulesFixture("literalClassMetaAnnotation")
        addProxyAnnotationStubs()
        myFixture.configureByText(
            "RemoteGatewayImpl.java",
            """
                package com.example.api;

                import com.example.Transactional;

                @Transactional
                class RemoteGatewayImpl {
                }
            """.trimIndent(),
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testMethodMetaAnnotationRuleMatchesDirectAndRecursiveAnnotations() {
        addArchitectureRulesFixture("literalMethodMetaAnnotation")
        addProxyAnnotationStubs()

        val cases = listOf(
            "com.example.Proxy" to true,
            "com.example.Transactional" to true,
            "com.example.ComposedTransactional" to true,
            "com.example.DeepComposedTransactional" to true,
            "com.example.CyclicProxyA" to true,
            "com.example.CyclicUnrelatedA" to false,
            "com.example.Unrelated" to false,
            "com.example.missing.Unresolved" to false,
        )
        cases.forEach { (annotation, expectedWarning) ->
            myFixture.configureByText(
                "RemoteGateway.java",
                """
                    package com.example.api;

                    interface RemoteGateway {
                        @$annotation
                        void execute();
                    }
                """.trimIndent(),
            )
            assertEquals(
                annotation,
                if (expectedWarning) {
                    listOf(
                        problemMessage(
                            "interface_methods_must_not_have_proxy_annotations",
                            ArchUnitLensBundle.message("inspection.problem.member.forbiddenMetaAnnotation", "com.example.Proxy"),
                        ),
                    )
                } else {
                    emptyList()
                },
                warningDescriptions(ExpectedErrors("an unresolved annotation gets no warning", annotation).takeIf { annotation == "com.example.missing.Unresolved" }),
            )
        }
    }

    fun testMethodMetaAnnotationRuleHighlightsOnlyInterfaceMethods() {
        addArchitectureRulesFixture("literalMethodMetaAnnotation")
        addProxyAnnotationStubs()
        myFixture.configureByText(
            "RemoteGatewayImpl.java",
            """
                package com.example.api;

                import com.example.Transactional;

                class RemoteGatewayImpl {
                    @Transactional
                    void execute() {
                    }
                }
            """.trimIndent(),
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testLiteralMethodMetaAnnotationRuleKeepsAnnotationRangeAndRemovalQuickFix() {
        addArchitectureRulesFixture("literalMethodMetaAnnotation")
        addProxyAnnotationStubs()
        myFixture.configureByText(
            "RemoteGateway.java",
            """
                package com.example.api;

                interface RemoteGateway {
                    @com.example.Proxy
                    void execute();
                }
            """.trimIndent(),
        )

        val warning = warningHighlights().single()
        assertEquals("@com.example.Proxy", myFixture.file.text.substring(warning.startOffset, warning.endOffset))
        val fixes = myFixture.getAllQuickFixes()
        assertTrue(
            fixes.map { it.text }.toString(),
            fixes.any { it.text.contains(removeAnnotationFixText("Proxy")) },
        )
    }

    fun testForbiddenMetaAnnotationRetentionExcludesSourceWarningsAndRemovalFixes() {
        addRetentionAnnotationStubs()
        addArchitectureRulesFixture("forbiddenMetaAnnotationRetention")
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 2, discoveries.count { it.liveRule != null })
        val cases = listOf(
            "SourceViaRuntime" to false,
            "RuntimeViaSource" to false,
            "DefaultViaSource" to false,
            "SourceCycleA" to false,
            "UnresolvedRetention" to false,
            "ClassViaRuntime" to true,
            "RuntimeViaClass" to true,
            "DefaultViaDefault" to true,
            "CycleA" to true,
        )
        cases.forEach { (annotation, retained) ->
            myFixture.configureByText(
                "Gateway.java",
                testData("javaSources/annotationRetention/MetaAnnotatedGateway.java").replace("__ANNOTATION__", annotation),
            )
            assertEquals(annotation, if (retained) 2 else 0, warningHighlights().size)
            assertEquals(
                annotation,
                retained,
                myFixture.getAllQuickFixes().any { it.text.contains(removeAnnotationFixText(annotation)) },
            )
        }
    }

    fun testMetaAnnotationRetentionPreservesSourceAnnotationWhenRemovingRetainedViolation() {
        addRetentionAnnotationStubs()
        addArchitectureRulesFixture("forbiddenMetaAnnotationRetention")
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 2, discoveries.count { it.liveRule != null })
        myFixture.configureByText(
            "Gateway.java",
            testData("javaSources/annotationRetention/RemoveRetainedMetaAnnotation.java"),
        )
        assertEquals(1, warningHighlights().size)
        myFixture.launchAction(myFixture.getAllQuickFixes().single { it.text.contains(removeAnnotationFixText("ClassViaRuntime")) })
        assertTrue(myFixture.file.text.contains("@com.example.SourceViaRuntime"))
        assertFalse(myFixture.file.text.contains("@com.example.ClassViaRuntime"))
        assertTrue(warningHighlights().isEmpty())
    }

    fun testMetaAnnotationRetentionInClassMemberSelectionsAndNegativeConditions() {
        addRetentionAnnotationStubs()
        addArchitectureRulesFixture("metaAnnotationRetention")
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 4, discoveries.count { it.liveRule != null })
        val cases = listOf(
            "SourceViaRuntime" to false,
            "RuntimeViaSource" to false,
            "DefaultViaSource" to false,
            "UnresolvedRetention" to false,
            "ClassViaRuntime" to true,
            "RuntimeViaClass" to true,
            "DefaultViaDefault" to true,
        )
        cases.forEach { (annotation, retained) ->
            myFixture.configureByText(
                "Target.java",
                testData("javaSources/annotationRetention/MetaAnnotatedTarget.java").replace("__ANNOTATION__", annotation),
            )
            assertEquals(annotation, if (retained) 4 else 0, warningHighlights().size)
        }
    }

    fun testMetaAnnotationRetentionEditsRefreshLiveFacts() {
        addRetentionAnnotationStubs()
        addArchitectureRulesFixture("forbiddenMetaAnnotationRetention")
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), 2, discoveries.count { it.liveRule != null })
        myFixture.configureByText(
            "Gateway.java",
            testData("javaSources/annotationRetention/MetaAnnotatedGateway.java").replace("__ANNOTATION__", "SourceViaRuntime"),
        )
        assertTrue(warningHighlights().isEmpty())
        val annotationClass = JavaPsiFacade.getInstance(project).findClass("com.example.SourceViaRuntime", myFixture.file.resolveScope)!!
        val value = annotationClass.modifierList!!.findAnnotation("java.lang.annotation.Retention")!!.findDeclaredAttributeValue("value")!!
        WriteCommandAction.runWriteCommandAction(project) {
            value.replace(JavaPsiFacade.getElementFactory(project).createExpressionFromText("RetentionPolicy.RUNTIME", value))
        }
        assertEquals(2, warningHighlights().size)
        assertTrue(myFixture.getAllQuickFixes().any { it.text.contains(removeAnnotationFixText("SourceViaRuntime")) })
    }

    private fun addRetentionAnnotationStubs() {
        myFixture.addFileToProject("src/test/java/java/lang/annotation/Retention.java", testData("javaSources/annotationRetention/Retention.java"))
        myFixture.addFileToProject("src/test/java/java/lang/annotation/RetentionPolicy.java", testData("javaSources/annotationRetention/RetentionPolicy.java"))
        myFixture.addFileToProject("src/test/java/com/example/Annotations.java", testData("javaSources/annotationRetention/Annotations.java"))
    }

    fun testCustomMetaAnnotationHelperRemainsUnsupportedWithoutWarning() {
        addArchitectureRulesFixture("unsupportedCustomPredicate")
        addProxyAnnotationStubs()

        myFixture.configureByText(
            "RemoteGateway.java",
            """
                package com.example.api;

                import com.example.Transactional;

                @Transactional
                interface RemoteGateway {
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testHelperBackedCustomConditionRemainsMetadataOnlyWithoutWarning() {
        myFixture.addJdkStubs("java.lang.Object")
        addArchitectureRulesFixture("helperBackedCustomConditions")

        myFixture.configureByText(
            "BrokenMapper.java",
            """
                package com.example.mapper;

                class BrokenMapper {
                    Object state;

                    BrokenMapper() {
                    }

                    void map() {
                    }
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testClassConventionReportsIndependentAndShouldViolations() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Mapper.java",
            "package com.example; public @interface Mapper {}",
        )
        addArchitectureRulesFixture("classConventionMapper")
        configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")

        val highlights = warningHighlights()
        val warnings = highlights.mapNotNull { it.description }
        assertEquals(3, warnings.size)
        assertTrue(highlights.all { myFixture.file.text.substring(it.startOffset, it.endOffset) == "BrokenAdapter" })
        assertTrue(warnings[0].contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")))
        assertTrue(warnings[1].contains(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Mapper")))
        assertTrue(warnings[2].contains(ArchUnitLensBundle.message("inspection.problem.class.missingAnnotation", "com.example.Mapper")))
    }

    fun testClassConventionWithADefaultPackageAnnotationClassLiteralIsLive() {
        myFixture.addFileToProject("com/tngtech/archunit/junit/AnalyzeClasses.java", testData("realLibrary/junit/AnalyzeClasses.java"))
        myFixture.addFileToProject("DefaultMarker.java", "public @interface DefaultMarker {}")
        myFixture.addFileToProject(
            "DefaultPackageRules.java",
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = "")
                class DefaultPackageRules {
                    @ArchTest
                    static final ArchRule orders_are_not_marked = classes().that().haveSimpleNameEndingWith("Order")
                            .should().notBeAnnotatedWith(DefaultMarker.class);
                }
            """.trimIndent(),
        )

        assertSingleClassWarning(
            "@DefaultMarker class Order {}",
            "Order",
            ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "DefaultMarker"),
            expectedText = "@DefaultMarker",
        )
        assertNoClassWarning("class PlainOrder {}")
    }

    fun testClassConventionRequiresEveryLeafFamilySetting() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Mapper.java",
            "package com.example; public @interface Mapper {}",
        )
        addArchitectureRulesFixture("classConventionMapper")
        configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")
        val state = service<ArchUnitLensSettings>().state
        val originalNaming = state.classNamingRulesEnabled
        val originalAnnotations = state.annotationRulesEnabled
        val originalInterfaces = state.interfaceRulesEnabled
        try {
            state.classNamingRulesEnabled = true
            state.annotationRulesEnabled = true
            state.interfaceRulesEnabled = true
            assertEquals(3, warningDescriptions().size)
            listOf<(Boolean) -> Unit>(
                { state.classNamingRulesEnabled = it },
                { state.annotationRulesEnabled = it },
                { state.interfaceRulesEnabled = it },
            ).forEach { setEnabled ->
                setEnabled(false)
                configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")
                assertTrue(warningDescriptions().isEmpty())
                setEnabled(true)
                configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")
            }
        } finally {
            state.classNamingRulesEnabled = originalNaming
            state.annotationRulesEnabled = originalAnnotations
            state.interfaceRulesEnabled = originalInterfaces
        }
    }

    fun testEveryClassConditionReportsOnlyViolatingDeclarationRange() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Required.java",
            "package com.example; public @interface Required {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Forbidden.java",
            "package com.example; public @interface Forbidden {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Base.java",
            "package com.example; public class Base {}",
        )
        addArchitectureRulesFixture("classConventionConditionMatrix")

        assertSingleClassWarning(
            """
                package com.example.case1;
                @com.example.Required class GoodCase1 {}
                class BadCase1 {}
            """.trimIndent(),
            "BadCase1",
            ArchUnitLensBundle.message("inspection.problem.class.missingAnnotation", "com.example.Required"),
        )
        assertSingleClassWarning(
            """
                package com.example.case2;
                class GoodCase2 {}
                @com.example.Forbidden class BadCase2 {}
            """.trimIndent(),
            "BadCase2",
            ArchUnitLensBundle.message("inspection.problem.class.forbiddenAnnotation", "com.example.Forbidden"),
            expectedText = "@com.example.Forbidden",
        )
        assertNoClassWarning("package com.example.case3.required; class GoodCase3 {}")
        assertSingleClassWarning(
            "package com.example.case3; class BadCase3 {}",
            "BadCase3",
            ArchUnitLensBundle.message("inspection.problem.class.outsidePackages", "..required.."),
        )
        assertNoClassWarning("package com.example.case4.api; class GoodCase4 {}")
        assertSingleClassWarning(
            "package com.example.case4; class BadCase4 {}",
            "BadCase4",
            ArchUnitLensBundle.message("inspection.problem.class.outsidePackages", "..required.., ..api.."),
        )
        assertSingleClassWarning(
            "package com.example.case5; class GoodService {} class BadCase5 {}",
            "BadCase5",
            ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Service"),
        )
        assertSingleClassWarning(
            "package com.example.case6; class GoodCase6 {} class BadCase6Impl {}",
            "BadCase6Impl",
            ArchUnitLensBundle.message("inspection.problem.class.forbiddenSuffix", "Impl"),
        )
        assertSingleClassWarning(
            "package com.example.case7; interface GoodCase7 {} class BadCase7 {}",
            "BadCase7",
            ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface"),
        )
        assertSingleClassWarning(
            "package com.example.case8; class GoodCase8 {} interface BadCase8 {}",
            "BadCase8",
            ArchUnitLensBundle.message("inspection.problem.class.mustNotBeInterface"),
        )
        assertSingleClassWarning(
            "package com.example.case9; enum GoodCase9 { VALUE } class BadCase9 {}",
            "BadCase9",
            ArchUnitLensBundle.message("inspection.problem.class.mustBeEnum"),
        )
        assertSingleClassWarning(
            "package com.example.case10; class GoodCase10 {} enum BadCase10 { VALUE }",
            "BadCase10",
            ArchUnitLensBundle.message("inspection.problem.class.mustNotBeEnum"),
        )
        assertSingleClassWarning(
            """
                package com.example.case11;
                class GoodCase11 extends com.example.Base {}
                class BadCase11 {}
            """.trimIndent(),
            "BadCase11",
            ArchUnitLensBundle.message("inspection.problem.class.assignableTo", "com.example.Base"),
        )
    }

    fun testSpringMapStructAndMyBatisClassConventions() {
        addArchitectureRulesFixture("classConventionExamples")

        configureJavaFixture("BrokenEndpoint.java", "javaSources/classConventions/BrokenEndpoint.java")
        val springWarnings = warningDescriptions()
        assertEquals(2, springWarnings.size)
        assertTrue(springWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Controller")) })
        assertTrue(
            springWarnings.any {
                it.contains(
                    ArchUnitLensBundle.message(
                        "inspection.problem.class.missingAnnotation",
                        "org.springframework.stereotype.Controller",
                    ),
                )
            },
        )

        configureJavaFixture("OrderConverter.java", "javaSources/classConventions/OrderConverter.java")
        val mapStructWarnings = warningDescriptions()
        assertEquals(2, mapStructWarnings.size)
        assertTrue(mapStructWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")) })
        assertTrue(
            mapStructWarnings.any {
                it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingAnnotation", "org.mapstruct.Mapper"))
            },
        )

        configureJavaFixture("BrokenRepository.java", "javaSources/classConventions/BrokenRepository.java")
        val myBatisWarnings = warningDescriptions()
        assertEquals(3, myBatisWarnings.size)
        assertTrue(myBatisWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeInterface")) })
        assertTrue(myBatisWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingSuffix", "Mapper")) })
        assertTrue(
            myBatisWarnings.any {
                it.contains(
                    ArchUnitLensBundle.message(
                        "inspection.problem.class.missingAnnotation",
                        "org.apache.ibatis.annotations.Mapper",
                    ),
                )
            },
        )
    }

    fun testClassConventionPreservesAnalyzeScopeAndBecause() {
        addArchitectureRulesFixture("classConventionScopeBecause")

        configureJavaFixture("OrderServiceImpl.java", "javaSources/classConventions/OrderServiceImpl.java")
        val warning = warningDescriptions().single()
        assertTrue(warning.contains(ArchUnitLensBundle.message("inspection.problem.class.forbiddenSuffix", "Impl")))
        assertTrue(warning.contains(ArchUnitLensBundle.message("inspection.problem.reason", "Implementations stay behind ports.")))

        myFixture.configureByText(
            "OutsideServiceImpl.java",
            "package com.example.outside; class OutsideServiceImpl {}",
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testUnsupportedClassConditionSiblingProducesNoWarning() {
        addArchitectureRulesFixture("classConventionUnsupportedSibling")
        configureJavaFixture("BrokenAdapter.java", "javaSources/classConventions/BrokenAdapter.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testUnresolvedAssignableClassConditionProducesNoWarning() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule unresolved = classes().that().areNotEnums()
                            .should().beAssignableTo("com.example.Missing");
                }
            """.trimIndent(),
        )
        myFixture.configureByText("Candidate.java", "package com.example; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testUnresolvedClassLiteralsInExactHandlersProduceNoWarning() {
        myFixture.addFileToProject(
            "src/test/java/com/example/Custom.java",
            """
                package com.example;

                @com.example.missing.Proxy
                public @interface Custom {}
            """.trimIndent(),
        )
        addArchitectureRulesFixture("exactUnresolvedClassLiterals")
        myFixture.configureByText(
            "BrokenMapper.java",
            """
                package com.example.domain;

                @com.example.missing.Required
                @com.example.missing.Forbidden
                class BrokenMapper {}

                @com.example.Custom
                interface BrokenPort {
                    @com.example.Custom
                    void call();
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions(ExpectedErrors("classes with unresolved annotations get no warning", "com.example.missing.Required", "com.example.missing.Forbidden")).isEmpty())
    }

    fun testClassConventionPredicateExclusionProducesNoWarning() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule service_enums = classes().that()
                            .resideInAPackage("..service..")
                            .should().beEnums();
                }
            """.trimIndent(),
        )
        myFixture.configureByText("Outside.java", "package com.example.web; class Outside {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testDynamicClassPredicateArgumentProducesNoWarning() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    static String dynamicPackage = "..service..";
                    @ArchTest static final ArchRule dynamic_predicate = classes().that()
                            .resideInAnyPackage("..api..", dynamicPackage)
                            .should().beEnums();
                }
            """.trimIndent(),
        )
        myFixture.configureByText("Candidate.java", "package com.example.api; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testInvalidClassPackageIdentifiersProduceNoWarning() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule invalid_middle_predicate = classes().that()
                            .resideInAPackage("com...service").should().beEnums();
                    @ArchTest static final ArchRule invalid_star_condition = classes().that().areNotEnums()
                            .should().resideInAPackage("com.**.service");
                    @ArchTest static final ArchRule invalid_middle_condition = classes().that().areNotEnums()
                            .should().resideInAPackage("com.(..).service");
                    @ArchTest static final ArchRule invalid_any_condition = classes().that().areNotEnums()
                            .should().resideInAnyPackage("com.[service]", "..allowed..");
                    @ArchTest static final ArchRule valid_wildcard_control = classes().that()
                            .resideInAPackage("com.*").should().beEnums();
                }
            """.trimIndent(),
        )

        myFixture.configureByText("Candidate.java", "package com.service; class Candidate {}")
        val candidateWarnings = warningDescriptions()
        assertEquals(candidateWarnings.toString(), 1, candidateWarnings.size)
        assertTrue(candidateWarnings.single().startsWith(problemMessage("valid_wildcard_control")))
        myFixture.configureByText("Outside.java", "package com.other; class Outside {}")
        val outsideWarnings = warningDescriptions()
        assertEquals(outsideWarnings.toString(), 1, outsideWarnings.size)
        assertTrue(outsideWarnings.single().startsWith(problemMessage("valid_wildcard_control")))
    }

    fun testMalformedClassPredicateGrammarProducesNoWarning() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule consecutive = classes().that()
                            .resideInAPackage("..service..").haveSimpleNameNotEndingWith("Never")
                            .should().beEnums();
                    @ArchTest static final ArchRule dangling_that = classes().that().should().beEnums();
                    @ArchTest static final ArchRule dangling_and = classes().that()
                            .resideInAPackage("..service..").and().should().beEnums();
                    @ArchTest static final ArchRule dangling_or = classes().that()
                            .resideInAPackage("..service..").or().should().beEnums();
                }
            """.trimIndent(),
        )
        myFixture.configureByText("Candidate.java", "package com.example.service; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testSelectorlessClassPredicateProducesNoWarning() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule selectorless = classes()
                            .areNotEnums().should().beEnums();
                }
            """.trimIndent(),
        )
        myFixture.configureByText("Candidate.java", "package com.example; class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testExactCodeAccessRulesHighlightMemberNamesWithExactMessages() {
        addCodeAccessJdkStubs()
        addArchitectureRulesFixture("exactCodeAccess")
        myFixture.configureByText(
            "LegacyPrinter.java",
            """
                package com.example;

                class LegacyPrinter {
                    void print(java.lang.Throwable failure) {
                        java.lang.System.out.println("failed");
                        java.lang.System.err.println("failed");
                        failure.printStackTrace();
                    }
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("out", "err", "printStackTrace"), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
        assertEquals(
            listOf(
                problemMessage("no_system_streams") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.fieldAccess", "java.lang.System.out"),
                problemMessage("no_system_streams") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.fieldAccess", "java.lang.System.err"),
                problemMessage("no_print_stack_trace") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.methodCall", "java.lang.Throwable.printStackTrace()"),
            ),
            warnings.map { withoutRequirements(it.description) },
        )
    }

    fun testExactCodeAccessUsesResolvedOwnerSignatureAndStaticImportUse() {
        addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Override")
        addArchitectureRulesFixture("exactCodeAccess")
        myFixture.addFileToProject(
            "com/example/Other.java",
            "package com.example; class Other { static java.io.PrintStream out; }",
        )
        myFixture.configureByText(
            "ResolvedAccesses.java",
            """
                package com.example;

                import static java.lang.System.out;

                class ResolvedAccesses {
                    void inspect(java.lang.Throwable exact, java.lang.Exception inherited, CustomFailure overridden) {
                        out.println("exact static import use");
                        Other.out.println("different owner");
                        exact.printStackTrace();
                        inherited.printStackTrace();
                        overridden.printStackTrace();
                        overridden.printStackTrace("overload");
                    }
                }

                class CustomFailure extends java.lang.Exception {
                    @Override public void printStackTrace() {}
                    void printStackTrace(java.lang.String message) {}
                }
            """.trimIndent(),
        )

        val otherOut = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiReferenceExpression::class.java)
            .single { it.text == "Other.out" }
            .resolve() as? PsiField
        assertEquals("com.example.Other", otherOut?.containingClass?.qualifiedName)

        val resolvedTargets = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)
            .filter { it.methodExpression.referenceName == "printStackTrace" }
            .map(ExactCodeAccessEvaluator::resolveMethodCall)
        assertEquals(
            listOf(
                "java.lang.Throwable.printStackTrace/[]",
                "java.lang.Exception.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[java.lang.String]",
            ),
            resolvedTargets.map { target ->
                "${target?.ownerQualifiedName}.${target?.methodName}/${target?.parameterTypeQualifiedNames}"
            },
        )
        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 2, warnings.size)
        assertEquals(listOf("out", "printStackTrace"), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
    }

    fun testExactFieldAccessSkipsInlinedPrimitiveAndStringReads() {
        addConstantFieldAccessFixture()
        configureJavaFixture("ConstantReads.java", "$CONSTANT_FIELD_ACCESS_SCENARIO/ConstantReads.java")

        val constantNames = setOf("BOOLEAN", "BYTE", "SHORT", "CHAR", "INT", "LONG", "FLOAT", "DOUBLE", "TEXT", "EXPRESSION", "INSTANCE")
        val references = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiReferenceExpression::class.java)
            .filter { it.referenceName in constantNames }
        assertEquals(16, references.size)
        assertTrue(references.all { it.resolve() is PsiField })
        assertEquals(
            List(16) { null },
            references.map(ExactCodeAccessEvaluator::resolveFieldAccess),
        )
        assertTrue(warningHighlights().isEmpty())
    }

    fun testExactFieldAccessPreservesNonconstantReads() {
        addConstantFieldAccessFixture()
        configureJavaFixture("RealReads.java", "$CONSTANT_FIELD_ACCESS_SCENARIO/RealReads.java")

        val warnings = warningHighlights()
        assertEquals(
            listOf("RUNTIME", "RUNTIME_TEXT", "OBJECT", "MUTABLE", "INITIALIZED", "instanceInitialized", "RUNTIME", "MUTABLE"),
            warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
    }

    fun testExactFieldAccessPreservesSimpleCompoundAndIncrementWrites() {
        addConstantFieldAccessFixture()
        configureJavaFixture("FieldWrites.java", "$CONSTANT_FIELD_ACCESS_SCENARIO/FieldWrites.java")

        assertEquals(
            listOf("MUTABLE", "MUTABLE", "MUTABLE"),
            warningHighlights().map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
    }

    fun testExactFieldAccessPreservesBlankFinalInitializationWrites() {
        val constants = addConstantFieldAccessFixture()
        myFixture.configureFromExistingVirtualFile(constants.virtualFile)

        assertEquals(
            listOf("INITIALIZED", "instanceInitialized"),
            warningHighlights().map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
    }

    fun testExactCodeAccessErasesGenericReceiverTypeParameters() {
        addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Override")
        myFixture.addFileToProject(
            "java/lang/Object.java",
            "package java.lang; public class Object { public String toString() { return \"\"; } }",
        )
        addArchitectureRulesFixture("exactCodeAccess")
        myFixture.configureByText(
            "GenericAccesses.java",
            """
                package com.example;

                class GenericAccesses<
                        T extends java.lang.Throwable,
                        E extends java.lang.Exception,
                        C extends CustomFailure,
                        U> {
                    void inspect(T exactBound, E differentBound, C overriddenBound, U unbounded) {
                        exactBound.printStackTrace();
                        differentBound.printStackTrace();
                        overriddenBound.printStackTrace();
                        overriddenBound.printStackTrace("overload");
                        unbounded.toString();
                    }
                }

                class CustomFailure extends java.lang.Exception {
                    @Override public void printStackTrace() {}
                    void printStackTrace(java.lang.String message) {}
                }
            """.trimIndent(),
        )

        val resolvedTargets = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)
            .map(ExactCodeAccessEvaluator::resolveMethodCall)
        assertEquals(
            listOf(
                "java.lang.Throwable.printStackTrace/[]",
                "java.lang.Exception.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[]",
                "com.example.CustomFailure.printStackTrace/[java.lang.String]",
                "java.lang.Object.toString/[]",
            ),
            resolvedTargets.map { target ->
                "${target?.ownerQualifiedName}.${target?.methodName}/${target?.parameterTypeQualifiedNames}"
            },
        )
        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 1, warnings.size)
        assertEquals("printStackTrace", myFixture.file.text.substring(warnings.single().startOffset, warnings.single().endOffset))
    }

    fun testSignatureAwareLoggerRulesMatchOnlyExactOrderedOverloads() {
        addSignatureCodeAccessStubs()
        myFixture.addJdkStubs("java.lang.Override")
        addArchitectureRulesFixture("signatureCodeAccess")
        myFixture.configureByText(
            "LoggerCalls.java",
            """
                package com.example;

                class LoggerCalls {
                    void inspect(
                            org.slf4j.Logger logger,
                            LoggerImplementation implementation,
                            java.lang.String message,
                            java.lang.Throwable failure,
                            java.lang.Object argument) {
                        logger.error(message, failure);
                        logger.warn(message, failure);
                        logger.info(message, failure);
                        logger.error(message, argument);
                        logger.error(message, argument, argument);
                        logger.error(failure, message);
                        implementation.error(message, failure);
                        missing.error(message, failure);
                    }
                }

                abstract class LoggerImplementation implements org.slf4j.Logger {
                    @Override public void error(java.lang.String message, java.lang.Throwable failure) {}
                    @Override public void warn(java.lang.String message, java.lang.Throwable failure) {}
                    @Override public void info(java.lang.String message, java.lang.Throwable failure) {}
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights(ExpectedErrors("a call on an unresolved receiver gets no warning", "missing"))
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("error", "warn", "info"), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
        assertEquals(
            listOf("error", "warn", "info").map { methodName ->
                problemMessageOf("SignatureCodeAccessRules", "no_logger_failures") + "\n" +
                    ArchUnitLensBundle.message(
                        "inspection.problem.methodCall",
                        "org.slf4j.Logger.$methodName(java.lang.String, java.lang.Throwable)",
                    )
            },
            warnings.map { withoutRequirements(it.description) },
        )
    }

    fun testSignatureAwareMethodRulesUseErasedVarargDeclarationArrays() {
        addSignatureCodeAccessStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule no_vararg_logging = noClasses().should()
                            .callMethod(org.slf4j.Logger.class, "error", java.lang.String.class, java.lang.Object[].class);
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "VarargLoggerCalls.java",
            """
                package com.example;
                class VarargLoggerCalls {
                    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Object argument) {
                        logger.error(text, argument, argument);
                        logger.error(text, argument);
                    }
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 1, warnings.size)
        assertEquals("error", myFixture.file.text.substring(warnings.single().startOffset, warnings.single().endOffset))
        assertTrue(violationLine(warnings.single().description).orEmpty().contains("java.lang.String, java.lang.Object[]"))
    }

    fun testSignatureAwareConstructorRulesMatchOnlyExactSymbolicTargets() {
        addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccess")
        myFixture.addFileToProject(
            "src/test/java/com/other/PageImpl.java",
            "package com.other; public class PageImpl<T> { public PageImpl(java.util.List<T> values) {} }",
        )
        myFixture.addFileToProject(
            "com/example/CustomPageImpl.java",
            "package com.example; public class CustomPageImpl<T> extends org.springframework.data.domain.PageImpl<T> { " +
                "public CustomPageImpl(java.util.List<T> items) { super(items); } }",
        )
        myFixture.configureByText(
            "PageCalls.java",
            """
                package com.example;

                class PageCalls {
                    void inspect(
                            java.util.List<java.lang.String> items,
                            org.springframework.data.domain.Pageable pageable) {
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items);
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items, pageable, 1L);
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items, pageable);
                        new CustomPageImpl<java.lang.String>(items);
                        PageFactory.create(items);
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items) {};
                        new com.other.PageImpl<java.lang.String>(items);
                        new missing.PageImpl<java.lang.String>(items);
                    }
                }

                class PageFactory {
                    static <T> org.springframework.data.domain.PageImpl<T> create(java.util.List<T> items) {
                        return null;
                    }
                }
            """.trimIndent(),
        )

        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("com.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "no_page_impl_constructors" }
        assertEquals(2, liveRule.condition.testCodeAccessLeaves().size)
        val allHighlights = myFixture.checkedHighlighting(ExpectedErrors("a constructor call of an unresolved class gets no warning", "missing"))
        val warnings = allHighlights.archUnitLensWarnings()
        assertEquals(allHighlights.map { "${it.startOffset}-${it.endOffset}:${it.description}" }.toString(), 3, warnings.size)
        // The anonymous class calls PageImpl(List) from its constructor, reported on its base type reference (#139).
        assertEquals(
            listOf("PageImpl", "PageImpl", "org.springframework.data.domain.PageImpl<java.lang.String>"),
            warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
        assertEquals(
            listOf(
                "java.util.List",
                "java.util.List, org.springframework.data.domain.Pageable, long",
                "java.util.List",
            ).map { parameters ->
                problemMessageOf("SignatureCodeAccessRules", "no_page_impl_constructors") + "\n" +
                    ArchUnitLensBundle.message("inspection.problem.constructorCall", "org.springframework.data.domain.PageImpl($parameters)")
            },
            warnings.map { withoutRequirements(it.description) },
        )
    }

    fun testSignatureAwareCodeAccessPreservesLeftAssociativeSameClassBooleanSemantics() {
        addSignatureCodeAccessStubs()
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule mixed_accesses = noClasses().should()
                            .callMethod(org.slf4j.Logger.class, "error", java.lang.String.class, java.lang.Throwable.class)
                            .andShould().callConstructor(org.springframework.data.domain.PageImpl.class, java.util.List.class)
                            .orShould().callMethod(org.slf4j.Logger.class, "info", java.lang.String.class, java.lang.Throwable.class);
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "BooleanCalls.java",
            """
                package com.example;

                class ErrorOnly {
                    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure) {
                        logger.error(text, failure);
                    }
                }

                class Both {
                    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure,
                            java.util.List<java.lang.String> items) {
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items);
                        logger.error(text, failure);
                    }
                }

                class InfoOnly {
                    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure) {
                        logger.info(text, failure);
                    }
                }

                class SplitOuter {
                    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure) {
                        logger.error(text, failure);
                    }
                    class Inner {
                        void run(java.util.List<java.lang.String> items) {
                            new org.springframework.data.domain.PageImpl<java.lang.String>(items);
                        }
                    }
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("PageImpl", "error", "info"), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
    }

    fun testSignatureAwareCodeAccessUsesSymbolicOwnersForUnqualifiedInheritedStaticImportAndEnclosingCalls() {
        addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "com/example/TraceSupport.java",
            "package com.example; class TraceSupport { static void staticTrace() {} }",
        )
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule exact_owners = noClasses().should()
                            .callMethod(java.lang.Throwable.class, "printStackTrace")
                            .orShould().callMethod(com.example.TraceSupport.class, "staticTrace")
                            .orShould().callMethod(java.lang.System.class, "lineSeparator");
                    @ArchTest static final ArchRule enclosing_owner = noClasses().should()
                            .callMethod(com.example.StaticOwnerCalls.class, "staticTrace");
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "OwnerCalls.java",
            """
                package com.example;
                import static java.lang.System.lineSeparator;
                class OwnerCalls extends java.lang.Throwable {
                    void run(java.lang.Throwable parent, java.lang.Exception other) {
                        printStackTrace();
                        this.printStackTrace();
                        super.printStackTrace();
                        parent.printStackTrace();
                        other.printStackTrace();
                        lineSeparator();
                        java.lang.System.lineSeparator();
                    }
                    class Inner {
                        void run() { printStackTrace(); }
                    }
                }
                class StaticOwnerCalls extends TraceSupport {
                    void run() {
                        staticTrace();
                        StaticOwnerCalls.staticTrace();
                        TraceSupport.staticTrace();
                    }
                    class Inner {
                        void run() { staticTrace(); }
                    }
                }
            """.trimIndent(),
        )

        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("com.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "exact_owners" }
        assertEquals(3, liveRule.condition.testCodeAccessLeaves().size)
        val allHighlights = myFixture.checkedHighlighting()
        val warnings = allHighlights.archUnitLensWarnings()
            .sortedWith(compareBy({ it.startOffset }, { it.description }))
        assertEquals(allHighlights.map { "${it.startOffset}-${it.endOffset}:${it.description}" }.toString(), 8, warnings.size)
        val document = myFixture.editor.document
        assertEquals(
            listOf(
                "super.printStackTrace();" to "exact_owners",
                "parent.printStackTrace();" to "exact_owners",
                "lineSeparator();" to "exact_owners",
                "java.lang.System.lineSeparator();" to "exact_owners",
                "staticTrace();" to "enclosing_owner",
                "StaticOwnerCalls.staticTrace();" to "enclosing_owner",
                "TraceSupport.staticTrace();" to "exact_owners",
                "void run() { staticTrace(); }" to "exact_owners",
            ),
            warnings.map { warning ->
                val line = document.getLineNumber(warning.startOffset)
                document.text.substring(document.getLineStartOffset(line), document.getLineEndOffset(line)).trim() to
                    violatedRuleNames(warning.description).orEmpty().joinToString()
            },
        )
    }

    fun testSignatureAwareConstructorRulesIncludeExplicitThisAndSuperCalls() {
        addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/ChildRecord.java",
            """
                package org.example;
                public class ChildRecord extends java.lang.Exception {
                    public ChildRecord() { this(""); }
                    public ChildRecord(java.lang.String value) { super(value); }
                }
            """.trimIndent(),
        )
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule exact_constructor_delegation = noClasses().should()
                            .callConstructor(org.example.ChildRecord.class, java.lang.String.class)
                            .orShould().callConstructor(java.lang.Exception.class, java.lang.String.class);
                }
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)
        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("org.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "exact_constructor_delegation" }
        assertEquals(2, liveRule.condition.testCodeAccessLeaves().size)
        val allHighlights = myFixture.checkedHighlighting()
        val warnings = allHighlights.archUnitLensWarnings()
        assertEquals(allHighlights.map { "${it.startOffset}-${it.endOffset}:${it.description}" }.toString(), 2, warnings.size)
        assertEquals(listOf("this", "super"), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
    }

    fun testSignatureAwareConstructorRulesIncludeImplicitDefaultConstructors() {
        addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/ImplicitParent.java",
            """
                package org.example;
                public class ImplicitParent {}
                class ImplicitChild extends ImplicitParent {
                    ImplicitChild() { super(); }
                    void create() { new ImplicitParent(); }
                }
            """.trimIndent(),
        )
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule implicit_default_constructor = noClasses().should()
                            .callConstructor(org.example.ImplicitParent.class);
                }
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 2, warnings.size)
        assertEquals(listOf("super", "ImplicitParent"), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
    }

    fun testInnerConstructorRulesUseJvmEnclosingInstanceParameters() {
        addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/Outer.java",
            testData("codeAccess/innerConstructors/Outer.java"),
        )
        addArchitectureRulesFixture("innerConstructorSignatures")
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)

        val liveRules = project.service<ArchRuleProjectService>().rulesForPackage("org.example")
            .mapNotNull { it.asCodeAccessRule }
        assertEquals(setOf("source_signatures", "jvm_signatures"), liveRules.map { it.ruleName }.toSet())
        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 16, warnings.size)
        assertTrue(warnings.all { violatedRuleNames(it.description) == listOf("jvm_signatures") })
        assertEquals(3, warnings.count { myFixture.file.text.substring(it.startOffset, it.endOffset) == "this" })
        assertEquals(2, warnings.count { myFixture.file.text.substring(it.startOffset, it.endOffset) == "super" })
        // The requirement line names every constructor of the rule, so the called one is read from the violation.
        val calls = warnings.map { violationLine(it.description).orEmpty() }
        val innerCalls = calls.filter { it.contains("Outer\$ExplicitInner") }
        assertEquals(8, innerCalls.size)
        assertEquals(3, innerCalls.count { it.endsWith("(org.example.Outer)'") })
        assertEquals(5, innerCalls.count { it.endsWith("(org.example.Outer, java.lang.String)'") })
        assertFalse(innerCalls.any { it.contains("org.example.OuterChild") })
    }

    fun testInnerConstructorRulesFailClosedWithoutValidEnclosingInstances() {
        addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "org/example/Outer.java",
            testData("codeAccess/innerConstructors/Outer.java"),
        )
        addArchitectureRulesFixture("invalidInnerConstructorEnclosingInstances")
        val calls = myFixture.addFileToProject("org/example/InvalidCalls.java", testData("codeAccess/innerConstructors/InvalidCalls.java"))
        myFixture.configureFromExistingVirtualFile(calls.virtualFile)

        val invalidCalls = ExpectedErrors(
            "constructor calls of an inner class without a valid enclosing instance",
            "InvalidCalls extends Outer.ExplicitInner",
            "wrong.super(\"\")",
            "new Outer.ImplicitInner()",
            "new Outer.ExplicitInner()",
            "wrong.new ImplicitInner()",
            "wrong.new ExplicitInner()",
            "new Outer.ImplicitInner(;",
        )
        assertEmpty(warningDescriptions(invalidCalls))
    }

    fun testInnerConstructorRulesFailClosedForCompiledSignatures() {
        addSignatureCodeAccessStubs()
        val targets = myFixture.addFileToProject(
            "src/test/java/org/example/Outer.java",
            testData("codeAccess/innerConstructors/Outer.java"),
        )
        myFixture.configureFromExistingVirtualFile(targets.virtualFile)
        val expression = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiNewExpression::class.java)
            .first { it.classReference?.referenceName == "ExplicitInner" }
        val constructor = expression.resolveConstructor() ?: error("Expected explicit source constructor")
        val sourceClass = constructor.containingClass ?: error("Expected constructor owner")
        val compiledClass = object : PsiClass by sourceClass, PsiCompiledElement {
            override fun getMirror(): PsiElement = sourceClass
        }
        val compiledConstructor = object : PsiMethod by constructor {
            override fun getContainingClass(): PsiClass = compiledClass
        }
        val compiledConstruction = object : PsiNewExpression by expression {
            override fun resolveConstructor(): PsiMethod = compiledConstructor
        }
        assertNull(ExactCodeAccessEvaluator.resolveNewExpression(compiledConstruction))

        val delegation = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiMethodCallExpression::class.java)
            .first { it.methodExpression.referenceName == "this" }
        val sourceDelegation = delegation.resolveMethod() ?: error("Expected explicit delegation constructor")
        val compiledDelegation = object : PsiMethod by sourceDelegation {
            override fun getContainingClass(): PsiClass = compiledClass
        }
        val compiledCall = object : PsiMethodCallExpression by delegation {
            override fun resolveMethod(): PsiMethod = compiledDelegation
        }
        assertNull(ExactCodeAccessEvaluator.resolveExplicitConstructorCall(compiledCall))
    }

    fun testImplicitDefaultSuperFallbackRequiresInnerSuperclassEnclosingInstance() {
        addSignatureCodeAccessStubs()
        val constructorTargets = myFixture.addFileToProject(
            "src/test/java/org/example/Outer.java",
            testData("codeAccess/innerConstructors/ImplicitSuperOuter.java"),
        )
        addArchitectureRulesFixture("implicitInnerSuperclassConstructor")
        myFixture.configureFromExistingVirtualFile(constructorTargets.virtualFile)

        val warnings = warningHighlights(ExpectedErrors("an inner superclass without a valid enclosing instance", "ExternalChild extends Outer.InnerParent", "wrong.super()"))
        assertEquals(warnings.mapNotNull { it.description }.toString(), 3, warnings.size)
        assertEquals(listOf("super", "super", "super"), warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
        assertTrue(warnings.all { it.description.orEmpty().contains("inner_default_constructor") })
        assertTrue(warnings.all { violationLine(it.description).orEmpty().contains("org.example.Outer") })
    }

    fun testImplicitDefaultConstructorFallbackFailsClosedForInvalidCalls() {
        addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "src/test/java/org/example/ImplicitTarget.java",
            "package org.example; public class ImplicitTarget {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/AbstractImplicit.java",
            "package org.example; public abstract class AbstractImplicit {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/ExplicitTarget.java",
            "package org.example; public class ExplicitTarget { public ExplicitTarget(java.lang.String value) {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/PackageTarget.java",
            "package org.example; class PackageTarget {}",
        )
        addArchitectureRules(
            """
                package org.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule implicit_default_constructors = noClasses().should()
                            .callConstructor(org.example.ImplicitTarget.class)
                            .orShould().callConstructor(org.example.AbstractImplicit.class)
                            .orShould().callConstructor(org.example.ExplicitTarget.class)
                            .orShould().callConstructor(org.example.PackageTarget.class);
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "InvalidImplicitCalls.java",
            """
                package com.example;
                class InvalidImplicitCalls extends org.example.ImplicitTarget {
                    InvalidImplicitCalls() { super("argument"); }
                    void run() {
                        new org.example.ImplicitTarget("argument");
                        new org.example.AbstractImplicit();
                        new org.example.ExplicitTarget();
                        new org.example.PackageTarget();
                        new missing.ImplicitTarget();
                    }
                }
            """.trimIndent(),
        )

        val liveRule = project.service<ArchRuleProjectService>()
            .rulesForPackage("com.example")
            .mapNotNull { it.asCodeAccessRule }
            .single { it.ruleName == "implicit_default_constructors" }
        assertEquals(4, liveRule.condition.testCodeAccessLeaves().size)
        val invalidCalls = ExpectedErrors(
            "constructor calls that do not compile get no warning",
            "super(\"argument\")",
            "new org.example.ImplicitTarget(\"argument\")",
            "new org.example.AbstractImplicit()",
            "new org.example.ExplicitTarget()",
            "new org.example.PackageTarget()",
            "missing",
        )
        assertTrue(warningHighlights(invalidCalls).isEmpty())

        myFixture.configureByText(
            "ImplicitCall.java",
            "package com.example; class ImplicitCall { void run() { new org.example.ImplicitTarget(); } }",
        )
        assertEquals(1, warningHighlights().size)
    }

    fun testImplicitDefaultConstructorCallsWarnOnlyWhereTheyCompile() {
        addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "src/test/java/org/example/ImplicitTarget.java",
            "package org.example; public class ImplicitTarget {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/AbstractImplicit.java",
            "package org.example; public abstract class AbstractImplicit {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/PackageTarget.java",
            "package org.example; class PackageTarget {}",
        )
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule implicit_default_constructors = noClasses().should()
                            .callConstructor(org.example.ImplicitTarget.class)
                            .orShould().callConstructor(org.example.AbstractImplicit.class)
                            .orShould().callConstructor(org.example.PackageTarget.class);
                }
            """.trimIndent(),
        )
        val otherPackage = myFixture.addFileToProject(
            "src/test/java/com/example/OtherPackageCalls.java",
            """
                package com.example;
                import org.example.AbstractImplicit;
                import org.example.ImplicitTarget;
                class OtherPackageCalls {
                    static class InvalidSuper extends ImplicitTarget { InvalidSuper() { super(1); } }
                    static class ValidSuper extends ImplicitTarget { ValidSuper() { super(); } }
                    void run() {
                        new ImplicitTarget(1);
                        new ImplicitTarget();
                        new AbstractImplicit();
                        new org.example.PackageTarget();
                    }
                }
            """.trimIndent(),
        )
        val samePackage = myFixture.addFileToProject(
            "src/test/java/org/example/SamePackageCalls.java",
            """
                package org.example;
                class SamePackageCalls {
                    static class ValidAbstractSuper extends org.example.AbstractImplicit { ValidAbstractSuper() { super(); } }
                    void run() {
                        new org.example.PackageTarget();
                    }
                }
            """.trimIndent(),
        )

        fun warnedLines(file: PsiFile, expected: ExpectedErrors? = null): List<String> {
            myFixture.configureFromExistingVirtualFile(file.virtualFile)
            val document = myFixture.editor.document
            return warningHighlights(expected).sortedBy { it.startOffset }.map { warning ->
                val line = document.getLineNumber(warning.startOffset)
                document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line))).trim()
            }
        }

        assertEquals(
            listOf(
                "static class ValidSuper extends ImplicitTarget { ValidSuper() { super(); } }",
                "new ImplicitTarget();",
            ),
            warnedLines(
                otherPackage,
                ExpectedErrors(
                    "constructor calls that do not compile get no warning",
                    "super(1)",
                    "new ImplicitTarget(1)",
                    "new AbstractImplicit()",
                    "new org.example.PackageTarget()",
                ),
            ),
        )
        assertEquals(
            listOf(
                "static class ValidAbstractSuper extends org.example.AbstractImplicit { ValidAbstractSuper() { super(); } }",
                "new org.example.PackageTarget();",
            ),
            warnedLines(samePackage),
        )
    }

    /**
     * Issue #299: a call or field access that does not compile is not recorded, whatever the platform resolves it to,
     * so a code-access rule gives no warning that ArchUnit cannot report. Each invalid form has a valid control.
     */
    fun testCodeAccessesWarnOnlyWhereTheyCompile() {
        addCodeAccessTargetsThatDoNotAllCompile()
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule declared_constructors = noClasses().should()
                            .callConstructor(org.example.Target.class, java.lang.String.class)
                            .orShould().callConstructor(org.example.HiddenTarget.class, java.lang.String.class)
                            .orShould().callConstructor(org.example.AbstractTarget.class)
                            .orShould().callConstructor(org.example.Base.class, java.lang.String.class)
                            .orShould().callConstructor(com.example.Chained.class, java.lang.String.class)
                            .orShould().callConstructor(org.example.Guarded.class, java.lang.String.class)
                            .orShould().callConstructor(com.example.Nest.class, java.lang.String.class);
                    @ArchTest static final ArchRule methods = noClasses().should()
                            .callMethod(org.example.Target.class, "call", java.lang.String.class)
                            .orShould().callMethod(org.example.Target.class, "hidden")
                            .orShould().callMethod(org.example.Target.class, "instanceMethod")
                            .orShould().callMethod(com.example.Sub.class, "guardedMethod")
                            .orShould().callMethod(org.example.Visible.class, "shared");
                    @ArchTest static final ArchRule fields = noClasses().should()
                            .accessField(org.example.Target.class, "open")
                            .orShould().accessField(org.example.Target.class, "secret")
                            .orShould().accessField(org.example.Target.class, "instanceField")
                            .orShould().accessField(com.example.Sub.class, "guardedField")
                            .orShould().accessField(org.example.Visible.class, "sharedField");
                }
            """.trimIndent(),
        )
        val calls = myFixture.addFileToProject(
            "src/test/java/com/example/Calls.java",
            """
                package com.example;
                class Calls {
                    static class InvalidSuper extends org.example.Base { InvalidSuper() { super(1); } }
                    static class ValidSuper extends org.example.Base { ValidSuper() { super("x"); } }
                    void constructors() {
                        new org.example.Target();
                        new org.example.Target(1.5);
                        new org.example.Target("x");
                        new org.example.HiddenTarget("x");
                        new org.example.AbstractTarget();
                    }
                    static void methods(org.example.Target target) {
                        org.example.Target.call(1);
                        org.example.Target.hidden();
                        org.example.Target.instanceMethod();
                        org.example.Target.call("x");
                        target.instanceMethod();
                        org.example.Visible.shared();
                    }
                    static void fields(org.example.Target target) {
                        org.example.Target.secret = 1;
                        int instance = org.example.Target.instanceField;
                        org.example.Target.open = 1;
                        int read = target.instanceField;
                        org.example.Visible.sharedField = 1;
                    }
                }
            """.trimIndent(),
        )
        val chained = myFixture.addFileToProject(
            "src/test/java/com/example/Chained.java",
            """
                package com.example;
                class Chained {
                    Chained(java.lang.String value) {}
                    Chained() { this(1); }
                    Chained(boolean flag) { this("x"); }
                }
            """.trimIndent(),
        )
        val samePackage = myFixture.addFileToProject(
            "src/test/java/org/example/SamePackageCalls.java",
            """
                package org.example;
                class SamePackageCalls {
                    void run() {
                        new org.example.HiddenTarget("x");
                    }
                }
            """.trimIndent(),
        )

        // Valid accesses whose access check is not trivial still warn; the rules name these classes, so they exist first.
        val subclass = myFixture.addFileToProject(
            "src/test/java/com/example/Sub.java",
            """
                package com.example;
                class Sub extends org.example.Guarded {
                    Sub() { super("x"); }
                    void run(Sub other) {
                        other.guardedMethod();
                        int value = other.guardedField;
                    }
                }
            """.trimIndent(),
        )
        val nest = myFixture.addFileToProject(
            "src/test/java/com/example/Nest.java",
            """
                package com.example;
                class Nest {
                    private Nest(java.lang.String value) {}
                    static class Mate {
                        Object make() { return new Nest("x"); }
                    }
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                "static class ValidSuper extends org.example.Base { ValidSuper() { super(\"x\"); } }",
                "new org.example.Target(\"x\");",
                "org.example.Target.call(\"x\");",
                "target.instanceMethod();",
                "org.example.Visible.shared();",
                "org.example.Target.open = 1;",
                "int read = target.instanceField;",
                "org.example.Visible.sharedField = 1;",
            ),
            warnedLines(
                calls,
                ExpectedErrors(
                    "accesses that do not compile get no warning",
                    "super(1)",
                    "new org.example.Target()",
                    "new org.example.Target(1.5)",
                    "new org.example.HiddenTarget(\"x\")",
                    "new org.example.AbstractTarget()",
                    "org.example.Target.call(1)",
                    "org.example.Target.hidden()",
                    "org.example.Target.instanceMethod()",
                    "org.example.Target.secret",
                    "org.example.Target.instanceField",
                ),
            ),
        )
        assertEquals(
            listOf("Sub() { super(\"x\"); }", "other.guardedMethod();", "int value = other.guardedField;"),
            warnedLines(subclass),
        )
        assertEquals(listOf("Object make() { return new Nest(\"x\"); }"), warnedLines(nest))
        assertEquals(listOf("Chained(boolean flag) { this(\"x\"); }"), warnedLines(chained, ExpectedErrors("a delegation that does not compile gets no warning", "this(1)")))
        assertEquals(listOf("new org.example.HiddenTarget(\"x\");"), warnedLines(samePackage))
    }

    /** Issue #299: a package dependency ban reads no dependency from a call or field access that does not compile. */
    fun testPackageDependenciesAreReadOnlyFromCodeThatCompiles() {
        addCodeAccessTargetsThatDoNotAllCompile()
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule callers_do_not_use_example = noClasses()
                            .that().resideInAPackage("com.example.callers..")
                            .should().dependOnClassesThat().resideInAPackage("org.example..");
                }
            """.trimIndent(),
        )
        val invalid = myFixture.addFileToProject(
            "src/test/java/com/example/callers/InvalidCalls.java",
            """
                package com.example.callers;
                class InvalidCalls {
                    static class BadSuper extends org.example.Base { BadSuper() { super(1); } }
                    void run() {
                        new org.example.Target();
                        new org.example.HiddenTarget("x");
                        new org.example.AbstractTarget();
                        org.example.Target.call(1);
                        org.example.Target.hidden();
                        org.example.Target.instanceMethod();
                        org.example.Target.secret = 1;
                        int instance = org.example.Target.instanceField;
                    }
                }
            """.trimIndent(),
        )
        val valid = myFixture.addFileToProject(
            "src/test/java/com/example/callers/ValidCalls.java",
            """
                package com.example.callers;
                class ValidCalls {
                    static class GoodSuper extends org.example.Base { GoodSuper() { super("x"); } }
                    void run() {
                        new org.example.Target("x");
                        org.example.Target.call("x");
                        org.example.Target.open = 1;
                    }
                }
            """.trimIndent(),
        )

        // The superclass is a dependency either way; only the valid super(...) adds a constructor call.
        val badSuper = "static class BadSuper extends org.example.Base { BadSuper() { super(1); } }"
        val invalidCalls = ExpectedErrors(
            "calls and accesses that do not compile are no dependency",
            "super(1)",
            "new org.example.Target()",
            "new org.example.HiddenTarget(\"x\")",
            "new org.example.AbstractTarget()",
            "org.example.Target.call(1)",
            "org.example.Target.hidden()",
            "org.example.Target.instanceMethod()",
            "org.example.Target.secret",
            "org.example.Target.instanceField",
        )
        assertEquals(listOf(badSuper), warnedLines(invalid, invalidCalls))
        val goodSuper = "static class GoodSuper extends org.example.Base { GoodSuper() { super(\"x\"); } }"
        assertEquals(
            listOf(goodSuper, goodSuper, "new org.example.Target(\"x\");", "org.example.Target.call(\"x\");", "org.example.Target.open = 1;"),
            warnedLines(valid),
        )
    }

    /** Targets whose members the code-access tests of #299 call both validly and in ways that do not compile. */
    private fun addCodeAccessTargetsThatDoNotAllCompile() {
        addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "src/test/java/org/example/Target.java",
            """
                package org.example;
                public class Target {
                    public static int open;
                    private static int secret;
                    public int instanceField;
                    public Target(java.lang.String value) {}
                    public static void call(java.lang.String value) {}
                    private static void hidden() {}
                    public void instanceMethod() {}
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/HiddenTarget.java",
            "package org.example; public class HiddenTarget { HiddenTarget(java.lang.String value) {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/AbstractTarget.java",
            "package org.example; public abstract class AbstractTarget { public AbstractTarget() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/Base.java",
            "package org.example; public class Base { public Base(java.lang.String value) {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/Guarded.java",
            "package org.example; public class Guarded { protected int guardedField; " +
                "protected Guarded(java.lang.String value) {} protected void guardedMethod() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/Hidden.java",
            "package org.example; class Hidden { public static int sharedField; public static void shared() {} }",
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/Visible.java",
            "package org.example; public class Visible extends org.example.Hidden {}",
        )
    }

    /** The trimmed source line of each warning in [file], in file order. */
    private fun warnedLines(file: PsiFile, expected: ExpectedErrors? = null): List<String> {
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        val document = myFixture.editor.document
        return warningHighlights(expected).sortedBy { it.startOffset }.map { warning ->
            val line = document.getLineNumber(warning.startOffset)
            document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line))).trim()
        }
    }

    fun testOfflineResultsViewerRerunDuringIndexingReportsNothingWithStaleRuleCache() {
        addControllerSuffixRule()
        val file = myFixture.configureByText(
            "OrderHandler.java",
            "package com.example.controller; class OrderHandler {}",
        ) as PsiJavaFile
        assertEquals(1, warningDescriptions().size)

        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class MoreArchitectureRules {
                    @ArchTest static final ArchRule services_should_end_with_service = classes().that()
                            .resideInAPackage("..service..").should().haveSimpleNameEndingWith("Service");
                }
            """.trimIndent(),
            "MoreArchitectureRules.java",
        )

        // The offline results viewer runs the inspection through InspectionEngine without waiting for smart mode.
        DumbModeTestUtils.runInDumbModeSynchronously(project) {
            val holder = ProblemsHolder(InspectionManager.getInstance(project), file, true)
            val visitor = ArchUnitLensInspection().buildVisitor(holder, true)
            PsiTreeUtil.processElements(file) { element ->
                element.accept(visitor)
                true
            }
            assertTrue(holder.results.isEmpty())
        }
    }

    fun testExactCodeAccessIncludesAccessesInsideTargetClassLambdas() {
        addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Runnable")
        addArchitectureRulesFixture("exactCodeAccess")
        myFixture.configureByText(
            "LambdaAccess.java",
            """
                package com.example;

                class LambdaAccess {
                    Runnable printer(java.lang.Throwable failure) {
                        return () -> failure.printStackTrace();
                    }
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 1, warnings.size)
        assertEquals("printStackTrace", myFixture.file.text.substring(warnings.single().startOffset, warnings.single().endOffset))
    }

    fun testExactCodeAccessFailsClosedForUnresolvedSymbols() {
        addCodeAccessJdkStubs()
        addArchitectureRulesFixture("exactCodeAccess")
        myFixture.configureByText(
            "UnresolvedAccess.java",
            "package com.example; class UnresolvedAccess { void run() { Missing.out.println(); missing.printStackTrace(); } }",
        )
        assertTrue(warningHighlights(ExpectedErrors("accesses of unresolved symbols get no warning", "Missing", "missing")).isEmpty())

        myFixture.configureByText(
            "ResolvedAccess.java",
            "package com.example; class ResolvedAccess { void run(java.lang.Throwable failure) { java.lang.System.out.println(); failure.printStackTrace(); } }",
        )
        assertEquals(listOf("out", "printStackTrace"), warningHighlights().map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
    }

    fun testSignatureCodeAccessFailsClosedForUnresolvedSymbols() {
        addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccessPerformance")
        myFixture.configureByText(
            "UnresolvedSignatureAccess.java",
            "package com.example; class UnresolvedSignatureAccess { void run() { " +
                "Missing.out.println(); missing.printStackTrace(); new missing.PageImpl(); } }",
        )
        assertTrue(warningHighlights(ExpectedErrors("accesses of unresolved symbols get no warning", "Missing", "missing")).isEmpty())

        myFixture.configureByText(
            "ResolvedSignatureAccess.java",
            "package com.example; class ResolvedSignatureAccess { void run(java.lang.Throwable failure, java.util.List items) { " +
                "java.lang.System.out.println(); failure.printStackTrace(); " +
                "new org.springframework.data.domain.PageImpl(items); } }",
        )
        assertTrue(warningHighlights().isNotEmpty())
    }

    fun testSignatureCodeAccessFailsClosedWhenAnyRuleSiblingUsesCustomWhere() {
        addSignatureCodeAccessStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule custom_sibling = noClasses().should()
                            .callMethod(org.slf4j.Logger.class, "error", java.lang.String.class, java.lang.Throwable.class)
                            .orShould().callMethodWhere(customPredicate());
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "CustomWhereCall.java",
            "package com.example; class CustomWhereCall { void run(org.slf4j.Logger logger, " +
                "java.lang.String text, java.lang.Throwable failure) { logger.error(text, failure); } }",
        )

        assertTrue(
            project.service<ArchRuleProjectService>().rulesForPackage("com.example").none { it.ruleName == "custom_sibling" },
        )
        assertTrue(warningHighlights().isEmpty())
    }

    fun testCodeAccessNamePrefilterResolvesEachCandidateAtMostOnce() {
        addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccessPerformance")
        val file = myFixture.configureByText(
            "ResolveCounts.java",
            """
                package com.example;
                class ResolveCounts {
                    void run(java.lang.Throwable failure, java.util.List<java.lang.String> items) {
                        java.lang.System.out.println("candidate");
                        failure.printStackTrace();
                        failure.getMessage();
                        java.lang.System.lineSeparator();
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items);
                        new java.lang.Object();
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        val activeRules = project.service<ArchRuleProjectService>().rulesForPackage(file.packageName)
        assertTrue(activeRules.toString(), activeRules.any { it.asCodeAccessRule != null })
        var fieldResolves = 0
        var methodResolves = 0
        var constructorResolves = 0
        var fallbackClassResolves = 0

        PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).forEach { reference ->
            val counting = object : PsiReferenceExpression by reference {
                override fun resolve(): PsiElement? {
                    fieldResolves++
                    return reference.resolve()
                }
            }
            visitor.visitReferenceExpression(counting)
        }
        PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).forEach { call ->
            val counting = object : PsiMethodCallExpression by call {
                override fun resolveMethod(): PsiMethod? {
                    methodResolves++
                    return call.resolveMethod()
                }
            }
            visitor.visitMethodCallExpression(counting)
        }
        PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).forEach { expression ->
            val classReference = expression.classReference
            val countingClassReference = classReference?.let { reference ->
                object : PsiJavaCodeReferenceElement by reference {
                    override fun advancedResolve(incompleteCode: Boolean): JavaResolveResult {
                        fallbackClassResolves++
                        return reference.advancedResolve(incompleteCode)
                    }
                }
            }
            val counting = object : PsiNewExpression by expression {
                override fun resolveConstructor(): PsiMethod? {
                    constructorResolves++
                    return expression.resolveConstructor()
                }

                override fun getClassReference(): PsiJavaCodeReferenceElement? = countingClassReference
            }
            visitor.visitNewExpression(counting)
        }

        val referenceNames = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java).map { it.referenceName }
        val methodNames = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java).map { it.methodExpression.referenceName }
        assertEquals(referenceNames.toString(), 1, fieldResolves)
        assertEquals(methodNames.toString(), 1, methodResolves)
        assertEquals(1, constructorResolves)
        assertEquals(0, fallbackClassResolves)
    }

    fun testImplicitDefaultConstructorFallbackAddsOneClassResolveOnlyAfterMissingMember() {
        addSignatureCodeAccessStubs()
        myFixture.addFileToProject(
            "src/test/java/org/example/ImplicitTarget.java",
            "package org.example; public class ImplicitTarget {}",
        )
        addArchitectureRules(
            """
                package com.example;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule implicit_default_constructor = noClasses().should()
                            .callConstructor(org.example.ImplicitTarget.class);
                }
            """.trimIndent(),
        )
        val file = myFixture.configureByText(
            "ImplicitResolveCounts.java",
            """
                package com.example;
                class ImplicitResolveCounts {
                    void run() {
                        new org.example.ImplicitTarget();
                        new java.lang.Object();
                    }
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        assertTrue(
            project.service<ArchRuleProjectService>()
                .rulesForPackage(file.packageName)
                .any { it.ruleName == "implicit_default_constructor" },
        )
        var constructorResolves = 0
        var fallbackClassResolves = 0

        PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java).forEach { expression ->
            val classReference = expression.classReference
            val countingClassReference = classReference?.let { reference ->
                object : PsiJavaCodeReferenceElement by reference {
                    override fun advancedResolve(incompleteCode: Boolean): JavaResolveResult {
                        fallbackClassResolves++
                        return reference.advancedResolve(incompleteCode)
                    }
                }
            }
            val counting = object : PsiNewExpression by expression {
                override fun resolveConstructor(): PsiMethod? {
                    constructorResolves++
                    return expression.resolveConstructor()
                }

                override fun getClassReference(): PsiJavaCodeReferenceElement? = countingClassReference
            }
            visitor.visitNewExpression(counting)
        }

        assertEquals(1, constructorResolves)
        assertEquals(1, fallbackClassResolves)
    }

    fun testCodeAccessPrefilterRepresentativeJavaBodyTiming() {
        addSignatureCodeAccessStubs()
        addArchitectureRulesFixture("signatureCodeAccessPerformance")
        val unrelatedCalls = (1..1_000).joinToString("\n") { "helper();" }
        val unrelatedConstructions = (1..1_000).joinToString("\n") { "new java.lang.Object();" }
        val file = myFixture.configureByText(
            "RepresentativeBody.java",
            """
                package com.example;
                class RepresentativeBody {
                    void run(java.lang.Throwable failure, java.util.List<java.lang.String> items) {
                        java.lang.System.out.println();
                        failure.printStackTrace();
                        new org.springframework.data.domain.PageImpl<java.lang.String>(items);
                        $unrelatedCalls
                        $unrelatedConstructions
                    }
                    void helper() {}
                }
            """.trimIndent(),
        ) as PsiJavaFile
        val holder = ProblemsHolder(InspectionManager.getInstance(project), file, false)
        val visitor = ArchUnitLensInspection().buildVisitor(holder, false) as JavaElementVisitor
        val references = PsiTreeUtil.findChildrenOfType(file, PsiReferenceExpression::class.java)
        val calls = PsiTreeUtil.findChildrenOfType(file, PsiMethodCallExpression::class.java)
        val constructions = PsiTreeUtil.findChildrenOfType(file, PsiNewExpression::class.java)
        var fieldResolves = 0
        var methodResolves = 0
        var constructorResolves = 0
        val countingReferences = references.map { reference ->
            object : PsiReferenceExpression by reference {
                override fun resolve(): PsiElement? {
                    fieldResolves++
                    return reference.resolve()
                }
            }
        }
        val countingCalls = calls.map { call ->
            object : PsiMethodCallExpression by call {
                override fun resolveMethod(): PsiMethod? {
                    methodResolves++
                    return call.resolveMethod()
                }
            }
        }
        val countingConstructions = constructions.map { expression ->
            object : PsiNewExpression by expression {
                override fun resolveConstructor(): PsiMethod? {
                    constructorResolves++
                    return expression.resolveConstructor()
                }
            }
        }
        val pass = {
            countingReferences.forEach(visitor::visitReferenceExpression)
            countingCalls.forEach(visitor::visitMethodCallExpression)
            countingConstructions.forEach(visitor::visitNewExpression)
        }

        repeat(3) { pass() }
        val durations = List(10) { kotlin.system.measureNanoTime(pass) }
        val medianNanos = durations.sorted()[durations.size / 2]

        assertEquals(13, fieldResolves)
        assertEquals(13, methodResolves)
        assertEquals(13, constructorResolves)
        println(
            "CODE_ACCESS_TIMING references=${references.size} calls=${calls.size} constructions=${constructions.size} " +
                "fieldResolves=$fieldResolves methodResolves=$methodResolves constructorResolves=$constructorResolves " +
                "medianNanos=$medianNanos",
        )
    }

    fun testClassFactsHighlightRecordsAndResolvedMetaModifiersWithBoundedPackageList() {
        myFixture.addArchUnitJavaModifierDeclaration()
        myFixture.addFileToProject(
            "src/test/java/com/example/Transactional.java",
            "package com.example; public @interface Transactional {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/ComposedTransactional.java",
            "package com.example; @com.example.Transactional public @interface ComposedTransactional {}",
        )
        addArchitectureRules(
            """
                import com.tngtech.archunit.core.domain.JavaModifier;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    private static final String[] RECORD_PACKAGES = {"..util.."};
                    private static final String[] META_PACKAGES = {"..util.."};
                    @ArchTest static final ArchRule record_types = classes().that()
                            .resideInAnyPackage(RECORD_PACKAGES)
                            .and().areMetaAnnotatedWith("com.example.Transactional")
                            .should().beRecords().andShould().haveModifier(JavaModifier.FINAL);
                    @ArchTest static final ArchRule meta_records_are_not_final = classes().that()
                            .resideInAnyPackage(META_PACKAGES)
                            .and().areMetaAnnotatedWith(com.example.Transactional.class)
                            .should().notHaveModifier(JavaModifier.FINAL);
                }
            """.trimIndent(),
        )
        assertEquals(2, project.service<ArchRuleProjectService>().discoveries().size)
        assertTrue(project.service<ArchRuleProjectService>().discoveries().all { it.liveRule != null })

        myFixture.configureByText(
            "BrokenUtility.java",
            "package com.example.util; @com.example.ComposedTransactional class BrokenUtility {}",
        )
        val brokenWarnings = warningDescriptions()
        assertEquals(2, brokenWarnings.size)
        assertTrue(brokenWarnings.any { it.contains(ArchUnitLensBundle.message("inspection.problem.class.mustBeRecord")) })
        assertTrue(
            brokenWarnings.any {
                it.contains(ArchUnitLensBundle.message("inspection.problem.class.missingModifier", "FINAL"))
            },
        )

        myFixture.configureByText(
            "UtilityRecord.java",
            "package com.example.util; @com.example.ComposedTransactional record UtilityRecord() {}",
        )
        val recordWarnings = warningDescriptions()
        assertEquals(1, recordWarnings.size)
        assertTrue(
            recordWarnings.single().contains(ArchUnitLensBundle.message("inspection.problem.class.forbiddenModifier", "FINAL")),
        )
    }

    fun testUnsafeStaticClassFactsProduceNoWarnings() {
        myFixture.addFileToProject(
            "src/test/java/com/example/JavaModifier.java",
            "package com.example; public enum JavaModifier { FINAL }",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/Packages.java",
            "package com.example; public class Packages { public static final String[] VALUES = {\"..util..\"}; }",
        )
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    private static final String[] MUTABLE = {"..util.."};
                    private static final String[] PACKAGES = {"..util.."};
                    static { MUTABLE[0] = "..changed.."; }
                    @ArchTest static final ArchRule mutable_array = classes().that()
                            .resideInAnyPackage(MUTABLE).should().beRecords();
                    @ArchTest static final ArchRule cross_file_array = classes().that()
                            .resideInAnyPackage(com.example.Packages.VALUES).should().beRecords();
                    @ArchTest static final ArchRule foreign_modifier = classes()
                            .should().haveModifier(com.example.JavaModifier.FINAL);
                    @ArchTest static final ArchRule unresolved_meta = classes()
                            .should().beMetaAnnotatedWith("com.example.missing.Transactional");
                    @ArchTest static final ArchRule helper_array = classes().that()
                            .resideInAnyPackage(packages()).should().beRecords();
                    @ArchTest static final ArchRule helper_escape = classes().that()
                            .resideInAnyPackage(PACKAGES).should().beRecords();
                    private static String[] packages() { return new String[] {"..util.."}; }
                    private static void resideInAnyPackage(String[] values) {}
                    static { resideInAnyPackage(PACKAGES); }
                }
            """.trimIndent(),
        )

        myFixture.configureByText("Candidate.java", "package com.example.util; public final class Candidate {}")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testMethodAndConstructorDeclarationConventionsHighlightExplicitAndImplicitUtilityDeclarations() {
        addMemberConventionStubs()
        addArchitectureRulesFixture("methodConstructorConventions")
        myFixture.configureByText(
            "UtilityClasses.java",
            """
                package com.example.util;

                class PrivateUtility {
                    private PrivateUtility() {}
                    static void good() {}
                }

                class ExplicitUtility {
                    ExplicitUtility() {}
                    void bad() {}
                }

                class ImplicitUtility {
                    static void good() {}
                }

                class Container {
                    private Container() {}

                    private static class HiddenUtility {
                        static void good() {}
                    }
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights()
        assertEquals(3, warnings.size)
        assertEquals(
            listOf("ExplicitUtility", "bad", "ImplicitUtility"),
            warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
        assertTrue(warnings[0].description.orEmpty().contains(ArchUnitLensBundle.message("inspection.problem.member.mustBePrivate")))
        assertTrue(warnings[1].description.orEmpty().contains(ArchUnitLensBundle.message("inspection.problem.member.mustBeStatic")))
        assertTrue(warnings[2].description.orEmpty().contains(ArchUnitLensBundle.message("inspection.problem.member.mustBePrivate")))
    }

    fun testControllerMethodConventionUsesDirectAndTransitiveMetaAnnotationsAndRawReturnTypes() {
        myFixture.addJdkStubs("java.lang.String")
        addMemberConventionStubs()
        addArchitectureRulesFixture("methodConstructorConventions")
        myFixture.configureByText(
            "OrderController.java",
            """
                package com.example.api;

                @com.example.RestController
                class OrderController {
                    @com.example.RequestMapping com.example.ResponseEntity<String> direct() { return null; }
                    @com.example.GetMapping com.example.ResponseEntity<String> composed() { return null; }
                    @com.example.GetMapping com.example.WrongResponse mismatch() { return null; }
                    @com.example.GetMapping void noContent() {}
                    @com.example.GetMapping int status() { return 200; }
                    @com.example.GetMapping String[] array() { return null; }
                    @com.example.GetMapping com.other.ResponseEntity<String> sameSimpleName() { return null; }
                }
            """.trimIndent(),
        )

        val warnings = warningHighlights()
        assertEquals(5, warnings.size)
        assertEquals(
            listOf("mismatch", "noContent", "status", "array", "sameSimpleName"),
            warnings.map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
        assertTrue(
            warnings.all {
                it.description.orEmpty().contains(
                    ArchUnitLensBundle.message("inspection.problem.member.rawReturnType", "com.example.ResponseEntity"),
                )
            },
        )
    }

    fun testMemberConventionSkipsUnresolvedRuleTargetsAndCandidateAnnotationOrReturnTypes() {
        addMemberConventionStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule unresolved_target = methods().that()
                            .areMetaAnnotatedWith(com.example.RequestMapping.class)
                            .should().haveRawReturnType(com.example.MissingResponse.class);
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "UnresolvedController.java",
            """
                package com.example.api;

                @com.example.RestController
                class UnresolvedController {
                    @com.example.missing.RequestMapping com.example.missing.ResponseEntity unresolved() { return null; }
                }
            """.trimIndent(),
        )

        assertTrue(warningDescriptions(ExpectedErrors("a member with an unresolved annotation and type gets no warning", "com.example.missing.RequestMapping", "com.example.missing.ResponseEntity")).isEmpty())
    }

    fun testUnresolvedCandidateMetaAnnotationMakesOrPredicateFailClosed() {
        addMemberConventionStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import com.example.RequestMapping;
                import com.example.RestController;
                import com.example.ResponseEntity;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule unresolved_candidate = methods().that()
                            .areMetaAnnotatedWith(RequestMapping.class)
                            .or().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
                            .should().haveRawReturnType(ResponseEntity.class);
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "UnresolvedController.java",
            """
                package com.example.api;

                @com.example.RestController
                class UnresolvedController {
                    @com.example.missing.RequestMapping String unresolved() { return ""; }
                }
            """.trimIndent(),
        )

        // Once the return type resolves the rule warns, because the declaring class alone decides the or() of the selector.
        val unresolved = ExpectedErrors("an unresolved annotation and return type get no warning", "com.example.missing.RequestMapping", "String")
        assertTrue(warningDescriptions(unresolved).isEmpty())
    }

    fun testUnsupportedMemberConventionSiblingProducesNoWarning() {
        addMemberConventionStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    static String dynamicPackage = "..util..";
                    @ArchTest static final ArchRule dynamic = methods().that()
                            .areDeclaredInClassesThat().resideInAPackage(dynamicPackage)
                            .should().beStatic();
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Utility.java",
            "package com.example.util; class Utility { void notStatic() {} }",
        )

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testNegativeFieldAndMethodRulesReportOnlySelectedForbiddenDeclarations() {
        myFixture.addJdkStubs("java.lang.String")
        addNegativeMemberStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule no_value_fields = noFields().should()
                            .beAnnotatedWith(com.example.Value.class);
                    @ArchTest static final ArchRule no_setters = noMethods().that()
                            .areDeclaredInClassesThat().implement(com.example.QueryModel.class)
                            .should().haveNameMatching("^set[A-Z].*");
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Query.java",
            """
                package com.example;
                class Query implements com.example.QueryModel {
                    @com.example.Value String secret;
                    @com.other.Value String sameName;
                    String plain;
                    public void setName() {}
                    public void getName() {}
                }
                class NotSelected { public void setIgnored() {} }
            """.trimIndent(),
        )

        assertEquals(
            2,
            project.service<ArchRuleProjectService>().rulesForPackage("com.example").filterIsInstance<io.github.archunitlens.rules.MemberConventionRule>().size,
        )
        val candidate = (myFixture.file as PsiJavaFile).classes.first()
        val rules = project.service<ArchRuleProjectService>().rulesForPackage("com.example")
            .filterIsInstance<io.github.archunitlens.rules.MemberConventionRule>()
        assertTrue(rules.any { MemberSubjectEvaluator.matches(it, candidate.fields.first(), "com.example") })
        assertTrue(
            "rules=$rules class=${candidate.qualifiedName} implements=${candidate.implementsListTypes.toList()} method=${candidate.methods.first().name}",
            rules.any { MemberSubjectEvaluator.matches(it, candidate.methods.first(), "com.example") },
        )
        // The annotation rule reports on the annotation that it forbids; the name rule on the method name.
        assertEquals(listOf("@com.example.Value", "setName"), warningHighlights().map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
    }

    fun testNegativeRootNegatesEntireConditionTreeExactlyOnce() {
        myFixture.addJdkStubs("java.lang.String")
        addNegativeMemberStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule no_unannotated = noFields().should()
                            .notBeAnnotatedWith(com.example.Value.class);
                    @ArchTest static final ArchRule no_public_or_static = noMethods().should()
                            .bePublic().orShould().beStatic();
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Candidate.java",
            """
                package com.example;
                class Candidate {
                    @com.example.Value String annotated;
                    String plain;
                    public void exposed() {}
                    private static void utility() {}
                    private void safe() {}
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf("plain", "exposed", "utility"),
            warningHighlights().map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
    }

    fun testForbiddenMemberModifierWarningNamesTheDslMethod() {
        myFixture.addJdkStubs("java.lang.String")
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule no_package_private_methods = noMethods().should().bePackagePrivate();
                    @ArchTest static final ArchRule no_non_final_fields = noFields().should().notBeFinal();
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Candidate.java",
            """
                package com.example;
                public class Candidate {
                    private final String fixed = "";
                    String mutable;
                    void internal() {}
                    public void exposed() {}
                }
            """.trimIndent(),
        )

        assertEquals(
            listOf(
                problemMessage(
                    "no_non_final_fields",
                    ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", "notBeFinal"),
                ),
                problemMessage(
                    "no_package_private_methods",
                    ArchUnitLensBundle.message("inspection.problem.member.forbiddenCondition", "bePackagePrivate"),
                ),
            ),
            warningDescriptions(),
        )
    }

    fun testConstructorEntryPointArgumentsProduceNoWarningsWhileOrdinaryConstructorRuleStillApplies() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    static String dynamicPackage = "..util..";
                    static String dynamicPackage() { return dynamicPackage; }

                    @ArchTest static final ArchRule ordinary = constructors().that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule dynamic = constructors(dynamicPackage).that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule helper = constructors(dynamicPackage()).that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                    @ArchTest static final ArchRule literal = constructors("..util..").that()
                            .areDeclaredInClassesThat().resideInAPackage("..util..").should().bePrivate();
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Utility.java",
            "package com.example.util; class Utility { Utility() {} }",
        )

        assertEquals(
            listOf("Utility"),
            warningHighlights().map { myFixture.file.text.substring(it.startOffset, it.endOffset) },
        )
    }

    fun testNegativeMemberRuleWithUnresolvedTargetIsMetadataOnlyAndProducesNoWarning() {
        myFixture.addJdkStubs("java.lang.String")
        addNegativeMemberStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule unresolved = noFields().should()
                            .beAnnotatedWith(com.example.Missing.class);
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Candidate.java",
            "package com.example; class Candidate { @com.example.Value String field; }",
        )

        val discovery = project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "unresolved" }
        assertNull(discovery.liveRule)
        assertTrue((discovery.descriptor.supportStatus as SupportStatus.Unsupported).reason is UnsupportedReason.UnresolvedSymbol)
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testHelperBackedNegativeMemberRuleIsMetadataOnlyAsWholeRuleAndProducesNoWarning() {
        myFixture.addJdkStubs("java.lang.String")
        addNegativeMemberStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule helper_backed = noFields().should(customCondition());
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Candidate.java",
            "package com.example; class Candidate { @com.example.Value String field; }",
        )

        val discovery = project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "helper_backed" }
        assertNull(discovery.liveRule)
        assertEquals(
            UnsupportedReason.HelperBackedCustomCondition,
            (discovery.descriptor.supportStatus as SupportStatus.Unsupported).reason,
        )
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testNegativeMemberRuleWithEmptySelectionProducesNoGlobalWarning() {
        addNegativeMemberStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule no_setters = noMethods().that()
                            .areDeclaredInClassesThat().implement(com.example.QueryModel.class)
                            .should().haveNameMatching("^set[A-Z].*");
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "NotSelected.java",
            "package com.example; class NotSelected { public void setIgnored() {} }",
        )

        assertTrue(project.service<ArchRuleProjectService>().rulesForPackage("com.example").any { it is MemberConventionRule })
        assertTrue(warningDescriptions().isEmpty())
    }

    fun testNegativeBeanFieldInjectionRuleSupportsDeclaringAndMemberMetaAnnotations() {
        myFixture.addJdkStubs("java.lang.Object")
        addNegativeMemberStubs()
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;
                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest static final ArchRule no_field_injection = noFields().that()
                            .areDeclaredInClassesThat().areMetaAnnotatedWith(com.example.Component.class)
                            .should().beMetaAnnotatedWith(com.example.Autowired.class);
                }
            """.trimIndent(),
        )
        myFixture.configureByText(
            "Bean.java",
            """
                package com.example;
                @com.example.Service
                class Bean { @com.example.Inject Object dependency; }
            """.trimIndent(),
        )

        assertEquals(listOf("@com.example.Inject"), warningHighlights().map { myFixture.file.text.substring(it.startOffset, it.endOffset) })
    }

    private fun addPackageDependencyBanRule() {
        addArchitectureRulesFixture("packageDependencyBan")
    }

    private fun addControllerSuffixRule(fileName: String = "ArchitectureRules.java") {
        addArchitectureRules(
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
            fileName,
        )
    }

    private fun addForbiddenServiceRule() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import org.springframework.stereotype.Service;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ArchitectureRules {
                    @ArchTest
                    static final ArchRule domain_should_not_be_service =
                            noClasses().that().resideInAPackage("..domain..")
                                    .should().beAnnotatedWith(Service.class);
                }
            """.trimIndent(),
        )
    }

    private fun addMapperExclusivityRule() {
        addArchitectureRules(
            """
                import com.tngtech.archunit.junit.AnalyzeClasses;
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @AnalyzeClasses(packages = "org.example")
                class ArchitectureRules {
                    @ArchTest
                    static final ArchRule mapper_annotation_must_be_exclusive =
                            classes().that().areAnnotatedWith("org.apache.ibatis.annotations.Mapper")
                                    .should().notBeAnnotatedWith("org.example.SecondaryMapper");
                }
            """.trimIndent(),
        )
    }

    private fun addArchitectureRules(
        code: String,
        fileName: String = "ArchitectureRules.java",
    ) {
        myFixture.addFileToProject("src/test/java/com/example/$fileName", code)
    }

    private fun addCodeAccessJdkStubs() {
        myFixture.addJdkStubs(
            "java.lang.String",
            "java.io.PrintStream",
            "java.lang.Throwable",
            "java.lang.Exception",
            "java.lang.System",
        )
    }

    private fun addSignatureCodeAccessStubs() {
        addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Object", "java.util.List")
        myFixture.addFileToProject(
            "src/test/java/org/slf4j/Logger.java",
            """
                package org.slf4j;
                public interface Logger {
                    void error(java.lang.String message, java.lang.Throwable failure);
                    void error(java.lang.String message, java.lang.Object argument);
                    void error(java.lang.String message, java.lang.Object... arguments);
                    void error(java.lang.Throwable failure, java.lang.String message);
                    void warn(java.lang.String message, java.lang.Throwable failure);
                    void warn(java.lang.String message, java.lang.Object argument);
                    void info(java.lang.String message, java.lang.Throwable failure);
                    void info(java.lang.String message, java.lang.Object argument);
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/org/springframework/data/domain/Pageable.java",
            "package org.springframework.data.domain; public interface Pageable {}",
        )
        myFixture.addFileToProject(
            "src/test/java/org/springframework/data/domain/PageImpl.java",
            """
                package org.springframework.data.domain;
                public class PageImpl<T> {
                    public PageImpl(java.util.List<T> items) {}
                    public PageImpl(java.util.List<T> items, org.springframework.data.domain.Pageable pageable) {}
                    public PageImpl(
                            java.util.List<T> items,
                            org.springframework.data.domain.Pageable pageable,
                            long total) {}
                }
            """.trimIndent(),
        )
    }

    private fun addConstantFieldAccessFixture(): PsiFile {
        addCodeAccessJdkStubs()
        myFixture.addJdkStubs("java.lang.Object", *BOX_TYPES)
        val constants = myFixture.addFileToProject(
            "src/main/java/com/example/constants/Constants.java",
            testData("$CONSTANT_FIELD_ACCESS_SCENARIO/Constants.java"),
        )
        addArchitectureRules(testData("$CONSTANT_FIELD_ACCESS_SCENARIO/ArchitectureRules.java"))
        return constants
    }

    private fun addArchitectureRulesFixture(name: String) {
        addArchitectureRules(testData("archrules/$name.java"))
    }

    private fun configureJavaFixture(fileName: String, path: String) {
        myFixture.configureByText(fileName, testData(path))
    }

    private fun testData(path: String): String = Path
        .of("src/test/testData", path)
        .toFile()
        .readText()

    private fun ConditionExpr.testCodeAccessLeaves(): List<ConditionExpr> = when (this) {
        is ConditionExpr.And -> left.testCodeAccessLeaves() + right.testCodeAccessLeaves()
        is ConditionExpr.Or -> left.testCodeAccessLeaves() + right.testCodeAccessLeaves()
        else -> listOf(this)
    }

    private fun addSpringServiceAnnotationStub() {
        myFixture.addFileToProject(
            "src/test/java/org/springframework/stereotype/Service.java",
            """
                package org.springframework.stereotype;

                public @interface Service {
                }
            """.trimIndent(),
        )
    }

    private fun addMapperAnnotationStubs() {
        myFixture.addFileToProject(
            "src/test/java/org/apache/ibatis/annotations/Mapper.java",
            """
                package org.apache.ibatis.annotations;

                public @interface Mapper {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/org/example/SecondaryMapper.java",
            """
                package org.example;

                public @interface SecondaryMapper {
                }
            """.trimIndent(),
        )
    }

    private fun addQueryMapperStub() {
        myFixture.addFileToProject(
            "src/test/java/com/example/QueryMapper.java",
            """
                package com.example;

                public interface QueryMapper {
                }
            """.trimIndent(),
        )
    }

    private fun addProxyAnnotationStubs() {
        addAnnotationStub("Proxy")
        addAnnotationStub("Transactional", "@com.example.Proxy")
        addAnnotationStub("ComposedTransactional", "@com.example.Transactional")
        addAnnotationStub("DeepComposedTransactional", "@com.example.ComposedTransactional")
        addAnnotationStub("CyclicProxyA", "@com.example.CyclicProxyB")
        addAnnotationStub("CyclicProxyB", "@com.example.CyclicProxyA\n@com.example.Proxy")
        addAnnotationStub("CyclicUnrelatedA", "@com.example.CyclicUnrelatedB")
        addAnnotationStub("CyclicUnrelatedB", "@com.example.CyclicUnrelatedA")
        addAnnotationStub("Unrelated")
    }

    private fun addMemberConventionStubs() {
        addAnnotationStub("RequestMapping")
        addAnnotationStub("GetMapping", "@com.example.RequestMapping")
        addAnnotationStub("RestController")
        myFixture.addFileToProject(
            "src/test/java/com/example/ResponseEntity.java",
            "package com.example; public class ResponseEntity<T> {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/WrongResponse.java",
            "package com.example; public class WrongResponse {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/other/ResponseEntity.java",
            "package com.other; public class ResponseEntity<T> {}",
        )
    }

    private fun addNegativeMemberStubs() {
        addAnnotationStub("Value")
        addAnnotationStub("Component")
        addAnnotationStub("Service", "@com.example.Component")
        addAnnotationStub("Autowired")
        addAnnotationStub("Inject", "@com.example.Autowired")
        myFixture.addFileToProject(
            "src/test/java/com/example/QueryModel.java",
            "package com.example; public interface QueryModel {}",
        )
        myFixture.addFileToProject(
            "src/test/java/com/other/Value.java",
            "package com.other; public @interface Value {}",
        )
    }

    private fun addAnnotationStub(
        simpleName: String,
        annotations: String = "",
    ) {
        myFixture.addFileToProject(
            "src/test/java/com/example/$simpleName.java",
            """
                package com.example;

                $annotations
                public @interface $simpleName {
                }
            """.trimIndent(),
        )
    }

    private fun addDependencyReferenceStubs() {
        myFixture.addFileToProject(
            "src/test/java/com/example/infrastructure/persistence/BaseRepository.java",
            """
                package com.example.infrastructure.persistence;

                public class BaseRepository {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/infrastructure/persistence/OrderJpaRepository.java",
            """
                package com.example.infrastructure.persistence;

                public class OrderJpaRepository {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/infrastructure/persistence/OrderDto.java",
            """
                package com.example.infrastructure.persistence;

                public class OrderDto {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/adapter/ExternalPort.java",
            """
                package com.example.adapter;

                public interface ExternalPort {
                }
            """.trimIndent(),
        )
        myFixture.addFileToProject(
            "src/test/java/com/example/adapter/ExternalRequest.java",
            """
                package com.example.adapter;

                public class ExternalRequest {
                }
            """.trimIndent(),
        )
    }

    private fun warningHighlights(expected: ExpectedErrors? = null): List<HighlightInfo> = myFixture.checkedHighlighting(expected).archUnitLensWarnings()

    /** The rules of every warning, once for each warning that names them. */
    private fun warnedRuleNames(): List<String> {
        val warnings = warningHighlights()
        assertOneWarningPerElementAndRequirement(warnings)
        return warnings.flatMap { violatedRuleNames(it.description).orEmpty() }
    }

    /** The descriptions of the warnings, [withoutRequirements]. */
    private fun warningDescriptions(expected: ExpectedErrors? = null): List<String> = warningHighlights(expected).mapNotNull { withoutRequirements(it.description) }

    private fun highlightedText(highlight: HighlightInfo): String = myFixture.file.text.substring(highlight.startOffset, highlight.endOffset)

    private fun dependencyKind(key: String): String = ArchUnitLensBundle.message("inspection.problem.dependency.$key")

    /** [expectedText] is the reported range, the class name unless the warning is on another element such as an annotation. */
    private fun assertSingleClassWarning(
        code: String,
        expectedIdentifier: String,
        expectedDetail: String,
        expectedText: String = expectedIdentifier,
    ) {
        myFixture.configureByText("$expectedIdentifier.java", code)
        val warnings = warningHighlights()
        assertEquals(warnings.mapNotNull { it.description }.toString(), 1, warnings.size)
        val warning = warnings.single()
        assertTrue(violationLines(warning.description).any { it.contains(expectedDetail) })
        assertEquals(expectedText, myFixture.file.text.substring(warning.startOffset, warning.endOffset))
    }

    private fun assertNoClassWarning(code: String) {
        myFixture.configureByText("Compliant.java", code)
        assertTrue(warningHighlights().isEmpty())
    }

    /** The first line of a warning of [ruleName], declared in [RULE_CLASS], [withoutRequirements]. */
    private fun problemMessage(ruleName: String): String = problemMessageOf(RULE_CLASS, ruleName)

    private fun problemMessageOf(ruleClass: String, ruleName: String): String = ruleLinePrefix("$ruleClass.$ruleName")

    private fun problemMessage(ruleName: String, vararg lines: String): String = listOf(problemMessage(ruleName), *lines)
        .joinToString(separator = "\n")

    private fun goToRuleFixText(ruleName: String): String = ArchUnitLensBundle.message("quickfix.goto.name", "$RULE_CLASS.$ruleName")

    private fun appendControllerSuffixFixText(): String = ArchUnitLensBundle.message("quickfix.appendSuffix.name", "Controller")

    private fun removeAnnotationFixText(annotationName: String): String = ArchUnitLensBundle.message(
        "quickfix.removeAnnotation.name",
        annotationName,
    )

    private fun assertCorrectiveFixAndNavigationAvailable(correctiveText: String, navigationText: String) {
        val fixes = myFixture.getAllQuickFixes()
        assertTrue(fixes.any { it.text.contains(correctiveText) })
        assertTrue(fixes.any { it.text.contains(navigationText) })
    }
}

/** Shared with the ArchUnit oracle corpus, so real ArchUnit evaluates the same inputs as these tests. */
private const val CONSTANT_FIELD_ACCESS_SCENARIO = "archunitOracle/scenarios/constantFieldAccess/primitiveAndStringConstants"

/** The rule class that declares the rules of most fixtures of this test. */
private const val RULE_CLASS = "ArchitectureRules"
