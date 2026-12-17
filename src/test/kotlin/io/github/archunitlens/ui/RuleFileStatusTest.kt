package io.github.archunitlens.ui

import com.intellij.codeHighlighting.Pass
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.codeInsight.daemon.LineMarkerProviders
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.codeInsight.daemon.impl.FileStatusMap
import com.intellij.codeInsight.daemon.impl.HighlightInfo
import com.intellij.icons.AllIcons
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.util.text.HtmlChunk
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.ArchUnitLensBundle
import io.github.archunitlens.rules.ArchRuleParser
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.rules.DiscoveredArchRule
import io.github.archunitlens.rules.RuleId
import io.github.archunitlens.rules.RuleMemberKind
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedCallKind
import io.github.archunitlens.rules.UnsupportedDeclarationShape
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.addArchUnitEntryPointDeclarations
import io.github.archunitlens.settings.ArchUnitLensConfigurable
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.markContentRoot
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withContentRoot
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JCheckBox
import javax.swing.JPanel

class RuleFileStatusTest : BasePlatformTestCase() {
    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        myFixture.addFileToProject("src/test/java/com/example/Resolved.java", "package com.example; public @interface Resolved {}")
    }

    fun testFixtureRulesHaveTheSupportStatusTheOtherTestsRelyOn() {
        configureRuleFile()
        val discoveries = discoveries()

        assertNotNull(discoveries.getValue("live_rule").liveRule)
        assertEquals(UnsupportedReason.InvalidArity("constructors", "0", 1), reasonOf(discoveries.getValue("invalid_arity")))
        assertEquals(
            "resideInAPackage" to 0,
            (reasonOf(discoveries.getValue("unsupported_argument_first_call")) as UnsupportedReason.UnsupportedArgument)
                .let { it.methodName to it.position },
        )
        assertEquals(
            "resideInAnyPackage" to 1,
            (reasonOf(discoveries.getValue("unsupported_argument_later_call")) as UnsupportedReason.UnsupportedArgument)
                .let { it.methodName to it.position },
        )
        assertEquals(
            UnsupportedReason.UnresolvedSymbol("beAnnotatedWith", "com.example.missing.Forbidden"),
            reasonOf(discoveries.getValue("unresolved_symbol")),
        )
        assertEquals(
            UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "dynamic reference"),
            reasonOf(discoveries.getValue("dynamic_second_call")),
        )
        assertEquals(
            "resideInAPackage" to 0,
            (reasonOf(discoveries.getValue("invalid_identifier_second_call")) as UnsupportedReason.UnsupportedArgument)
                .let { it.methodName to it.position },
        )
        assertTrue(reasonOf(discoveries.getValue("invalid_identifier_second_call")).toString().contains("infra...structure"))
        assertEquals(
            UnsupportedReason.UnresolvedSymbol("areAnnotatedWith", "com.example.missing.Missing"),
            reasonOf(discoveries.getValue("duplicate_name_unresolved")),
        )
        assertEquals(
            UnsupportedReason.UnsupportedCall("classes", 0, UnsupportedCallKind.INCOMPLETE_CHAIN),
            reasonOf(discoveries.getValue("incomplete_chain")),
        )
        assertFalse(discoveries.containsKey("not_annotated"))
    }

    fun testLiveAndMetadataOnlyRuleFieldsGetDistinctGutterIconsAndNonRuleFieldsNone() {
        configureRuleFile()

        val markers = statusMarkers()

        assertEquals(
            setOf(
                "live_rule",
                "invalid_arity",
                "unsupported_argument_first_call",
                "unsupported_argument_later_call",
                "unresolved_symbol",
                "dynamic_second_call",
                "invalid_identifier_second_call",
                "duplicate_name_unresolved",
                "incomplete_chain",
            ),
            markers.keys,
        )
        assertSame(AllIcons.General.InspectionsOK, markers.getValue("live_rule").icon)
        markers.filterKeys { it != "live_rule" }.values.forEach { marker ->
            assertSame(AllIcons.General.InspectionsPause, marker.icon)
        }
        assertNotSame(AllIcons.General.InspectionsOK, AllIcons.General.InspectionsPause)
    }

    fun testTooltipRepeatsRuleOverviewStatusSubjectAndScope() {
        configureRuleFile()
        val discoveries = discoveries()
        val markers = statusMarkers()

        listOf("live_rule", "invalid_arity", "unresolved_symbol", "incomplete_chain").forEach { ruleName ->
            val discovery = discoveries.getValue(ruleName)
            val overviewLines = ArchUnitLensRuleOverviewFormatter.renderDetails(RuleOverviewItem(discovery, null), null)
                .lines()
                .map { it.trim() }
            val tooltip = markers.getValue(ruleName).lineMarkerTooltip.orEmpty()
            val statusLine = overviewLines.single { it.startsWith(ArchUnitLensBundle.message("overview.status", "")) }
            listOf(
                statusLine,
                overviewLines.single { it.startsWith(ArchUnitLensBundle.message("overview.subject", "")) },
                overviewLines.single { it.startsWith(ArchUnitLensBundle.message("overview.scope", "")) },
            ).forEach { line ->
                assertTrue("$ruleName tooltip lacks '$line': $tooltip", tooltip.contains(HtmlChunk.text(line).toString()))
            }
            val reason = (discovery.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason
            if (reason == null) {
                assertTrue(tooltip.contains(ArchUnitLensBundle.message("ruleFile.marker.live")))
            } else {
                assertTrue(statusLine.endsWith(reason.label()))
                assertTrue(tooltip.contains(HtmlChunk.text(reason.label()).toString()))
                assertTrue(tooltip.contains(HtmlChunk.text(ArchUnitLensBundle.message("ruleFile.marker.metadataOnly")).toString()))
            }
        }
    }

    fun testInformationHighlightCoversTheCallNamedByTheReason() {
        configureRuleFile()
        val discoveries = discoveries()
        val text = myFixture.file.text

        val highlights = callHighlights().associateBy { text.substring(it.startOffset, it.endOffset) }

        assertEquals(
            setOf(
                "constructors(\"..util..\")",
                "resideInAPackage(\"shop...service\")",
                "resideInAnyPackage(\"..infrastructure..\", \"shop.[infrastructure]\")",
                "beAnnotatedWith(com.example.missing.Forbidden.class)",
                "resideInAPackage(INFRA)",
                "resideInAPackage(\"infra...structure\")",
                "areAnnotatedWith(com.example.missing.Missing.class)",
                "classes()",
            ),
            highlights.keys,
        )
        // The same failing call text also appears later in the non-rule field, which must stay unmarked.
        assertEquals(text.indexOf("resideInAPackage(\"shop...service\")"), highlights.getValue("resideInAPackage(\"shop...service\")").startOffset)
        assertTrue(text.lastIndexOf("resideInAPackage(\"shop...service\")") > text.indexOf("not_annotated"))
        mapOf(
            "constructors(\"..util..\")" to "invalid_arity",
            "resideInAPackage(\"shop...service\")" to "unsupported_argument_first_call",
            "resideInAnyPackage(\"..infrastructure..\", \"shop.[infrastructure]\")" to "unsupported_argument_later_call",
            "beAnnotatedWith(com.example.missing.Forbidden.class)" to "unresolved_symbol",
            "resideInAPackage(INFRA)" to "dynamic_second_call",
            "resideInAPackage(\"infra...structure\")" to "invalid_identifier_second_call",
            "areAnnotatedWith(com.example.missing.Missing.class)" to "duplicate_name_unresolved",
            "classes()" to "incomplete_chain",
        ).forEach { (call, ruleName) ->
            val highlight = highlights.getValue(call)
            assertEquals(HighlightSeverity.INFORMATION, highlight.severity)
            assertEquals(
                ArchUnitLensBundle.message("ruleFile.call.unevaluated", reasonOf(discoveries.getValue(ruleName))!!.label()),
                highlight.description,
            )
        }
    }

    fun testUnevaluatedCallChoosesOnlyTheSingleCallThatMatchesTheReason() {
        myFixture.configureByText(
            "ArchitectureRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                class ArchitectureRules {
                    @ArchTest static final ArchRule rule = classes().that().resideInAPackage("..a..").and().resideInAPackage(DYNAMIC)
                            .and().resideInAnyPackage("..b..").and().resideInAnyPackage(helper())
                            .and().areMetaAnnotatedWith("com.example.missing.T").should().beInterfaces();
                    @ArchTest static final ArchRule twice = classes().that().resideInAPackage(ONE).or().resideInAPackage(TWO)
                            .should().beInterfaces();
                    @ArchTest static final ArchRule mixed = classes().that().resideInAnyPackage(GOOD)
                            .and().resideInAnyPackage("..b..", OTHER).should().beInterfaces();
                }
            """.trimIndent(),
        )
        val fields = (myFixture.file as PsiJavaFile).classes.single().fields.associateBy { it.name }

        fun callText(
            fieldName: String,
            reason: UnsupportedReason,
        ): String? = RuleFileStatus.unevaluatedCall(fields.getValue(fieldName), reason)?.let {
            myFixture.file.text.substring(it.nameAndArgumentsRange().startOffset, it.nameAndArgumentsRange().endOffset)
        }

        // Reproduced by the call itself: the earlier valid call with the same name is skipped.
        assertEquals(
            "resideInAPackage(DYNAMIC)",
            callText("rule", UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "dynamic reference")),
        )
        // Derived from a resolved constant: matched by the non-literal argument at the reported position.
        assertEquals(
            "resideInAnyPackage(helper())",
            callText("rule", UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list is not a field reference")),
        )
        // Derived from a type lookup: matched by the argument that spells the symbol.
        assertEquals(
            "areMetaAnnotatedWith(\"com.example.missing.T\")",
            callText("rule", UnsupportedReason.UnresolvedSymbol("areMetaAnnotatedWith", "com.example.missing.T")),
        )
        assertNull(callText("rule", UnsupportedReason.UnresolvedSymbol("resideInAPackage", "com.example.missing.T")))
        assertNull(callText("rule", UnsupportedReason.InvalidArity("resideInAPackage", "1", 2)))
        assertNull(callText("rule", UnsupportedReason.UnsupportedOrAmbiguousRuleChain))
        // A blocking call is named by its index in the chain, which must still have its name.
        assertEquals("and()", callText("rule", UnsupportedReason.UnsupportedCall("and", 3, UnsupportedCallKind.UNSUPPORTED_COMBINATION)))
        assertNull(callText("rule", UnsupportedReason.UnsupportedCall("and", 4, UnsupportedCallKind.UNSUPPORTED_COMBINATION)))
        assertNull(callText("rule", UnsupportedReason.UnsupportedCall("and", 99, UnsupportedCallKind.UNSUPPORTED_COMBINATION)))
        assertNull(callText("rule", UnsupportedReason.UnsupportedEntryPoint("classes")))
        // The constant path reports argument 0 for any failing argument, so both calls with a non-literal match.
        assertNull(callText("mixed", UnsupportedReason.UnsupportedArgument("resideInAnyPackage", 0, "package list must be the only argument")))
        // Both calls reproduce the reason, so neither is marked.
        assertNull(callText("twice", UnsupportedReason.UnsupportedArgument("resideInAPackage", 0, "dynamic reference")))
    }

    fun testEditingTheRuleFileToAValidIdentifierMakesTheRuleLiveAndRemovesTheHighlight() {
        configureRuleFile()
        assertSame(AllIcons.General.InspectionsPause, statusMarkers().getValue("unsupported_argument_first_call").icon)
        assertTrue(highlightedCalls().contains("resideInAPackage(\"shop...service\")"))
        val document = myFixture.editor.document
        val start = document.text.indexOf("\"shop...service\"")

        WriteCommandAction.runWriteCommandAction(project) {
            document.replaceString(start, start + "\"shop...service\"".length, "\"shop..service\"")
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        assertSame(AllIcons.General.InspectionsOK, statusMarkers().getValue("unsupported_argument_first_call").icon)
        assertFalse(highlightedCalls().any { it.startsWith("resideInAPackage(\"shop") })
    }

    fun testAddingTheMissingClassInAnotherFileResolvesTheUnresolvedSymbol() {
        configureRuleFile()
        assertSame(AllIcons.General.InspectionsPause, statusMarkers().getValue("unresolved_symbol").icon)
        assertTrue(highlightedCalls().contains("beAnnotatedWith(com.example.missing.Forbidden.class)"))

        myFixture.addFileToProject(
            "src/test/java/com/example/missing/Forbidden.java",
            "package com.example.missing; public @interface Forbidden {}",
        )

        assertSame(AllIcons.General.InspectionsOK, statusMarkers().getValue("unresolved_symbol").icon)
        assertFalse(highlightedCalls().contains("beAnnotatedWith(com.example.missing.Forbidden.class)"))
    }

    fun testChangingAConstantInAnotherFileChangesTheRuleStatus() {
        myFixture.addFileToProject("java/lang/String.java", testData("archrules/analyzeScopeString.java"))
        val constants = myFixture.addFileToProject("com/rules/ScopeConstants.java", testData("archrules/analyzeScopeConstants.java"))
        val rules = myFixture.addFileToProject("com/rules/ArchitectureRules.java", testData("archrules/analyzeScopeExternalConstant.java"))
        myFixture.configureFromExistingVirtualFile(rules.virtualFile)
        assertSame(AllIcons.General.InspectionsOK, statusMarkers().getValue("scope_rule").icon)

        val document = PsiDocumentManager.getInstance(project).getDocument(constants) ?: error("Expected constants document")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(testData("archrules/analyzeScopeConstants.java").replace("\"com.allowed\"", "null"))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        val marker = statusMarkers().getValue("scope_rule")
        assertSame(AllIcons.General.InspectionsPause, marker.icon)
        assertTrue(marker.lineMarkerTooltip.orEmpty().contains(ArchUnitLensBundle.message("overview.scope.unknown")))
    }

    fun testMethodsAndUnevaluatedFieldShapesShowTheMetadataOnlyStatusWithAHintAndNoCallHighlight() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
        val file = myFixture.addFileToProject(
            "src/test/java/ShapeRules.java",
            """
                import com.tngtech.archunit.junit.ArchTest;
                import com.tngtech.archunit.lang.ArchRule;
                import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

                @com.tngtech.archunit.junit.AnalyzeClasses(packages = "") class ShapeRules {
                    @ArchTest
                    static final ArchRule live_rule = classes().that().resideInAPackage("..service..")
                            .should().haveSimpleNameEndingWith("Service");

                    @ArchTest
                    static final ArchRule invalid_identifier = classes().that().resideInAPackage("shop...service")
                            .should().haveSimpleNameEndingWith("Service");

                    @ArchTest
                    final ArchRule instance_rule = classes().that().resideInAPackage("shop...service")
                            .should().haveSimpleNameEndingWith("Service");

                    @ArchTest
                    static ArchRule mutable_rule = classes().that().resideInAPackage("shop...service")
                            .should().haveSimpleNameEndingWith("Service");

                    @ArchTest
                    static void method_rule(Object classes) {
                    }

                    static void method_without_annotation(Object classes) {
                    }
                }
            """.trimIndent(),
        )
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        val markers = statusMarkers()

        assertEquals(setOf("live_rule", "invalid_identifier", "instance_rule", "mutable_rule", "method_rule"), markers.keys)
        assertSame(AllIcons.General.InspectionsOK, markers.getValue("live_rule").icon)
        listOf("invalid_identifier", "instance_rule", "mutable_rule", "method_rule").forEach { name ->
            assertSame(name, AllIcons.General.InspectionsPause, markers.getValue(name).icon)
        }
        mapOf(
            "instance_rule" to UnsupportedDeclarationShape.NOT_STATIC,
            "mutable_rule" to UnsupportedDeclarationShape.NOT_FINAL,
            "method_rule" to UnsupportedDeclarationShape.ARCH_TEST_METHOD,
        ).forEach { (name, shape) ->
            val reason = UnsupportedReason.UnsupportedDeclaration(shape)
            val tooltip = markers.getValue(name).lineMarkerTooltip.orEmpty()
            assertTrue(tooltip, tooltip.contains(HtmlChunk.text(reason.label()).toString()))
            assertTrue(tooltip, tooltip.contains(HtmlChunk.text(ArchUnitLensBundle.message("overview.hint", reason.hint().orEmpty())).toString()))
        }
        // Positive control: the same invalid identifier in an evaluable field is highlighted, in the other fields it is not.
        val text = myFixture.editor.document.text
        assertEquals(listOf(text.indexOf("resideInAPackage(\"shop...service\")")), callHighlights().map { it.startOffset })
        assertTrue(text.lastIndexOf("resideInAPackage(\"shop...service\")") > text.indexOf("instance_rule"))
    }

    fun testMembersWithTheSameNameGetTheMarkerOfTheirOwnRule() {
        myFixture.addFileToProject(
            "src/test/java/com/tngtech/archunit/junit/ArchTest.java",
            "package com.tngtech.archunit.junit; public @interface ArchTest {}",
        )
        val file = myFixture.addFileToProject("src/test/java/NamedRules.java", testData("ruleFileStatus/NamedRules.java"))
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        myFixture.doHighlighting()
        val markers = DocumentMarkupModel.forDocument(myFixture.editor.document, project, true).allHighlighters
            .mapNotNull { (it.gutterIconRenderer as? LineMarkerInfo.LineMarkerGutterIconRenderer<*>)?.lineMarkerInfo }
            .filter { it.navigationHandler is ShowRuleInOverviewNavigationHandler }
            .associateBy { marker ->
                val member = marker.element!!.parent as PsiMember
                "${member.containingClass?.name}.${member.name}" + if (member is PsiMethod) "()" else ""
            }

        assertEquals(
            mapOf(
                "NamedRules.rule" to RuleId("NamedRules", RuleMemberKind.FIELD, "rule"),
                "NamedRules.rule()" to RuleId("NamedRules", RuleMemberKind.METHOD, "rule"),
                "Nested.rule" to RuleId("NamedRules\$Nested", RuleMemberKind.FIELD, "rule"),
            ),
            markers.mapValues { (_, marker) -> (marker.navigationHandler as ShowRuleInOverviewNavigationHandler).key.id },
        )
        assertSame(AllIcons.General.InspectionsOK, markers.getValue("NamedRules.rule").icon)
        assertSame(AllIcons.General.InspectionsPause, markers.getValue("NamedRules.rule()").icon)
        assertSame(AllIcons.General.InspectionsPause, markers.getValue("Nested.rule").icon)
    }

    fun testJavaFileWithoutRuleFieldsShowsNothing() {
        myFixture.addFileToProject("src/main/java/com/example/service/PlainService.java", testData("ruleFileStatus/PlainService.java"))
            .also { myFixture.configureFromExistingVirtualFile(it.virtualFile) }
        val metricsBefore = project.service<ArchRuleProjectService>().scanMetrics()

        assertTrue(statusMarkers().isEmpty())
        assertTrue(callHighlights().isEmpty())
        assertSame("a file without rule members starts no scan", metricsBefore, project.service<ArchRuleProjectService>().scanMetrics())

        configureRuleFile()
        assertFalse(statusMarkers().isEmpty())
        assertFalse(callHighlights().isEmpty())
        assertNotSame(metricsBefore, project.service<ArchRuleProjectService>().scanMetrics())
    }

    fun testScanExcludedRuleFileShowsNothingUntilTheExclusionIsRemoved() {
        val file = myFixture.addFileToProject("src/test/java/generated/ArchitectureRules.java", testData("ruleFileStatus/ArchitectureRules.java"))
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        assertTrue(statusMarkers().isEmpty())
        assertTrue(callHighlights().isEmpty())

        service<ArchUnitLensSettings>().update { it.excludedPathFragments = "" }
        assertEquals(RULE_FIELDS, statusMarkers().size)
        assertEquals(CALL_HIGHLIGHTS, callHighlights().size)
    }

    fun testRuleStatusFollowsJavaSourceRootMarkingWithoutEditingTheRuleFile() {
        myFixture.withContentRoot(module, "rule-file-status-content", ContentRootKind.CONTENT) { root ->
            val ruleFile = VfsTestUtil.createFile(root, "ArchitectureRules.java", testData("ruleFileStatus/ArchitectureRules.java"))

            fun statusFor(fieldName: String): DiscoveredArchRule? {
                val file = psiManager.findFile(ruleFile) as PsiJavaFile
                val field = file.classes.single().fields.single { it.name == fieldName }
                return RuleFileStatus.discoveryFor(field)
            }

            assertNull(statusFor("live_rule"))
            assertNull(statusFor("invalid_arity"))

            module.markContentRoot(root, ContentRootKind.TEST_SOURCE)
            assertNotNull(statusFor("live_rule")?.liveRule)
            assertEquals(UnsupportedReason.InvalidArity("constructors", "0", 1), statusFor("invalid_arity")?.let(::reasonOf))

            module.markContentRoot(root, ContentRootKind.PRODUCTION_RESOURCE)
            assertNull(statusFor("live_rule"))
            assertNull(statusFor("invalid_arity"))
        }
    }

    fun testSettingTurnsIconsAndHighlightsOffAndOnWithoutSourceEdit() {
        configureRuleFile()
        val configurable = ArchUnitLensConfigurable()
        try {
            assertEquals(RULE_FIELDS, statusMarkers().size)
            assertEquals(CALL_HIGHLIGHTS, callHighlights().size)
            val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
            assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
            val sourceStamp = myFixture.file.modificationStamp
            val component = configurable.createComponent() as JPanel
            val ruleFileStatus = component.components.filterIsInstance<JCheckBox>().single {
                it.text == ArchUnitLensBundle.message("settings.ruleFiles.showStatus")
            }
            assertTrue(ruleFileStatus.isSelected)

            ruleFileStatus.isSelected = false
            assertTrue(configurable.isModified)
            configurable.apply()

            assertFalse(service<ArchUnitLensSettings>().state.showRuleStatusInRuleFiles)
            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertTrue(statusMarkers().isEmpty())
            assertTrue(callHighlights().isEmpty())
            assertEquals(sourceStamp, myFixture.file.modificationStamp)

            ruleFileStatus.isSelected = true
            configurable.apply()

            assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
            assertEquals(RULE_FIELDS, statusMarkers().size)
            assertEquals(CALL_HIGHLIGHTS, callHighlights().size)
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testGutterIconNavigationTargetsTheRuleInTheOverview() {
        val file = configureRuleFile()
        val discoveries = discoveries()

        statusMarkers().forEach { (ruleName, marker) ->
            val key = (marker.navigationHandler as ShowRuleInOverviewNavigationHandler).key
            assertEquals(RuleOverviewSelectionKey(file.url, RuleId("ArchitectureRules", RuleMemberKind.FIELD, ruleName)), key)
            assertEquals(file, discoveries.getValue(ruleName).descriptor.sourcePointer.virtualFile)
        }
    }

    fun testFirstHighlightingShowsTheStatusOfTheCurrentScanWithoutTheInspection() {
        // No scan has run and no inspection is enabled: the marker pass runs the scan the inspection would share.
        configureRuleFile()

        val markers = statusMarkers()

        assertEquals(RULE_FIELDS, markers.size)
        assertEquals(RULE_FIELDS, project.service<ArchRuleProjectService>().scanMetrics().archRuleSources)
        assertSame(AllIcons.General.InspectionsOK, markers.getValue("live_rule").icon)
        assertSame(AllIcons.General.InspectionsPause, markers.getValue("unsupported_argument_first_call").icon)
    }

    fun testWithTheSettingOffTheMarkerPassStartsNoScan() {
        service<ArchUnitLensSettings>().update { it.showRuleStatusInRuleFiles = false }
        configureRuleFile()
        val metricsBefore = project.service<ArchRuleProjectService>().scanMetrics()

        assertTrue(statusMarkers().isEmpty())

        assertSame(metricsBefore, project.service<ArchRuleProjectService>().scanMetrics())
        // Positive control: with the setting on, the same highlighting runs the scan.
        service<ArchUnitLensSettings>().update { it.showRuleStatusInRuleFiles = true }
        assertEquals(RULE_FIELDS, statusMarkers().size)
        assertNotSame(metricsBefore, project.service<ArchRuleProjectService>().scanMetrics())
    }

    fun testScopeChangedInTheTestClassFileShowsInTheNextHighlightingOfTheRuleFile() {
        myFixture.addFileToProject(
            "com/tngtech/archunit/junit/AnalyzeClasses.java",
            "package com.tngtech.archunit.junit; public @interface AnalyzeClasses { String[] packages() default {}; }",
        )
        val subTest = myFixture.addFileToProject("com/example/SubTest.java", subTestSource("com.example.sub"))
        val file = myFixture.addFileToProject(
            "com/example/ArchitectureRules.java",
            "package com.example;\n" + ruleFileRunOnlyBySubTest(),
        )
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        assertTooltipScope(statusMarkers().getValue("live_rule"), "com.example.sub")

        val document = PsiDocumentManager.getInstance(project).getDocument(subTest) ?: error("Expected SubTest document")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(subTestSource("com.example.other"))
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }

        assertTooltipScope(statusMarkers().getValue("live_rule"), "com.example.other")
    }

    /**
     * An edit in another file that gives the rule its only test class makes the marker live in the next highlighting of
     * the rule file, and removing that annotation makes it execution path unconfirmed again.
     */
    /**
     * The marker reads the project scan without a restart of its own, so it relies on the daemon marking the open rule
     * file dirty when another file changes the status of its rules. This pins that platform behavior: after each
     * status-changing edit in another file (a subclass with `@AnalyzeClasses` added, its annotation removed, the file
     * deleted) the next highlighting of the rule file runs its slow line marker pass, which collects the marker and
     * which the daemon skips while the file is clean; before each such edit the rule file is highlighted and asserted
     * clean, so a dirty scope left by an earlier step cannot satisfy the assertion, and a highlighting without an edit
     * is asserted to skip the pass.
     *
     * The test asserts the pass run, not the file status map right after the edit (#331). For an edit inside another
     * file, `PsiChangeHandler` only queues the changed PSI when the document is committed and marks the other files
     * dirty (`FileStatusMap.markAllFilesDirty` for a change outside a code block) in a pooled-thread alarm, so a read
     * of the map right after the write command can come first. Every highlighting session handles that queue before it
     * creates its passes: in the IDE, `DaemonCodeAnalyzerImpl` flushes it in the read action that creates the passes of
     * an editor, and the daemon restarts after every write action; in tests, the highlighting waits for the queue
     * first. So the open rule file is dirty when its passes are created, as for the platform's own highlighting of other
     * open files, and the marker does not stay on its old state.
     *
     * The control is an edit inside a method body of an unrelated class, which cannot change a status: only that is
     * asserted. Whether the daemon leaves the rule file clean after it is not asserted, because it was clean when the
     * test ran alone and dirty when it ran in the whole suite.
     */
    fun testDaemonMarksTheOpenRuleFileDirtyWhenAnotherFileChangesTheStatusOfItsRules() {
        val slowLineMarkerPass = SlowLineMarkerPassRuns()
        LineMarkerProviders.getInstance().addExplicitExtension(JavaLanguage.INSTANCE, slowLineMarkerPass, testRootDisposable)
        myFixture.addFileToProject(
            "com/tngtech/archunit/junit/AnalyzeClasses.java",
            "package com.tngtech.archunit.junit; public @interface AnalyzeClasses { String[] packages() default {}; }",
        )
        val unrelated = myFixture.addFileToProject("com/example/Unrelated.java", "package com.example; class Unrelated { void run() { int x = 1; } }")
        val file = myFixture.addFileToProject("com/example/ArchitectureRules.java", "package com.example;\n" + ruleFileRunOnlyBySubTest())
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        assertTrue("the first highlighting runs the pass", slowLineMarkerPass.ranDuring { assertUnconfirmedMarker(statusMarkers().getValue("live_rule")) })
        assertNull("highlighted rule file is clean", ruleFileDirtyScope())
        assertFalse("a highlighting without an edit skips the pass", slowLineMarkerPass.ranDuring { myFixture.doHighlighting() })

        unrelated.replaceText("package com.example; class Unrelated { void run() { int x = 2; } }")
        assertTrue(project.service<ArchRuleProjectService>().discoveries().single { it.ruleName == "live_rule" }.executionPathUnconfirmed)
        assertUnconfirmedMarker(statusMarkers().getValue("live_rule"))
        assertNull(ruleFileDirtyScope())

        val subTest = myFixture.addFileToProject("com/example/SubTest.java", subTestSource("com.example.sub"))
        assertTrue("a new test class marks the rule file dirty", slowLineMarkerPass.ranDuring { myFixture.doHighlighting() })
        assertSame(AllIcons.General.InspectionsOK, statusMarkers().getValue("live_rule").icon)
        assertNull(ruleFileDirtyScope())

        subTest.replaceText("package com.example; public class SubTest extends ArchitectureRules {}")
        assertTrue("removing the annotation marks the rule file dirty", slowLineMarkerPass.ranDuring { myFixture.doHighlighting() })
        assertUnconfirmedMarker(statusMarkers().getValue("live_rule"))

        subTest.replaceText(subTestSource("com.example.sub"))
        assertSame(AllIcons.General.InspectionsOK, statusMarkers().getValue("live_rule").icon)
        assertNull(ruleFileDirtyScope())
        WriteCommandAction.runWriteCommandAction(project) { subTest.delete() }
        assertTrue("deleting the test class marks the rule file dirty", slowLineMarkerPass.ranDuring { myFixture.doHighlighting() })
        assertUnconfirmedMarker(statusMarkers().getValue("live_rule"))
    }

    /**
     * The scope of the open rule file that the line marker pass still has to highlight, `null` when it is clean. Read
     * it only right after a highlighting: after an edit, the daemon can mark the file dirty later (see
     * [testDaemonMarksTheOpenRuleFileDirtyWhenAnotherFileChangesTheStatusOfItsRules]).
     */
    private fun ruleFileDirtyScope() = FileStatusMap.getDirtyTextRange(myFixture.editor.document, myFixture.file, Pass.LINE_MARKERS)

    fun testTestClassAnnotationAddedAndRemovedInAnotherFileTogglesTheMarkerBetweenUnconfirmedAndLive() {
        myFixture.addFileToProject(
            "com/tngtech/archunit/junit/AnalyzeClasses.java",
            "package com.tngtech.archunit.junit; public @interface AnalyzeClasses { String[] packages() default {}; }",
        )
        val withoutAnnotation = "package com.example; public class SubTest extends ArchitectureRules {}"
        val subTest = myFixture.addFileToProject("com/example/SubTest.java", withoutAnnotation)
        val file = myFixture.addFileToProject("com/example/ArchitectureRules.java", "package com.example;\n" + ruleFileRunOnlyBySubTest())
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        assertUnconfirmedMarker(statusMarkers().getValue("live_rule"))

        subTest.replaceText(subTestSource("com.example.sub"))
        val live = statusMarkers().getValue("live_rule")
        assertSame(AllIcons.General.InspectionsOK, live.icon)
        assertTooltipScope(live, "com.example.sub")

        subTest.replaceText(withoutAnnotation)
        assertUnconfirmedMarker(statusMarkers().getValue("live_rule"))
    }

    fun testMarkerStatusAndScopeComeFromTheTestClassesThatRunTheRule() {
        myFixture.addFileToProject(
            "com/tngtech/archunit/junit/AnalyzeClasses.java",
            "package com.tngtech.archunit.junit; public @interface AnalyzeClasses { String[] packages() default {}; }",
        )
        myFixture.addFileToProject("com/example/SubTest.java", subTestSource("com.example.sub"))
        val file = myFixture.addFileToProject(
            "com/example/ArchitectureRules.java",
            "package com.example;\n" + ruleFileRunOnlyBySubTest(),
        )
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        assertTooltipScope(statusMarkers().getValue("live_rule"), "com.example.sub")
    }

    private fun configureRuleFile(): VirtualFile {
        val file = myFixture.addFileToProject("src/test/java/ArchitectureRules.java", testData("ruleFileStatus/ArchitectureRules.java"))
        myFixture.configureFromExistingVirtualFile(file.virtualFile)
        return file.virtualFile
    }

    private fun discoveries(): Map<String, DiscoveredArchRule> = ArchRuleSourceFinder.findInFile(myFixture.file)
        .mapNotNull(ArchRuleParser::discover)
        .associateBy { it.ruleName }

    private fun reasonOf(discovery: DiscoveredArchRule): UnsupportedReason? = (discovery.descriptor.supportStatus as? SupportStatus.Unsupported)?.reason

    private fun statusMarkers(): Map<String, LineMarkerInfo<*>> {
        myFixture.doHighlighting()
        // The markup model instead of DaemonCodeAnalyzerImpl.getLineMarkers, which IntelliJ IDEA 2026.3 removed.
        return DocumentMarkupModel.forDocument(myFixture.editor.document, project, true).allHighlighters
            .mapNotNull { (it.gutterIconRenderer as? LineMarkerInfo.LineMarkerGutterIconRenderer<*>)?.lineMarkerInfo }
            .filter { it.navigationHandler is ShowRuleInOverviewNavigationHandler }
            .associateBy { it.element!!.text }
    }

    /** The shared rule file without the `@AnalyzeClasses` of its own class, so only `SubTest` runs its rules. */
    private fun ruleFileRunOnlyBySubTest(): String = testData("ruleFileStatus/ArchitectureRules.java")
        .replace("@com.tngtech.archunit.junit.AnalyzeClasses(packages = \"\") ", "")

    private fun subTestSource(scope: String): String = "package com.example; @com.tngtech.archunit.junit.AnalyzeClasses(packages = \"$scope\") public class SubTest extends ArchitectureRules {}"

    private fun assertUnconfirmedMarker(marker: LineMarkerInfo<*>) {
        assertSame(AllIcons.General.InspectionsPause, marker.icon)
        val tooltip = marker.lineMarkerTooltip.orEmpty()
        assertTrue(tooltip, tooltip.contains(HtmlChunk.text(ArchUnitLensBundle.message("ruleFile.marker.unconfirmed")).toString()))
        assertFalse(tooltip, tooltip.contains(HtmlChunk.text(ArchUnitLensBundle.message("ruleFile.marker.live")).toString()))
    }

    private fun PsiFile.replaceText(text: String) {
        val document = PsiDocumentManager.getInstance(project).getDocument(this) ?: error("Expected document for $name")
        WriteCommandAction.runWriteCommandAction(project) {
            document.setText(text)
            PsiDocumentManager.getInstance(project).commitDocument(document)
        }
    }

    private fun assertTooltipScope(
        marker: LineMarkerInfo<*>,
        packageName: String,
    ) {
        val scope = ArchUnitLensBundle.message("overview.scope", ArchUnitLensBundle.message("overview.scope.packages", packageName))
        assertTrue(marker.lineMarkerTooltip, marker.lineMarkerTooltip.orEmpty().contains(HtmlChunk.text(scope).toString()))
    }

    private fun callHighlights(): List<HighlightInfo> {
        val prefix = ArchUnitLensBundle.message("ruleFile.call.unevaluated", "")
        return myFixture.doHighlighting().filter { it.description?.startsWith(prefix) == true }
    }

    private fun highlightedCalls(): List<String> {
        val text = myFixture.editor.document.text
        return callHighlights().map { text.substring(it.startOffset, it.endOffset) }
    }

    private fun testData(path: String): String = Path.of("src/test/testData", path).toFile().readText()
}

private const val RULE_FIELDS = 9
private const val CALL_HIGHLIGHTS = 8

/** Counts the runs of the slow line marker pass, which collects the rule status markers and which the daemon skips for a clean file. */
private class SlowLineMarkerPassRuns : LineMarkerProvider {
    private val runs = AtomicInteger()

    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? = null

    override fun collectSlowLineMarkers(
        elements: List<PsiElement>,
        result: MutableCollection<in LineMarkerInfo<*>>,
    ) {
        runs.incrementAndGet()
    }

    fun ranDuring(highlighting: () -> Unit): Boolean {
        runs.set(0)
        highlighting()
        return runs.get() > 0
    }
}
