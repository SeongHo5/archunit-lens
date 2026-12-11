package io.github.archunitlens.settings

import com.intellij.util.xmlb.XmlSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * Pins that persisted settings survive the platform's XML state serialization. Fields are enumerated
 * reflectively, so a newly added field is round-tripped with a non-default value without editing this test, and
 * a field the serializer drops (for example one marked transient) fails the comparison.
 */
class ArchUnitLensSettingsStateSerializationTest {
    @Test
    fun nonDefaultValuesOfEveryFieldSurviveXmlRoundTrip() {
        val original = nonDefaultState()
        val fields = stateFields()
        val defaults = ArchUnitLensSettingsState()
        fields.forEach { field ->
            assertNotEquals(
                "Sample for ${field.name} must differ from its default so the round trip is meaningful",
                field.get(defaults),
                field.get(original),
            )
        }

        val element = XmlSerializer.serialize(original)
        val restored = XmlSerializer.deserialize(element, ArchUnitLensSettingsState::class.java)

        assertEquals(snapshot(original), snapshot(restored))
    }

    @Test
    fun defaultStateRoundTripsToDefaults() {
        val element = XmlSerializer.serialize(ArchUnitLensSettingsState())
        val restored = XmlSerializer.deserialize(element, ArchUnitLensSettingsState::class.java)

        assertEquals(snapshot(ArchUnitLensSettingsState()), snapshot(restored))
    }

    private fun nonDefaultState(): ArchUnitLensSettingsState {
        val state = ArchUnitLensSettingsState()
        stateFields().forEach { field ->
            field.set(
                state,
                when (field.type) {
                    Boolean::class.javaPrimitiveType -> !field.getBoolean(state)
                    String::class.java -> "non-default/${field.name}"
                    else -> error("Add a non-default sample for settings field ${field.name}: ${field.type.name}")
                },
            )
        }
        return state
    }

    private fun snapshot(state: ArchUnitLensSettingsState): Map<String, Any?> = stateFields().associate { it.name to it.get(state) }

    private fun stateFields(): List<Field> = ArchUnitLensSettingsState::class.java.declaredFields
        .filterNot { Modifier.isStatic(it.modifiers) || it.isSynthetic }
        .onEach { it.isAccessible = true }
        .also { assertTrue("Settings state exposes no fields", it.isNotEmpty()) }
}
