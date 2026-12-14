package io.github.archunitlens.settings

import com.intellij.util.xmlb.SkipDefaultsSerializationFilter
import com.intellij.util.xmlb.XmlSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * Pins that the project values survive the platform's XML state serialization of `.idea/archUnitLens.xml`. Fields are
 * enumerated reflectively, so a newly added field is round-tripped with a non-default value without editing this test.
 */
class ArchUnitLensProjectSettingsStateSerializationTest {
    @Test
    fun nonDefaultValuesOfEveryFieldSurviveXmlRoundTrip() {
        val original = nonDefaultState()
        val defaults = ArchUnitLensProjectSettingsState()
        stateFields().forEach { field ->
            assertNotEquals(
                "Sample for ${field.name} must differ from its default so the round trip is meaningful",
                field.get(defaults),
                field.get(original),
            )
        }

        val element = XmlSerializer.serialize(original)
        val restored = XmlSerializer.deserialize(element, ArchUnitLensProjectSettingsState::class.java)

        assertEquals(snapshot(original), snapshot(restored))
    }

    @Test
    fun defaultStateWritesNothingAndRoundTripsToDefaults() {
        val defaults = ArchUnitLensProjectSettingsState()

        assertTrue(XmlSerializer.serialize(defaults, SkipDefaultsSerializationFilter()).children.isEmpty())
        val restored = XmlSerializer.deserialize(XmlSerializer.serialize(defaults), ArchUnitLensProjectSettingsState::class.java)
        assertEquals(snapshot(defaults), snapshot(restored))
    }

    @Test
    fun defaultsAreTheApplicationDefaultsWithProjectValuesOff() {
        val project = ArchUnitLensProjectSettingsState()
        val application = ArchUnitLensSettingsState()

        val projectRuleValues = listOf(
            project.classNamingRulesEnabled,
            project.dependencyRulesEnabled,
            project.annotationRulesEnabled,
            project.interfaceRulesEnabled,
            project.memberDeclarationRulesEnabled,
            project.excludedPathFragments,
        )

        assertEquals(false, project.useProjectSettings)
        assertEquals(application.ruleValues(), projectRuleValues)
    }

    private fun nonDefaultState(): ArchUnitLensProjectSettingsState {
        val state = ArchUnitLensProjectSettingsState()
        stateFields().forEach { field ->
            field.set(
                state,
                when (field.type) {
                    Boolean::class.javaPrimitiveType -> !field.getBoolean(state)
                    String::class.java -> "non-default/${field.name}"
                    else -> error("Add a non-default sample for project settings field ${field.name}: ${field.type.name}")
                },
            )
        }
        return state
    }

    private fun snapshot(state: ArchUnitLensProjectSettingsState): Map<String, Any?> = stateFields().associate { it.name to it.get(state) }

    private fun stateFields(): List<Field> = ArchUnitLensProjectSettingsState::class.java.declaredFields
        .filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }
        .onEach { it.isAccessible = true }
        .also { assertTrue("Project settings state exposes no fields", it.isNotEmpty()) }
}
