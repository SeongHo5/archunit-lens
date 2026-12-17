package io.github.archunitlens.inspections

import com.intellij.codeHighlighting.HighlightDisplayLevel
import com.intellij.codeInspection.LocalInspectionEP
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/**
 * Verifies the `localInspection` registration in `plugin.xml` through the extension point instead of
 * `enableInspections(...)`.
 */
class ArchUnitLensInspectionRegistrationTest : BasePlatformTestCase() {
    fun testLocalInspectionIsRegisteredThroughPluginDescriptor() {
        val registration = LocalInspectionEP.LOCAL_INSPECTION.extensionList.singleOrNull { it.shortName == "ArchUnitLens" }

        assertNotNull("ArchUnitLens localInspection is not registered", registration)
        registration!!
        assertEquals("JAVA", registration.language)
        assertEquals(ArchUnitLensInspection::class.java.name, registration.implementationClass)
        assertInstanceOf(registration.instantiateTool(), ArchUnitLensInspection::class.java)
        assertNotNull(
            "Inspection description resource is not loadable",
            ArchUnitLensInspection::class.java.classLoader.getResource("inspectionDescriptions/${registration.shortName}.html"),
        )
    }

    fun testRuleLintIsRegisteredAsASeparateInspectionEnabledByDefault() {
        val registration = LocalInspectionEP.LOCAL_INSPECTION.extensionList.singleOrNull { it.shortName == "ArchUnitLensRuleLint" }

        assertNotNull("ArchUnitLensRuleLint localInspection is not registered", registration)
        registration!!
        assertEquals("JAVA", registration.language)
        assertTrue(registration.enabledByDefault)
        assertEquals(ArchUnitLensRuleLintInspection::class.java.name, registration.implementationClass)
        assertInstanceOf(registration.instantiateTool(), ArchUnitLensRuleLintInspection::class.java)
        assertNotNull(
            "Inspection description resource is not loadable",
            ArchUnitLensRuleLintInspection::class.java.classLoader.getResource("inspectionDescriptions/${registration.shortName}.html"),
        )
    }

    fun testSuppressionNoticeIsRegisteredAsASeparateWeakWarningEnabledByDefault() {
        val registration = LocalInspectionEP.LOCAL_INSPECTION.extensionList.singleOrNull { it.shortName == "ArchUnitLensSuppression" }

        assertNotNull("ArchUnitLensSuppression localInspection is not registered", registration)
        registration!!
        assertEquals("JAVA", registration.language)
        assertTrue(registration.enabledByDefault)
        assertEquals(HighlightDisplayLevel.WEAK_WARNING.name, registration.level)
        assertEquals(ArchUnitLensSuppressionInspection::class.java.name, registration.implementationClass)
        assertInstanceOf(registration.instantiateTool(), ArchUnitLensSuppressionInspection::class.java)
        assertNotNull(
            "Inspection description resource is not loadable",
            ArchUnitLensSuppressionInspection::class.java.classLoader.getResource("inspectionDescriptions/${registration.shortName}.html"),
        )
    }
}
