package io.github.archunitlens.rules

import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase

/** Computing the execution graph stops when its progress indicator is canceled, also deep in an inclusion route. */
class ExecutionGraphCancellationTest : BasePlatformTestCase() {
    fun testCancellationDuringAnInclusionRouteStopsTheComputation() {
        val indicator = EmptyProgressIndicator()
        val graph = ExecutionGraph { name ->
            if (name == library(CANCEL_AT)) indicator.cancel()
            chain[name]
        }

        assertThrows(ProcessCanceledException::class.java) {
            ProgressManager.getInstance().runProcess({ graph.compute(listOf(RUNNER)) }, indicator)
        }
    }

    fun testUncanceledComputationFollowsTheWholeRoute() {
        val result = ProgressManager.getInstance().runProcess<ExecutionGraphResult>({ ExecutionGraph(chain::get).compute(listOf(RUNNER)) }, EmptyProgressIndicator())

        val deepest = DeclaredRuleKey(library(DEPTH - 1).fileUrl, RuleId(library(DEPTH - 1).binaryName, RuleMemberKind.FIELD, "rule"))
        assertEquals(DEPTH, result.paths.getValue(deepest).single().inclusions.size)
    }

    /** `Runner` includes `Library0`, which includes `Library1`, and so on; every library declares `rule`. */
    private val chain: Map<ClassRef, ClassFacts> = buildMap {
        put(RUNNER, classFacts(RUNNER, inclusion = library(0), annotations = listOf(ANALYZE_CLASSES)))
        for (index in 0 until DEPTH) {
            val next = library(index + 1).takeIf { index + 1 < DEPTH }
            put(library(index), classFacts(library(index), inclusion = next, rule = "rule"))
        }
    }

    private fun classFacts(
        ref: ClassRef,
        inclusion: ClassRef?,
        rule: String? = null,
        annotations: List<AnnotationFact> = emptyList(),
    ) = ClassFacts(
        ref = ref,
        packageName = "ev",
        isInterface = false,
        superclass = null,
        interfaces = emptyList(),
        annotations = annotations,
        members = listOfNotNull(
            inclusion?.let { MemberFact(RuleMemberKind.FIELD, "next", archIgnored = false, inclusion = InclusionTarget.Resolved(it)) },
            rule?.let { MemberFact(RuleMemberKind.FIELD, it, archIgnored = false, inclusion = null) },
        ),
        archIgnored = false,
        passesOnArchIgnore = false,
        runsWithArchUnitRunner = false,
    )

    private fun library(index: Int) = ClassRef("ev.Library$index", "temp:///src/ev/Library$index.java")

    private companion object {
        val RUNNER = ClassRef("ev.Runner", "temp:///src/ev/Runner.java")
        const val DEPTH = 5
        const val CANCEL_AT = 2
        val ANALYZE_CLASSES = AnnotationFact(
            typeName = ANALYZE_CLASSES_FQN,
            inherited = false,
            lookup = AnalyzeClassesLookup.Found(ScopeTemplate.Fixed(AnalyzeScope.Packages(listOf("ev.target.a")))),
        )
    }
}
