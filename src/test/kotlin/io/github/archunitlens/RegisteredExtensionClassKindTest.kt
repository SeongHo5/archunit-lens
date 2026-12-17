package io.github.archunitlens

import io.github.archunitlens.inspections.ArchUnitLensInspection
import junit.framework.TestCase
import org.w3c.dom.Element
import java.lang.reflect.Modifier
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Enforces that every plugin class named in the plugin descriptor is a Kotlin `class`, not an `object`
 * (`.codex/rules/intellij-plugin-contract.md`). The classes come from the descriptor on the test classpath, the one the
 * platform loads, so a new registration is covered without changing this test.
 */
class RegisteredExtensionClassKindTest : TestCase() {
    fun testDescriptorRegistersNoKotlinObject() {
        val registered = pluginClassesNamedInDescriptor()
        assertTrue(
            "the descriptor lookup must find the registered inspection, found ${registered.map { it.name }}",
            ArchUnitLensInspection::class.java in registered,
        )

        val objects = registered.filter { it.isKotlinObject() }.map { it.name }
        assertTrue(
            "plugin.xml registers Kotlin object declarations $objects; register a Kotlin class instead, because the " +
                "platform owns extension instances and an object keeps a static instance alive across plugin unload",
            objects.isEmpty(),
        )
    }

    private fun pluginClassesNamedInDescriptor(): Set<Class<*>> {
        val loader = javaClass.classLoader
        val descriptors = loader.getResources("META-INF/plugin.xml").toList()
            .map { url -> url.openStream().use { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it) } }
            .filter { document -> document.getElementsByTagName("id").item(0)?.textContent?.trim() == PLUGIN_ID }
        assertFalse("plugin.xml of $PLUGIN_ID must be on the test classpath", descriptors.isEmpty())

        val elements = descriptors.flatMap { document ->
            val all = document.getElementsByTagName("*")
            (0 until all.length).map { all.item(it) as Element }
        }
        // Every attribute value that loads as a class of this plugin, so implementationClass, factoryClass, instance,
        // serviceImplementation, listener, and action classes all count; ids that only look like class names do not.
        return elements.asSequence()
            .flatMap { element -> (0 until element.attributes.length).map { element.attributes.item(it).nodeValue } }
            .filter { it.startsWith("$PLUGIN_PACKAGE.") }
            .mapNotNull { name -> runCatching { Class.forName(name, false, loader) }.getOrNull() }
            .toSet()
    }

    /** A Kotlin `object` (including `data object`) compiles to a private constructor and a static `INSTANCE` of itself. */
    private fun Class<*>.isKotlinObject(): Boolean {
        if (!isAnnotationPresent(Metadata::class.java)) return false
        val instance = declaredFields.singleOrNull { it.name == "INSTANCE" } ?: return false
        return Modifier.isStatic(instance.modifiers) &&
            instance.type == this &&
            declaredConstructors.all { Modifier.isPrivate(it.modifiers) }
    }

    private companion object {
        const val PLUGIN_ID = "io.github.archunitlens"
        const val PLUGIN_PACKAGE = "io.github.archunitlens"
    }
}
