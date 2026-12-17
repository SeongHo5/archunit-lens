package io.github.archunitlens.settings

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.State
import com.intellij.openapi.components.service
import com.intellij.openapi.util.JDOMUtil
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.xmlb.SkipDefaultsSerializationFilter
import com.intellij.util.xmlb.XmlSerializer
import io.github.archunitlens.rules.ScanExclusions
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import java.awt.Component
import java.awt.Container
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.JTextField

class ArchUnitLensSettingsTest : BasePlatformTestCase() {
    private val settings: ArchUnitLensSettings get() = service()

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
    }

    fun testApplicationSettingsStorageDisablesRoaming() {
        val state = ArchUnitLensSettings::class.java.getAnnotation(State::class.java)

        assertEquals(RoamingType.DISABLED, state.storages.single().roamingType)
    }

    fun testConfigurableDoesNotRetainApplicationSettingsService() {
        assertFalse(
            ArchUnitLensConfigurable::class.java.declaredFields.any {
                ArchUnitLensSettings::class.java.isAssignableFrom(it.type)
            },
        )
    }

    fun testConfigurableReadsSettingsWithoutRetainingTheService() {
        service<ArchUnitLensSettings>().loadState(ArchUnitLensSettingsState())
        val configurable = ArchUnitLensConfigurable()

        configurable.createComponent()

        assertFalse(configurable.isModified())
        configurable.disposeUIResources()
    }

    fun testDefaultsPreserveCurrentBehavior() {
        val settings = service<ArchUnitLensSettings>()
        settings.loadState(ArchUnitLensSettingsState())
        val state = settings.state

        assertTrue(state.classNamingRulesEnabled)
        assertTrue(state.dependencyRulesEnabled)
        assertTrue(state.annotationRulesEnabled)
        assertTrue(state.interfaceRulesEnabled)
        assertTrue(state.memberDeclarationRulesEnabled)
        assertTrue(state.showSupportedRulesInOverview)
        assertTrue(state.showUnsupportedRulesInOverview)
        assertTrue(state.showUnconfirmedRulesInOverview)
        assertTrue(state.showDiagnosticsInOverview)
        assertTrue(state.showRuleStatusInRuleFiles)
        assertTrue(state.showEvaluationStatusBanner)
        assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, state.excludedPathFragments)
        assertEquals("generated", DEFAULT_EXCLUDED_PATH_FRAGMENTS)
    }

    fun testStoredLegacyExclusionDefaultMigratesToCurrentDefault() {
        settings.loadState(storedState("""<option name="excludedPathFragments" value="build/generated,generated" />"""))

        assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, settings.state.excludedPathFragments)
        assertNull(persistedExcludedPathFragments(settings.state))

        settings.loadState(storedState("""<option name="excludedPathFragments" value="build/generated,generated,gen" />"""))

        assertEquals("build/generated,generated,gen", settings.state.excludedPathFragments)
        assertEquals("build/generated,generated,gen", persistedExcludedPathFragments(settings.state))
    }

    fun testStorageWithoutExclusionValueLoadsCurrentDefault() {
        // Settings saved while the legacy default was active omit the exclusion option, like any default value.
        settings.loadState(storedState("""<option name="showDiagnosticsInOverview" value="false" />"""))

        assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, settings.state.excludedPathFragments)
        assertFalse(settings.state.showDiagnosticsInOverview)
    }

    fun testStoredMetricsLoggingOptionOfEarlierVersionsIsIgnoredAndOtherValuesAreKept() {
        val otherOptions = mapOf(
            "classNamingRulesEnabled" to "false",
            "dependencyRulesEnabled" to "false",
            "annotationRulesEnabled" to "false",
            "interfaceRulesEnabled" to "false",
            "memberDeclarationRulesEnabled" to "false",
            "showSupportedRulesInOverview" to "false",
            "showUnsupportedRulesInOverview" to "false",
            "showUnconfirmedRulesInOverview" to "false",
            "showDiagnosticsInOverview" to "false",
            "excludedPathFragments" to "gen,build/out",
            "showRuleStatusInRuleFiles" to "false",
            "showEvaluationStatusBanner" to "false",
        )
        listOf("true", "false").forEach { storedValue ->
            settings.loadState(ArchUnitLensSettingsState())
            val stored = otherOptions + ("metricsLoggingEnabled" to storedValue)

            settings.loadState(
                storedState(stored.entries.joinToString("") { (name, value) -> """<option name="$name" value="$value" />""" }),
            )

            assertEquals("Stored metricsLoggingEnabled=$storedValue", otherOptions, persistedOptions(settings.state))
        }
    }

    fun testStoredCustomExclusionIsKeptAndMatchedByDirectorySegment() {
        settings.loadState(storedState("""<option name="excludedPathFragments" value="build/generated,gen" />"""))

        assertEquals("build/generated,gen", settings.state.excludedPathFragments)
        assertEquals("build/generated,gen", persistedExcludedPathFragments(settings.state))
        val exclusions = ScanExclusions.parse(settings.state.excludedPathFragments)
        assertTrue(exclusions.excludes(listOf("module", "build", "generated", "sources")))
        assertTrue(exclusions.excludes(listOf("src", "gen", "com")))
        assertFalse(exclusions.excludes(listOf("src", "generated", "com")))
        assertFalse(exclusions.excludes(listOf("src", "gen-src", "com")))
    }

    fun testApplyWithSurroundingWhitespaceInExclusionPathsLeavesConfigurableUnmodified() {
        settings.loadState(ArchUnitLensSettingsState())
        val configurable = ArchUnitLensConfigurable()
        val field = configurable.createComponent().exclusionPathsField()
        try {
            field.text = "generated,gen"
            assertTrue(configurable.isModified())

            field.text = "  generated,gen \t"
            assertTrue(configurable.isModified())
            configurable.apply()

            assertEquals("generated,gen", settings.state.excludedPathFragments)
            assertFalse(configurable.isModified())

            field.text = "generated,gen  "
            assertFalse(configurable.isModified())
        } finally {
            configurable.disposeUIResources()
        }
    }

    fun testLoadStateWithDifferentInspectionPreferencePublishesSettingsChanged() {
        settings.loadState(ArchUnitLensSettingsState())
        val published = subscribeToSettingsChanges()

        settings.loadState(ArchUnitLensSettingsState().also { it.dependencyRulesEnabled = false })

        assertEquals(1, published.get())
        assertFalse(settings.state.dependencyRulesEnabled)
    }

    fun testLoadStateWithDifferentExclusionOrOverviewPreferencePublishesSettingsChanged() {
        settings.loadState(ArchUnitLensSettingsState())
        val published = subscribeToSettingsChanges()

        settings.loadState(ArchUnitLensSettingsState().also { it.excludedPathFragments = "gen" })
        assertEquals(1, published.get())

        settings.loadState(
            ArchUnitLensSettingsState().also {
                it.excludedPathFragments = "gen"
                it.showDiagnosticsInOverview = false
            },
        )
        assertEquals(2, published.get())
    }

    fun testLoadStateWithEqualStateDoesNotPublishSettingsChanged() {
        settings.loadState(ArchUnitLensSettingsState().also { it.annotationRulesEnabled = false })
        val published = subscribeToSettingsChanges()

        settings.loadState(ArchUnitLensSettingsState().also { it.annotationRulesEnabled = false })
        assertEquals(0, published.get())

        settings.loadState(
            ArchUnitLensSettingsState().also {
                it.annotationRulesEnabled = false
                it.dependencyRulesEnabled = false
            },
        )
        assertEquals(1, published.get())
    }

    fun testLoadStateWithOnlyRuleFileStatusChangeDoesNotPublishSettingsChanged() {
        settings.loadState(ArchUnitLensSettingsState())
        val published = subscribeToSettingsChanges()

        settings.loadState(ArchUnitLensSettingsState().also { it.showRuleStatusInRuleFiles = false })
        assertEquals(0, published.get())

        settings.loadState(ArchUnitLensSettingsState().also { it.interfaceRulesEnabled = false })
        assertEquals(1, published.get())
    }

    fun testRuleFileStatusChangeRestartsEditorAnalysisWithoutPublishingSettingsChanged() {
        settings.loadState(ArchUnitLensSettingsState())
        myFixture.configureByText("Plain.java", "class Plain {}")
        myFixture.doHighlighting()
        val daemon = DaemonCodeAnalyzer.getInstance(project) as DaemonCodeAnalyzerImpl
        assertTrue(daemon.isAllAnalysisFinished(myFixture.file))

        settings.loadState(ArchUnitLensSettingsState().also { it.showDiagnosticsInOverview = false })
        assertTrue(daemon.isAllAnalysisFinished(myFixture.file))
        val published = subscribeToSettingsChanges()

        settings.loadState(
            ArchUnitLensSettingsState().also {
                it.showDiagnosticsInOverview = false
                it.showRuleStatusInRuleFiles = false
            },
        )
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(0, published.get())

        myFixture.doHighlighting()
        settings.update { it.showRuleStatusInRuleFiles = true }
        assertFalse(daemon.isAllAnalysisFinished(myFixture.file))
        assertEquals(0, published.get())
    }

    fun testLoadStateBeforeInitializationDoesNotPublishSettingsChanged() {
        val settings = ArchUnitLensSettings()
        val published = subscribeToSettingsChanges()

        settings.loadState(ArchUnitLensSettingsState().also { it.dependencyRulesEnabled = false })
        assertEquals(0, published.get())

        settings.initializeComponent()
        settings.loadState(ArchUnitLensSettingsState().also { it.dependencyRulesEnabled = false })
        assertEquals(0, published.get())

        settings.loadState(ArchUnitLensSettingsState())
        assertEquals(1, published.get())
    }

    fun testLoadStateTrimsStoredExclusionPaths() {
        settings.loadState(storedState("""<option name="excludedPathFragments" value="  gen,src " />"""))

        assertEquals("gen,src", settings.state.excludedPathFragments)
    }

    fun testLoadStateOffTheEdtPublishesOnTheEdt() {
        settings.loadState(ArchUnitLensSettingsState())
        val threads = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        ApplicationManager.getApplication().messageBus.connect(testRootDisposable).subscribe(
            ARCH_UNIT_LENS_SETTINGS_CHANGED,
            ArchUnitLensSettingsListener { threads += ApplicationManager.getApplication().isDispatchThread },
        )

        ApplicationManager.getApplication().executeOnPooledThread {
            settings.loadState(ArchUnitLensSettingsState().also { it.classNamingRulesEnabled = false })
        }.get(10, TimeUnit.SECONDS)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(listOf(true), threads.toList())
    }

    private fun subscribeToSettingsChanges(): AtomicInteger {
        val published = AtomicInteger()
        ApplicationManager.getApplication().messageBus.connect(testRootDisposable).subscribe(
            ARCH_UNIT_LENS_SETTINGS_CHANGED,
            ArchUnitLensSettingsListener { published.incrementAndGet() },
        )
        return published
    }

    private fun Component.exclusionPathsField(): JTextField = allComponents().filterIsInstance<JTextField>().single()

    private fun Component.allComponents(): List<Component> = listOf(this) + ((this as? Container)?.components?.flatMap { it.allComponents() } ?: emptyList())

    /** Deserializes the component element of `archUnitLens.xml` the way the platform does before calling `loadState`. */
    private fun storedState(options: String): ArchUnitLensSettingsState = XmlSerializer.deserialize(
        JDOMUtil.load("""<component name="ArchUnitLensSettings">$options</component>"""),
        ArchUnitLensSettingsState::class.java,
    )

    /** Returns the options the platform writes back on the next save, which omits values equal to the default. */
    private fun persistedOptions(state: ArchUnitLensSettingsState): Map<String, String> = XmlSerializer
        .serialize(state, SkipDefaultsSerializationFilter())
        .getChildren("option")
        .associate { it.getAttributeValue("name") to it.getAttributeValue("value") }

    /** Returns the exclusion value the platform would write back, which omits values equal to the default. */
    private fun persistedExcludedPathFragments(state: ArchUnitLensSettingsState): String? = persistedOptions(state)["excludedPathFragments"]
}
