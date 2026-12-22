package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiFile
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import io.github.archunitlens.testing.addArchUnitEntryPointDeclarations
import io.github.archunitlens.unresolvedSourcePointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue

/**
 * Scale parameters of a generated ArchUnit project.
 *
 * @property ruleFiles number of rule files; each declares [rulesPerFile] `@ArchTest` rules
 * @property rulesPerFile number of rules in every rule file
 * @property targetFiles number of ordinary Java files that inspections visit and that no rule refers to
 * @property referencesPerTarget unrelated references in every target file; one reference is one method call, one
 * constructor call, and one field read that match no rule
 * @property matchingReferencesPerTarget calls in every target file that the generated code-access rules forbid
 */
internal data class SyntheticArchProjectSpec(
    val ruleFiles: Int,
    val rulesPerFile: Int,
    val targetFiles: Int = 0,
    val referencesPerTarget: Int = 0,
    val matchingReferencesPerTarget: Int = 1,
) {
    init {
        require(ruleFiles > 0 && rulesPerFile > 0) { "A synthetic project needs at least one rule" }
        require(targetFiles >= 0 && referencesPerTarget >= 0 && matchingReferencesPerTarget >= 0)
    }

    val totalRules: Int get() = ruleFiles * rulesPerFile
}

/** Rule shapes the generator cycles through; every one is a supported, live class convention with [evidence]. */
internal enum class SyntheticRuleKind(val evidence: ConditionEvidence) {
    CLASS_NAME_SUFFIX(ConditionEvidence.DECLARATION),
    PACKAGE_DEPENDENCY_BAN(ConditionEvidence.DEPENDENCY),
    CLASS_CONVENTION(ConditionEvidence.DECLARATION),
    FORBIDDEN_ANNOTATION(ConditionEvidence.DECLARATION),
    CODE_ACCESS(ConditionEvidence.CODE_ACCESS),
}

/**
 * A generated project whose rules are live, so a workload test cannot pass by measuring metadata-only rules.
 *
 * Rule files are `com/example/rules/Rules<N>.java`; rule `r` of file `f` is named `rule_<f>_<r>` and has kind
 * `SyntheticRuleKind.entries[r % entries.size]`. Each rule class carries `@AnalyzeClasses(packages = "")`, so a test
 * class runs its rules without narrowing them. The files declare only single-type imports, resolved against stubs of
 * `@AnalyzeClasses`, `@ArchTest`, `ArchRule`, the entry points, a marker annotation, a base type, and
 * `java.lang.Throwable`, all at package-matching paths.
 */
internal class SyntheticArchProject(
    val spec: SyntheticArchProjectSpec,
    val ruleFiles: List<PsiFile>,
    val targetFiles: List<PsiFile>,
    /** A Java file with no relation to any rule; an edit to it must not invalidate rule files. */
    val unrelatedJavaFile: PsiFile,
    /** A non-Java file inside the project. */
    val nonJavaFile: PsiFile,
    /** `com.example.targets.BaseType`, the class literal that every class-convention rule refers to. */
    val baseTypeFile: PsiFile,
) {
    val ruleNames: List<String> =
        (0 until spec.ruleFiles).flatMap { file -> (0 until spec.rulesPerFile).map { rule -> ruleName(file, rule) } }

    fun ruleCount(kind: SyntheticRuleKind): Int = spec.ruleFiles * (0 until spec.rulesPerFile).count { kindOf(it) == kind }

    /**
     * Fails unless discovery found every generated rule exactly once, as the kind that generated it, with no
     * metadata-only rule. This keeps a workload assertion from passing on rules that never reached the live path.
     */
    fun assertEveryRuleIsLive(service: ArchRuleProjectService) {
        val discoveries = service.discoveries()
        assertEquals(ruleNames.sorted(), discoveries.map { it.ruleName }.sorted())
        val unsupported = discoveries.filter { it.liveRule == null }.map { it.ruleName }
        assertTrue("${unsupported.size} generated rules did not become live, for example ${unsupported.take(3)}", unsupported.isEmpty())
        discoveries.forEach { discovery ->
            val kind = kindOf(discovery.ruleName.substringAfterLast('_').toInt())
            assertEquals(
                "${discovery.ruleName} should be a ${kind.evidence} class convention, was ${discovery.liveRule}",
                kind.evidence,
                (discovery.liveRule as? ClassConventionRule)?.conditionEvidence,
            )
        }
        val metrics = service.scanMetrics()
        assertEquals(spec.ruleFiles, metrics.archRuleCandidateFiles)
        assertEquals(spec.totalRules, metrics.archRuleSources)
        assertEquals(spec.totalRules, metrics.supportedRules)
        assertEquals(0, metrics.unsupportedRules)
    }

    companion object {
        fun ruleName(
            file: Int,
            rule: Int,
        ): String = "rule_${file}_$rule"

        fun kindOf(rule: Int): SyntheticRuleKind = SyntheticRuleKind.entries[rule % SyntheticRuleKind.entries.size]
    }
}

/** Adds the stubs and the generated files described by [spec] to the fixture project. */
internal fun CodeInsightTestFixture.addSyntheticArchProject(spec: SyntheticArchProjectSpec): SyntheticArchProject {
    val baseTypeFile = addArchUnitStubs()
    val ruleFiles = (0 until spec.ruleFiles).map { index ->
        addFileToProject("com/example/rules/Rules$index.java", syntheticRuleFileSource(index, spec.rulesPerFile))
    }
    val targetFiles = (0 until spec.targetFiles).map { index ->
        addSyntheticTargetFile(index, spec.referencesPerTarget, spec.matchingReferencesPerTarget)
    }
    return SyntheticArchProject(
        spec = spec,
        ruleFiles = ruleFiles,
        targetFiles = targetFiles,
        unrelatedJavaFile = addFileToProject(
            "com/example/unrelated/Unrelated.java",
            "package com.example.unrelated;\n\npublic class Unrelated {\n    void run() {}\n}\n",
        ),
        nonJavaFile = addFileToProject("notes/notes.txt", "notes\n"),
        baseTypeFile = baseTypeFile,
    )
}

/**
 * Adds `com/example/app/Target<index>.java` with [references] unrelated references and [matchingReferences] calls of
 * `Throwable.printStackTrace()`, which the generated code-access rules forbid.
 */
internal fun CodeInsightTestFixture.addSyntheticTargetFile(
    index: Int,
    references: Int,
    matchingReferences: Int,
): PsiFile = addFileToProject(
    "com/example/app/Target$index.java",
    buildString {
        appendLine("package com.example.app;")
        appendLine()
        appendLine("class Target$index {")
        appendLine("    int counter;")
        appendLine()
        appendLine("    void run(java.lang.Throwable failure) {")
        repeat(matchingReferences) { appendLine("        failure.printStackTrace();") }
        repeat(references) {
            appendLine("        helper();")
            appendLine("        new java.lang.Object();")
            appendLine("        counter++;")
        }
        appendLine("    }")
        appendLine()
        appendLine("    void helper() {}")
        appendLine("}")
    },
)

/** Rewrites the document of this file and commits it, as an editor would. */
internal fun PsiFile.editText(transform: (String) -> String) {
    val documentManager = PsiDocumentManager.getInstance(project)
    val document = documentManager.getDocument(this) ?: error("Expected a document for $name")
    WriteCommandAction.runWriteCommandAction(project) {
        document.setText(transform(document.text))
        documentManager.commitDocument(document)
    }
}

/**
 * Runs discovery and returns the metrics of the collection it ran. Fails when discovery returned the previous
 * snapshot, so a "0 parsed files" result cannot come from a collection that never happened.
 */
internal fun ArchRuleProjectService.recollect(): ArchRuleScanMetrics {
    val previous = scanMetrics()
    discoveries()
    return scanMetrics().also { assertNotSame("Expected a new discovery collection", previous, it) }
}

/**
 * Fails when the discoveries the project service serves from its cache differ from those of a service that has
 * collected from scratch. A cached entry reused after an input it was derived from changed shows up as a difference,
 * whatever the reparse counter says.
 *
 * The comparison projects each discovery to values that do not depend on the service instance: rule file path, rule
 * name, the descriptor without its smart pointer, the kind, scope, and reason of the live rule, and the execution paths.
 */
internal fun assertCachedDiscoveriesMatchFreshCollection(project: Project) {
    val cached = project.service<ArchRuleProjectService>().discoveries().map { it.stableProjection() }
    val fresh = ArchRuleProjectService(project).discoveries().map { it.stableProjection() }
    assertEquals(fresh.sortedBy { it.sortKey }, cached.sortedBy { it.sortKey })
}

private data class StableDiscovery(
    val ruleFilePath: String?,
    val ruleName: String,
    val descriptor: RuleDescriptor,
    val liveRuleType: String?,
    val liveRuleScope: AnalyzeScope?,
    val liveRuleReason: String?,
    val executionPaths: List<ExecutionPath>,
    val executionPathUnconfirmed: Boolean,
) {
    val sortKey: String get() = "$ruleFilePath#$ruleName"
}

private val FIXED_POINTER = unresolvedSourcePointer()

private fun DiscoveredArchRule.stableProjection() = StableDiscovery(
    ruleFilePath = descriptor.sourcePointer.virtualFile?.path,
    ruleName = ruleName,
    descriptor = descriptor.copy(sourcePointer = FIXED_POINTER),
    liveRuleType = liveRule?.javaClass?.simpleName,
    liveRuleScope = liveRule?.analyzeScope,
    liveRuleReason = liveRule?.reason,
    executionPaths = executionPaths,
    executionPathUnconfirmed = executionPathUnconfirmed,
)

private fun CodeInsightTestFixture.addArchUnitStubs(): PsiFile {
    addArchUnitEntryPointDeclarations()
    addFileToProject("com/tngtech/archunit/junit/ArchTest.java", "package com.tngtech.archunit.junit; public @interface ArchTest {}")
    addFileToProject(
        "com/tngtech/archunit/junit/AnalyzeClasses.java",
        "package com.tngtech.archunit.junit; public @interface AnalyzeClasses { String[] packages() default {}; }",
    )
    addFileToProject("com/example/targets/Marker.java", "package com.example.targets; public @interface Marker {}")
    addFileToProject(
        "java/lang/Throwable.java",
        "package java.lang; public class Throwable { public void printStackTrace() {} }",
    )
    return addFileToProject("com/example/targets/BaseType.java", "package com.example.targets; public class BaseType {}")
}

private fun syntheticRuleFileSource(
    file: Int,
    rulesPerFile: Int,
): String = buildString {
    appendLine("package com.example.rules;")
    appendLine()
    appendLine("import com.example.targets.BaseType;")
    appendLine("import com.example.targets.Marker;")
    appendLine("import com.tngtech.archunit.junit.AnalyzeClasses;")
    appendLine("import com.tngtech.archunit.junit.ArchTest;")
    appendLine("import com.tngtech.archunit.lang.ArchRule;")
    appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;")
    appendLine("import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;")
    appendLine()
    appendLine("@AnalyzeClasses(packages = \"\")")
    appendLine("class Rules$file {")
    repeat(rulesPerFile) { rule ->
        val name = SyntheticArchProject.ruleName(file, rule)
        appendLine("    @ArchTest static final ArchRule $name = ${syntheticRuleBody(file, rule)};")
    }
    appendLine("}")
}

private fun syntheticRuleBody(
    file: Int,
    rule: Int,
): String = when (SyntheticArchProject.kindOf(rule)) {
    SyntheticRuleKind.CLASS_NAME_SUFFIX ->
        "classes().that().resideInAPackage(\"..service${file}x$rule..\").should().haveSimpleNameEndingWith(\"Service\")"
    SyntheticRuleKind.PACKAGE_DEPENDENCY_BAN ->
        "noClasses().that().resideInAPackage(\"..domain${file}x$rule..\").should().dependOnClassesThat()" +
            ".resideInAPackage(\"..infra${file}x$rule..\")"
    SyntheticRuleKind.CLASS_CONVENTION ->
        "classes().that().areNotEnums().should().beAssignableTo(BaseType.class)"
    SyntheticRuleKind.FORBIDDEN_ANNOTATION ->
        "noClasses().that().resideInAPackage(\"..web${file}x$rule..\").should().beAnnotatedWith(Marker.class)"
    SyntheticRuleKind.CODE_ACCESS ->
        "noClasses().should().callMethod(java.lang.Throwable.class, \"printStackTrace\")"
}
