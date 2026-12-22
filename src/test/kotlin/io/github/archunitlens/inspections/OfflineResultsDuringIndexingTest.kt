package io.github.archunitlens.inspections

import com.intellij.codeInspection.InspectionManager
import com.intellij.codeInspection.ProblemsHolder
import com.intellij.psi.PsiJavaFile
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.DumbModeTestUtils
import io.github.archunitlens.testing.testData

/** The inspection that the offline results viewer reruns while the IDE indexes. */
class OfflineResultsDuringIndexingTest : ArchRuleInspectionTestCase() {
    fun testOfflineResultsViewerRerunDuringIndexingReportsNothingWithStaleRuleCache() {
        addArchitectureRulesFixture("controllerSuffix")
        val file = myFixture.configureByText(
            "OrderHandler.java",
            "package com.example.controller; class OrderHandler {}",
        ) as PsiJavaFile
        assertEquals(1, warningDescriptions().size)

        addArchitectureRules(testData("javaSources/offlineResults/MoreArchitectureRules.java"), "MoreArchitectureRules.java")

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
}
