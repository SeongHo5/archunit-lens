package io.github.archunitlens

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties
import kotlin.streams.asSequence

/**
 * Pins the consistency of the English and Korean message bundles, the bundle keys referenced from production
 * code and `plugin.xml`, and the inspection description resources.
 */
class ArchUnitLensBundleContractTest {
    private val english = loadBundle("messages/ArchUnitLensBundle.properties")
    private val korean = loadBundle("messages/ArchUnitLensBundle_ko.properties")

    @Test
    fun koreanBundleHasExactlyTheEnglishKeys() {
        val missingInKorean = english.keys - korean.keys
        val extraInKorean = korean.keys - english.keys

        assertTrue(
            "Keys missing from ArchUnitLensBundle_ko.properties: ${missingInKorean.sorted()}",
            missingInKorean.isEmpty(),
        )
        assertTrue(
            "Keys only present in ArchUnitLensBundle_ko.properties: ${extraInKorean.sorted()}",
            extraInKorean.isEmpty(),
        )
    }

    @Test
    fun koreanMessagesUseTheSamePlaceholdersAsEnglish() {
        val mismatches = english.keys.intersect(korean.keys).sorted().mapNotNull { key ->
            val englishPlaceholders = placeholders(english.getValue(key))
            val koreanPlaceholders = placeholders(korean.getValue(key))
            "$key: en=$englishPlaceholders ko=$koreanPlaceholders".takeIf { englishPlaceholders != koreanPlaceholders }
        }

        assertTrue("Placeholder mismatches between bundles: $mismatches", mismatches.isEmpty())
    }

    @Test
    fun keysReferencedFromCodeAndPluginDescriptorExistInEnglishBundle() {
        val missing = referencedKeys() - english.keys

        assertTrue(
            "Bundle keys referenced but not defined in ArchUnitLensBundle.properties: ${missing.sorted()}",
            missing.isEmpty(),
        )
    }

    @Test
    fun everyEnglishKeyIsReferencedFromCodeOrPluginDescriptor() {
        val unused = english.keys - referencedKeys()

        assertTrue("Bundle keys defined but never referenced: ${unused.sorted()}", unused.isEmpty())
    }

    @Test
    fun inspectionDescriptionsExistForDefaultAndKoreanLocales() {
        listOf(
            "inspectionDescriptions/ArchUnitLens.html",
            "inspectionDescriptions/ArchUnitLens_ko.html",
            "inspectionDescriptions/ArchUnitLensRuleLint.html",
            "inspectionDescriptions/ArchUnitLensRuleLint_ko.html",
            "inspectionDescriptions/ArchUnitLensSuppression.html",
            "inspectionDescriptions/ArchUnitLensSuppression_ko.html",
        ).forEach { path ->
            val url = javaClass.classLoader.getResource(path)
            assertNotNull("Missing inspection description resource $path", url)
            assertTrue("Inspection description $path is blank", url!!.readText(StandardCharsets.UTF_8).isNotBlank())
        }
    }

    private fun loadBundle(resource: String): Map<String, String> {
        val stream = checkNotNull(javaClass.classLoader.getResourceAsStream(resource)) { "Missing resource $resource" }
        val properties = Properties()
        stream.reader(StandardCharsets.UTF_8).use(properties::load)
        return properties.stringPropertyNames().associateWith(properties::getProperty)
    }

    private fun placeholders(message: String): Set<String> = PLACEHOLDER.findAll(message).map { it.value }.toSet()

    /**
     * Bundle keys are passed indirectly in places (for example through `indented("overview.status", ...)`), so any
     * string literal in production Kotlin that starts with a bundle key prefix counts as a reference, as does a
     * `%key` attribute value or a `key`/`groupKey` attribute in `plugin.xml`.
     */
    private fun referencedKeys(): Set<String> {
        val prefixes = (english.keys + korean.keys).map { it.substringBefore('.') }.toSet()
        val literal = Regex("\"((?:${prefixes.joinToString("|")})\\.[A-Za-z0-9_.]+)\"")
        val fromKotlin = Files.walk(projectPath("src/main/kotlin")).use { paths ->
            paths.asSequence()
                .filter { it.toString().endsWith(".kt") }
                .flatMap { literal.findAll(Files.readString(it)).map { match -> match.groupValues[1] } }
                .toSet()
        }
        val pluginXml = Files.readString(projectPath("src/main/resources/META-INF/plugin.xml"))
        val fromPluginXml = PLUGIN_XML_KEY_REFERENCE.findAll(pluginXml).map { it.groupValues[2] }.toSet()
        return fromKotlin + fromPluginXml
    }

    private fun projectPath(relative: String): Path = Paths.get(relative).toAbsolutePath()

    private companion object {
        val PLACEHOLDER = Regex("\\{\\d+}")

        /** `%key` attribute values and `key`/`groupKey` attributes that the platform resolves from the plugin bundle. */
        val PLUGIN_XML_KEY_REFERENCE = Regex("(\"%|\\b(?:key|groupKey)=\")([A-Za-z0-9_.]+)\"")
    }
}
