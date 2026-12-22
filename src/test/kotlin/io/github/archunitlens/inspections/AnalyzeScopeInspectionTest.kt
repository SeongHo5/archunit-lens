package io.github.archunitlens.inspections

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiDocumentManager
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.testing.addJdkStubs
import io.github.archunitlens.testing.addTestDataSources
import io.github.archunitlens.testing.testData

/** `@AnalyzeClasses` limits the classes that its rules warn in. */
class AnalyzeScopeInspectionTest : ArchRuleInspectionTestCase() {
    fun testAnalyzeClassesScopePreventsWarningOutsideScope() {
        addArchitectureRules(testData("javaSources/analyzeScope/ArchitectureRules.java"))
        myFixture.addTestDataSources("stubs/springStereotypes")

        configureJavaFixture("OtherPolicy.java", "javaSources/analyzeScope/OtherPolicy.java")

        assertTrue(warningDescriptions().isEmpty())
    }

    fun testAnalyzeClassesResolvedScopesWarnOnlyInsideImportedPackages() {
        myFixture.addJdkStubs("java.lang.String")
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
        myFixture.addJdkStubs("java.lang.String")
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
}
