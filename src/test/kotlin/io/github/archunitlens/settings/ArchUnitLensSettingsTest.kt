package io.github.archunitlens.settings

import com.intellij.openapi.components.RoamingType
import com.intellij.openapi.components.State
import com.intellij.openapi.components.service
import com.intellij.openapi.util.JDOMUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.util.xmlb.SkipDefaultsSerializationFilter
import com.intellij.util.xmlb.XmlSerializer
import io.github.archunitlens.rules.ScanExclusions

class ArchUnitLensSettingsTest : BasePlatformTestCase() {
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
        assertTrue(state.showDiagnosticsInOverview)
        assertTrue(state.metricsLoggingEnabled)
        assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, state.excludedPathFragments)
        assertEquals("generated", DEFAULT_EXCLUDED_PATH_FRAGMENTS)
    }

    fun testStoredLegacyExclusionDefaultMigratesToCurrentDefault() {
        withRestoredSettings { settings ->
            settings.loadState(storedState("""<option name="excludedPathFragments" value="build/generated,generated" />"""))

            assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, settings.state.excludedPathFragments)
            assertNull(persistedExcludedPathFragments(settings.state))

            settings.loadState(storedState("""<option name="excludedPathFragments" value="build/generated,generated,gen" />"""))

            assertEquals("build/generated,generated,gen", settings.state.excludedPathFragments)
            assertEquals("build/generated,generated,gen", persistedExcludedPathFragments(settings.state))
        }
    }

    fun testStorageWithoutExclusionValueLoadsCurrentDefault() {
        withRestoredSettings { settings ->
            // Settings saved while the legacy default was active omit the exclusion option, like any default value.
            settings.loadState(storedState("""<option name="metricsLoggingEnabled" value="false" />"""))

            assertEquals(DEFAULT_EXCLUDED_PATH_FRAGMENTS, settings.state.excludedPathFragments)
            assertFalse(settings.state.metricsLoggingEnabled)
        }
    }

    fun testStoredCustomExclusionIsKeptAndMatchedByDirectorySegment() {
        withRestoredSettings { settings ->
            settings.loadState(storedState("""<option name="excludedPathFragments" value="build/generated,gen" />"""))

            assertEquals("build/generated,gen", settings.state.excludedPathFragments)
            assertEquals("build/generated,gen", persistedExcludedPathFragments(settings.state))
            val exclusions = ScanExclusions.parse(settings.state.excludedPathFragments)
            assertTrue(exclusions.excludes(listOf("module", "build", "generated", "sources")))
            assertTrue(exclusions.excludes(listOf("src", "gen", "com")))
            assertFalse(exclusions.excludes(listOf("src", "generated", "com")))
            assertFalse(exclusions.excludes(listOf("src", "gen-src", "com")))
        }
    }

    private fun withRestoredSettings(action: (ArchUnitLensSettings) -> Unit) {
        val settings = service<ArchUnitLensSettings>()
        val original = settings.state
        try {
            action(settings)
        } finally {
            settings.loadState(original)
        }
    }

    /** Deserializes the component element of `archUnitLens.xml` the way the platform does before calling `loadState`. */
    private fun storedState(options: String): ArchUnitLensSettingsState = XmlSerializer.deserialize(
        JDOMUtil.load("""<component name="ArchUnitLensSettings">$options</component>"""),
        ArchUnitLensSettingsState::class.java,
    )

    /** Returns the exclusion value the platform would write back, which omits values equal to the default. */
    private fun persistedExcludedPathFragments(state: ArchUnitLensSettingsState): String? = XmlSerializer
        .serialize(state, SkipDefaultsSerializationFilter())
        .getChildren("option")
        .singleOrNull { it.getAttributeValue("name") == "excludedPathFragments" }
        ?.getAttributeValue("value")
}
