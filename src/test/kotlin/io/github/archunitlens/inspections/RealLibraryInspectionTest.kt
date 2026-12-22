package io.github.archunitlens.inspections

import com.intellij.openapi.application.runReadAction
import com.intellij.openapi.components.service
import com.intellij.psi.JavaPsiFacade
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiCompiledElement
import com.intellij.psi.PsiEnumConstant
import com.intellij.psi.PsiMember
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiModifier
import com.intellij.psi.PsiReferenceExpression
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.RealJdkAndArchUnitProjectDescriptor
import io.github.archunitlens.addJavaFileAtPackagePath
import io.github.archunitlens.rules.AnalyzeScope
import io.github.archunitlens.rules.ArchRuleProjectService
import io.github.archunitlens.rules.ArchRuleSource
import io.github.archunitlens.rules.ArchRuleSourceFinder
import io.github.archunitlens.rules.ArchUnitVersion
import io.github.archunitlens.rules.PredefinedRuleCatalog
import io.github.archunitlens.rules.PredefinedRuleGap
import io.github.archunitlens.rules.ProjectToolVersions
import io.github.archunitlens.rules.RawCallExtractor
import io.github.archunitlens.rules.RulePriority
import io.github.archunitlens.rules.SupportStatus
import io.github.archunitlens.rules.UnsupportedReason
import io.github.archunitlens.rules.evaluator.DeclarationAnnotationFacts
import io.github.archunitlens.rules.evaluator.MetaAnnotationFacts
import io.github.archunitlens.testing.checkedHighlighting
import java.nio.file.Path

/**
 * Runs ArchUnit Lens against compiled classes: the JDK of the test run and the real ArchUnit JAR as library roots.
 *
 * The stub-based tests stay as the fast, deterministic suite; this class guards the paths that only compiled PSI
 * (`PsiCompiledElement`) reaches: library enum constants, retention and meta-annotations of compiled annotations,
 * `@SuppressWarnings` resolution, and the real signatures of `ArchRuleDefinition`. The expected verdicts were
 * checked against real ArchUnit on classes compiled from the same fixture sources.
 *
 * `@ArchTest` and `@AnalyzeClasses` come from the `archunit-junit` artifacts, which are not library roots here, so
 * `src/test/testData/realLibrary/junit` declares them as source stubs.
 */
class RealLibraryInspectionTest : BasePlatformTestCase() {
    override fun getProjectDescriptor(): LightProjectDescriptor = RealJdkAndArchUnitProjectDescriptor

    override fun setUp() {
        super.setUp()
        addFixture("junit/ArchTest.java")
        addFixture("junit/AnalyzeClasses.java")
        myFixture.enableInspections(ArchUnitLensInspection())
    }

    fun testFixtureResolvesCompiledJdkAndArchUnitClasses() {
        val timeUnit = findClass("java.util.concurrent.TimeUnit")
        assertTrue(timeUnit is PsiCompiledElement)
        val definition = findClass("com.tngtech.archunit.lang.syntax.ArchRuleDefinition")
        assertTrue(definition is PsiCompiledElement)
        assertTrue(definition.hasModifierProperty(PsiModifier.FINAL))
        assertEquals(listOf("com.tngtech.archunit.lang.syntax.elements.GivenClasses"), classesRootReturnTypes(definition))
    }

    fun testLibraryEnumConstantReadsAreReportedAndInlinedConstantsAreNot() {
        addFixture("codeAccess/ArchitectureRules.java")
        assertLiveRules(2)
        val clock = addFixture("codeAccess/Clock.java")
        myFixture.configureFromExistingVirtualFile(clock.virtualFile)

        val enumReads = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiReferenceExpression::class.java)
            .filter { it.resolve() is PsiEnumConstant }
        assertEquals(3, enumReads.size)
        assertTrue(enumReads.all { it.resolve() is PsiCompiledElement })
        // SECONDS read twice (qualified and static import) is the positive control for the silent MINUTES and MAX_VALUE.
        assertEquals(
            listOf("no_seconds on qualifiedRead", "no_seconds on staticImportRead"),
            warnings(),
        )
    }

    fun testRetentionAndTargetOfCompiledAnnotationsAreReadFromClassFiles() {
        addFixture("annotations/MemberClasses.java")
        val members = findClass("com.example.members.Members")
        val field = members.findFieldByName("oldField", false)!!
        val method = members.findMethodsByName("safeVarargs", false).single()

        assertEquals(true, retainedInClassFile("java.lang.Deprecated"))
        assertEquals(true, retainedInClassFile("java.lang.SafeVarargs"))
        // No @Retention: the class-file default CLASS applies.
        assertEquals(true, retainedInClassFile("com.tngtech.archunit.Internal"))
        assertEquals(false, retainedInClassFile("java.lang.SuppressWarnings"))
        assertEquals(false, retainedInClassFile("java.lang.Override"))
        assertEquals(true, DeclarationAnnotationFacts.isDeclarationAnnotationOn(findClass("java.lang.Deprecated"), field))
        assertEquals(true, DeclarationAnnotationFacts.isDeclarationAnnotationOn(findClass("java.lang.SafeVarargs"), method))
    }

    fun testMetaAnnotationsOfCompiledAnnotationsIncludingClassRetainedOnesAreFollowed() {
        addFixture("annotations/SourceClasses.java")

        val publicApi = findClass("com.example.source.PublicApiOnly")
        val deprecated = findClass("com.example.source.DeprecatedOnly")
        val suppressed = findClass("com.example.source.SuppressedOnly")
        // PublicAPI is annotated with @Documented (runtime visible) and @Internal (class retained, invisible at run time).
        assertEquals(true, MetaAnnotationFacts.matches(publicApi, "java.lang.annotation.Documented"))
        assertEquals(true, MetaAnnotationFacts.matches(publicApi, "com.tngtech.archunit.Internal"))
        assertEquals(true, MetaAnnotationFacts.matches(deprecated, "java.lang.annotation.Documented"))
        assertEquals(false, MetaAnnotationFacts.matches(deprecated, "com.tngtech.archunit.Internal"))
        // A source-retained annotation is dropped by javac, so it is neither a direct nor a meta annotation.
        assertEquals(false, MetaAnnotationFacts.matches(suppressed, "java.lang.annotation.Documented"))
        assertEquals(false, MetaAnnotationFacts.matches(suppressed, "java.lang.SuppressWarnings"))
    }

    fun testClassAnnotationRulesFollowCompiledRetentionAndMetaAnnotations() {
        addFixture("annotations/ArchitectureRules.java")
        assertLiveRules(8)
        val file = addFixture("annotations/SourceClasses.java")
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        assertEquals(
            listOf(
                "require_deprecated on PublicApiOnly",
                "require_deprecated on SuppressedOnly",
                "require_documented_meta on SuppressedOnly",
                "require_internal_meta on DeprecatedOnly",
                "require_internal_meta on SuppressedOnly",
                "require_suppress_warnings on DeprecatedOnly",
                "require_suppress_warnings on PublicApiOnly",
                "require_suppress_warnings on SuppressedOnly",
            ),
            warnings(),
        )
    }

    fun testMemberAnnotationRulesFollowCompiledRetentionAndTargets() {
        addFixture("annotations/ArchitectureRules.java")
        assertLiveRules(8)
        val file = addFixture("annotations/MemberClasses.java")
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        // The source-retained @SuppressWarnings members are silent; the deprecated field and the @SafeVarargs method
        // are the positive controls.
        assertEquals(
            listOf("no_deprecated_fields on oldField", "no_safe_varargs_methods on safeVarargs"),
            warnings(),
        )
    }

    fun testSuppressWarningsOfTheRealJdkSuppressesOnlyTheArchUnitLensId() {
        addFixture("suppression/ArchitectureRules.java")
        assertLiveRules(2)
        val file = addFixture("suppression/Targets.java")
        myFixture.configureFromExistingVirtualFile(file.virtualFile)

        assertTrue(findClass("java.lang.SuppressWarnings") is PsiCompiledElement)
        // Unsuppressed, the unrelated suppression, and the siblings of a suppressed field still warn; the suppressed
        // class (with its field) and the suppressed field stay silent.
        assertEquals(
            listOf(
                "no_deprecated_fields on sibling",
                "no_deprecated_fields on unsuppressedField",
                "only_interfaces on SuppressedField",
                "only_interfaces on Unsuppressed",
                "only_interfaces on UnrelatedSuppression",
            ).sorted(),
            warnings(),
        )
    }

    fun testRealArchRuleDefinitionRootsAndAnalyzeClassesScopeAreDiscovered() {
        addFixture("discovery/DomainAnchor.java")
        addFixture("discovery/InfraClient.java")
        addFixture("discovery/fake/ArchRuleDefinition.java")
        val rules = addFixture("discovery/ArchitectureRules.java")

        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }
        assertEquals(setOf("types_are_final", "domain_is_independent", "forged_roots_stay_unsupported"), discoveries.keys)
        listOf("types_are_final", "domain_is_independent").forEach { name ->
            val discovery = discoveries.getValue(name)
            assertNotNull(name, discovery.liveRule)
            assertEquals(name, AnalyzeScope.Packages(listOf("com.example.domain")), discovery.descriptor.scope)
        }
        assertEquals("Domain types are closed.", discoveries.getValue("types_are_final").descriptor.reason)
        val forged = discoveries.getValue("forged_roots_stay_unsupported")
        assertNull(forged.liveRule)
        assertEquals(SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("classes")), forged.descriptor.supportStatus)

        val entryPoints = ArchRuleSourceFinder.findInFile(rules).filterIsInstance<ArchRuleSource>().associate { source ->
            source.ruleName to RawCallExtractor.callsWithSource(source.initializer).first().second
        }
        assertTrue(RawCallExtractor.isArchUnitEntryPoint(entryPoints.getValue("types_are_final")))
        assertTrue(RawCallExtractor.isArchUnitEntryPoint(entryPoints.getValue("domain_is_independent")))
        assertFalse(RawCallExtractor.isArchUnitEntryPoint(entryPoints.getValue("forged_roots_stay_unsupported")))
        assertTrue(entryPoints.getValue("types_are_final").resolveMethod() is PsiCompiledElement)
    }

    /**
     * `priority(...)` returns the real `ArchRuleDefinition.Creator`, whose entry points begin the same rules with the
     * priority it names; a `Creator` held in a field begins no chain that ArchUnit Lens reads.
     */
    fun testPriorityPrefixOfTheRealArchRuleDefinitionWarnsAsTheRuleWithoutIt() {
        addFixture("discovery/DomainAnchor.java")
        addFixture("discovery/InfraClient.java")
        val rules = addFixture("discovery/PriorityRules.java")
        val domain = addFixture("discovery/DomainTypes.java")

        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }
        assertEquals(RulePriority.HIGH, discoveries.getValue("types_are_final").descriptor.priority)
        assertEquals(RulePriority.LOW, discoveries.getValue("domain_is_independent").descriptor.priority)
        val creatorField = discoveries.getValue("creator_field_stays_unsupported")
        assertNull(creatorField.liveRule)
        assertEquals(SupportStatus.Unsupported(UnsupportedReason.UnsupportedEntryPoint("classes")), creatorField.descriptor.supportStatus)
        assertLiveRules(2)

        val calls = ArchRuleSourceFinder.findInFile(rules).filterIsInstance<ArchRuleSource>()
            .single { it.ruleName == "types_are_final" }
            .let { RawCallExtractor.callsWithSource(it.initializer).map { call -> call.second } }
        assertTrue(calls[1].resolveMethod() is PsiCompiledElement)
        assertTrue(RawCallExtractor.isArchUnitCreatorEntryPoint(calls[1]))

        myFixture.configureFromExistingVirtualFile(domain.virtualFile)
        val domainWarnings = warnings()
        assertTrue(domainWarnings.toString(), "types_are_final on Entity" in domainWarnings)
        assertTrue(domainWarnings.toString(), domainWarnings.any { it.startsWith("domain_is_independent on") })
        assertFalse(domainWarnings.toString(), domainWarnings.any { it.endsWith("on Closed") })
    }

    fun testAnalyzeClassesScopeLimitsWarningsToTheImportedPackage() {
        addFixture("discovery/DomainAnchor.java")
        addFixture("discovery/fake/ArchRuleDefinition.java")
        addFixture("discovery/ArchitectureRules.java")
        val infra = addFixture("discovery/InfraClient.java")
        val domain = addFixture("discovery/DomainTypes.java")

        myFixture.configureFromExistingVirtualFile(domain.virtualFile)
        // Entity is the positive control: it is in scope and neither final nor independent of the infra package.
        val domainWarnings = warnings()
        assertTrue(domainWarnings.toString(), "types_are_final on Entity" in domainWarnings)
        assertTrue(domainWarnings.toString(), domainWarnings.any { it.startsWith("domain_is_independent on") })
        assertFalse(domainWarnings.toString(), domainWarnings.any { it.endsWith("on Closed") })

        myFixture.configureFromExistingVirtualFile(infra.virtualFile)
        assertEquals(emptyList<String>(), warnings())
    }

    /** The predefined rule resolves into the ArchUnit 1.4.1 JAR, whose definition of it ArchUnit Lens knows (#169). */
    fun testPredefinedRuleOfTheArchUnitJarIsEvaluatedWithTheDefinitionOfItsRelease() {
        listOf("Autowired.java", "Inject.java", "Resource.java", "PredefinedRules.java").forEach(::addPredefinedRuleFixture)
        myFixture.addJavaFileAtPackagePath("GeneralCodingRules.java", predefinedRuleFixture("ProjectGeneralCodingRules.java"))
        val targets = addPredefinedRuleFixture("InjectionTargets.java")

        val discoveries = project.service<ArchRuleProjectService>().discoveries().associateBy { it.ruleName }
        val constant = findClass("com.tngtech.archunit.library.GeneralCodingRules").findFieldByName("NO_CLASSES_SHOULD_USE_FIELD_INJECTION", false)!!
        assertTrue(constant is PsiCompiledElement)
        assertEquals(ArchUnitVersion(1, 4, 1), runReadAction { ProjectToolVersions.archUnitHolding(constant) })
        assertEquals(SupportStatus.Supported, discoveries.getValue("no_field_injection").descriptor.supportStatus)
        listOf("no_jodatime", "no_old_date_and_time").forEach { name ->
            assertEquals(name, SupportStatus.Supported, discoveries.getValue(name).descriptor.supportStatus)
        }
        assertEquals(
            SupportStatus.Unsupported(
                UnsupportedReason.PredefinedRule(
                    "com.tngtech.archunit.library.DependencyRules.NO_CLASSES_SHOULD_DEPEND_UPPER_PACKAGES",
                    gap = PredefinedRuleGap.PACKAGE_OF_DEPENDENT_CLASS,
                ),
            ),
            discoveries.getValue("no_upper_packages").descriptor.supportStatus,
        )
        // The table holds every predefined rule of the release.
        val constants = listOf("GeneralCodingRules", "DependencyRules").flatMap { name ->
            findClass("com.tngtech.archunit.library.$name").fields.filter { it.type.canonicalText == "com.tngtech.archunit.lang.ArchRule" }.map { it.name }
        }
        assertEquals((PredefinedRuleCatalog.definitions.map { it.fieldName } + PredefinedRuleCatalog.gaps.keys.map { it.second }).sorted(), constants.sorted())
        myFixture.configureFromExistingVirtualFile(targets.virtualFile)
        // The injected fields are the positive control for the plain field, the constructor, and the setter.
        assertEquals(
            listOf("clock", "dataSource", "repository"),
            warnings().filter { it.startsWith("no_field_injection on") }.map { it.substringAfter(" on ") },
        )
    }

    private fun predefinedRuleFixture(name: String): String = Path.of("src/test/testData/predefinedRules", name).toFile().readText()

    private fun addPredefinedRuleFixture(name: String) = myFixture.addJavaFileAtPackagePath(name, predefinedRuleFixture(name))

    private fun addFixture(path: String) = myFixture.addJavaFileAtPackagePath(
        path.substringAfterLast('/'),
        Path.of("src/test/testData/realLibrary", path).toFile().readText(),
    )

    private fun findClass(qualifiedName: String): PsiClass = checkNotNull(
        JavaPsiFacade.getInstance(project).findClass(qualifiedName, GlobalSearchScope.allScope(project)),
    ) { "$qualifiedName does not resolve" }

    private fun retainedInClassFile(annotation: String): Boolean? = DeclarationAnnotationFacts.isRetainedInClassFile(findClass(annotation))

    private fun classesRootReturnTypes(definition: PsiClass): List<String> = definition.findMethodsByName("classes", false)
        .mapNotNull { (it as PsiMethod).returnType?.canonicalText }

    private fun assertLiveRules(expected: Int) {
        val discoveries = project.service<ArchRuleProjectService>().discoveries()
        assertEquals(discoveries.toString(), expected, discoveries.count { it.liveRule != null })
    }

    /** Each warning as `rule on enclosing member or class`, sorted, keeping duplicates. */
    private fun warnings(): List<String> {
        val file = myFixture.file
        return myFixture.checkedHighlighting()
            .archUnitLensWarningsByRule()
            .map { (rule, info) ->
                val owner = PsiTreeUtil.getParentOfType(file.findElementAt(info.startOffset), PsiMember::class.java)
                "$rule on ${owner?.name}"
            }
            .sorted()
    }
}
