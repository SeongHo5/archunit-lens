package io.github.archunitlens.rules

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.psi.PsiFile
import com.intellij.testFramework.VfsTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import io.github.archunitlens.settings.ArchUnitLensSettings
import io.github.archunitlens.testing.CompiledClass
import io.github.archunitlens.testing.ContentRootKind
import io.github.archunitlens.testing.addCompiledLibrary
import io.github.archunitlens.testing.assertRootsRestoredWhenDisposed
import io.github.archunitlens.testing.removeCompiledLibrary
import io.github.archunitlens.testing.useDefaultSettingsUntilDisposed
import io.github.archunitlens.testing.withContentRoot
import java.nio.file.Path

/**
 * The effective scope of a rule follows every edit that changes which test classes run it, and nothing else is parsed
 * again. A rule that loses its last path becomes execution path unconfirmed and leaves the package lookups, and is live
 * again when a path appears. Each test edits one input of the execution graph back and forth and asserts the scope a
 * stale graph would get wrong, then compares with a fresh collection.
 *
 * `BaseRules` declares `base_rule` in its own file, so a scope change shows up in a file that was not edited.
 */
class ExecutionScopeCacheTest : BasePlatformTestCase() {
    private val service: ArchRuleProjectService
        get() = project.service()

    override fun setUp() {
        super.setUp()
        useDefaultSettingsUntilDisposed(testRootDisposable)
        myFixture.addArchUnitEntryPointDeclarations()
        STUBS.forEach { (path, file) ->
            myFixture.addFileToProject(path, Path.of("src/test/testData/executionScope/stubs/$file").toFile().readText())
        }
        addJava(
            "BaseRules",
            """
            public class BaseRules {
                @ArchTest
                static final ArchRule base_rule = classes().should().beInterfaces();
            }
            """,
        )
    }

    fun testInclusionAddedAndRemoved() {
        val runner = addJava(
            "IncludingTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class IncludingTest {
                @ArchTest
                static final ArchRule own_rule = classes().should().beInterfaces();
                // inclusion
            }
            """,
        )
        assertUnconfirmed()

        runner.editText { it.replace("// inclusion", "@ArchTest static final ArchTests included = ArchTests.in(BaseRules.class);") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))
        assertEquals(listOf(ExecutionVia.INCLUDED), service.discovery("base_rule").executionPaths.map { it.via })

        runner.editText { it.replace("@ArchTest static final ArchTests included = ArchTests.in(BaseRules.class);", "// inclusion") }
        assertUnconfirmed()
    }

    /**
     * The package lookup narrows the effective scope by the rule's selector and follows a scope change made in the
     * including class. `ev.other.svc` lies outside every scope a test class gives the rule, although the rule's own
     * class declares none; `ev.target.a` and `ev.target.b` lie inside one but outside the selector.
     */
    fun testPackageLookupFollowsAScopeChangeMadeInTheIncludingClass() {
        addJava(
            "SelectorRules",
            """
            public class SelectorRules {
                @ArchTest
                static final ArchRule svc_types_are_interfaces = classes().that().resideInAPackage("..svc..").should().beInterfaces();
            }
            """,
        )
        val runner = addJava(
            "IncludingTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class IncludingTest {
                @ArchTest
                static final ArchTests included = ArchTests.in(SelectorRules.class);
            }
            """,
        )
        assertTrue(service.rulesForPackage("ev.target.a.svc").single { it.ruleName == SELECTOR_RULE } is ClassConventionRule)
        assertEquals(setOf("ev.target.a.svc"), packagesWithSelectorRule())

        runner.editText { it.replace("ev.target.a", "ev.target.b") }
        assertEquals(setOf("ev.target.b.svc"), packagesWithSelectorRule())
        assertCachedDiscoveriesMatchFreshCollection(project)
    }

    private fun packagesWithSelectorRule(): Set<String> = LOOKUP_PACKAGES.filterTo(mutableSetOf()) { packageName ->
        service.rulesForPackage(packageName).any { it.ruleName == SELECTOR_RULE } &&
            service.discoveriesForPackage(packageName).any { it.ruleName == SELECTOR_RULE }
    }

    fun testExtendsAddedAndRemoved() {
        val subclass = addJava(
            "SubTest",
            """
            @AnalyzeClasses(packages = "ev.target.b")
            public class SubTest /* extends */ {
            }
            """,
        )
        assertUnconfirmed()

        subclass.editText { it.replace("/* extends */", "extends BaseRules") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.b")))
        assertEquals(listOf(ExecutionVia.INHERITED), service.discovery("base_rule").executionPaths.map { it.via })

        subclass.editText { it.replace("extends BaseRules", "/* extends */") }
        assertUnconfirmed()
    }

    fun testAnalyzeClassesAddedChangedAndRemovedOnTheRunnableClass() {
        val subclass = addJava(
            "SubTest",
            """
            /* annotation */
            public class SubTest extends BaseRules {
            }
            """,
        )
        assertUnconfirmed()

        subclass.editText { it.replace("/* annotation */", "@AnalyzeClasses(packages = \"ev.target.a\")") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        subclass.editText { it.replace("ev.target.a", "ev.target.b") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.b")))

        subclass.editText { it.replace("@AnalyzeClasses(packages = \"ev.target.b\")", "/* annotation */") }
        assertUnconfirmed()
    }

    fun testMetaAnnotationOwnAnalyzeClassesChanged() {
        val metaAnnotation = addJava(
            "ScopeX",
            """
            @Retention(RetentionPolicy.RUNTIME)
            @AnalyzeClasses(packages = "ev.target.a")
            public @interface ScopeX {
            }
            """,
        )
        addJava(
            "MetaTest",
            """
            @ScopeX
            public class MetaTest extends BaseRules {
            }
            """,
        )
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        metaAnnotation.editText { it.replace("ev.target.a", "ev.target.b") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.b")))

        metaAnnotation.editText { it.replace("RetentionPolicy.RUNTIME", "RetentionPolicy.CLASS") }
        assertUnconfirmed()
    }

    fun testIntermediateClassChanged() {
        val intermediate = addJava(
            "MidRules",
            """
            public class MidRules extends BaseRules {
            }
            """,
        )
        addJava(
            "SubTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class SubTest extends MidRules {
            }
            """,
        )
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        intermediate.editText { it.replace("extends BaseRules", "") }
        assertUnconfirmed()

        intermediate.editText { it.replace("class MidRules", "class MidRules extends BaseRules") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))
    }

    fun testUnrelatedEditParsesNoRuleFile() {
        val subclass = addJava(
            "SubTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class SubTest extends BaseRules {
            }
            """,
        )
        val unrelated = myFixture.addFileToProject("ev/app/Unrelated.java", "package ev.app; public class Unrelated { void run() {} }")
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        unrelated.editText { it.replace("void run() {}", "void run() { int changed = 1; }") }
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        myFixture.addFileToProject("ev/app/AnotherUnrelated.java", "package ev.app; public class AnotherUnrelated {}")
        assertEquals(0, service.recollect().parsedRuleCandidateFiles)
        assertCachedDiscoveriesMatchFreshCollection(project)

        // Positive control: a scope change of the runnable class parses the rule file that BaseRules declares.
        subclass.editText { it.replace("ev.target.a", "ev.target.b") }
        assertEquals(1, service.recollect().parsedRuleCandidateFiles)
        assertEquals(AnalyzeScope.Packages(listOf("ev.target.b")), service.discovery("base_rule").descriptor.scope)
    }

    fun testTestClassAddedInANewFileAfterTheFirstCollection() {
        assertUnconfirmed()

        // The new class declares no @ArchTest member, so only the annotation index search finds it.
        val subclass = addJava(
            "SubTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class SubTest extends BaseRules {
            }
            """,
        )
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        WriteCommandAction.runWriteCommandAction(project) { subclass.delete() }
        assertUnconfirmed()
    }

    fun testArchIgnoreToggledOnAnInterfaceOfTheTestClass() {
        val marker = addJava(
            "LegacyMarker",
            """
            /* ignore */
            public interface LegacyMarker {
            }
            """,
        )
        addJava(
            "SubTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class SubTest extends BaseRules implements LegacyMarker {
            }
            """,
        )
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        marker.editText { it.replace("/* ignore */", "@ArchIgnore") }
        assertTrue(service.discoveries().none { it.ruleName == "base_rule" })
        assertCachedDiscoveriesMatchFreshCollection(project)

        marker.editText { it.replace("@ArchIgnore", "/* ignore */") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))
    }

    fun testArchIgnoreToggledOnAnInheritedAnnotationDeclaredInAnotherFile() {
        val skip = addJava(
            "InheritedSkip",
            """
            @Retention(RetentionPolicy.RUNTIME)
            @java.lang.annotation.Inherited
            /* ignore */
            public @interface InheritedSkip {
            }
            """,
        )
        addJava(
            "SkippedBase",
            """
            @InheritedSkip
            public abstract class SkippedBase extends BaseRules {
            }
            """,
        )
        addJava(
            "SubTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class SubTest extends SkippedBase {
            }
            """,
        )
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        skip.editText { it.replace("/* ignore */", "@ArchIgnore") }
        assertTrue(service.discoveries().none { it.ruleName == "base_rule" })
        assertCachedDiscoveriesMatchFreshCollection(project)

        skip.editText { it.replace("@ArchIgnore", "/* ignore */") }
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))
    }

    fun testLibraryWithACompiledSuperclassAddedAndRemoved() {
        addJava(
            "HidingRules",
            """
            public interface HidingRules {
                @ArchTest
                ArchRule hidden_rule = classes().should().beInterfaces();
            }
            """,
        )
        addJava(
            "HidingTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class HidingTest extends ev.lib.CompiledMid implements HidingRules {
            }
            """,
        )
        addJava(
            "InterfaceOnlyTest",
            """
            @AnalyzeClasses(packages = "ev.target.b")
            public class InterfaceOnlyTest implements HidingRules {
            }
            """,
        )
        assertPackages("hidden_rule", "ev.target.a", "ev.target.b")

        // The compiled superclass of HidingTest declares a member of the same name, which hides the interface member.
        val library = module.addCompiledLibrary(
            testRootDisposable,
            "hiding-library",
            listOf(
                CompiledClass("ev/lib/CompiledBase", archTestRuleFields = listOf("hidden_rule")),
                CompiledClass("ev/lib/CompiledMid", superName = "ev/lib/CompiledBase"),
            ),
        )
        assertPackages("hidden_rule", "ev.target.b")

        module.removeCompiledLibrary(library)
        assertPackages("hidden_rule", "ev.target.a", "ev.target.b")
    }

    fun testScanExclusionChangedForTheTestClass() {
        val state = service<ArchUnitLensSettings>().state
        state.excludedPathFragments = ""
        myFixture.addFileToProject(
            "ev/legacy/SubTest.java",
            """
            package ev.legacy;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import ev.tests.BaseRules;

            @AnalyzeClasses(packages = "ev.target.a")
            public class SubTest extends BaseRules {
            }
            """.trimIndent(),
        )
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

        state.excludedPathFragments = "legacy"
        assertUnconfirmed()

        state.excludedPathFragments = ""
        assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))
    }

    fun testSecondClassWithTheSameBinaryNameAddedAndRemoved() {
        module.assertRootsRestoredWhenDisposed(testRootDisposable)
        addJava(
            "SubTest",
            """
            @AnalyzeClasses(packages = "ev.target.a")
            public class SubTest extends BaseRules {
            }
            """,
        )
        myFixture.withContentRoot(module, "second-module-src", ContentRootKind.PRODUCTION_SOURCE) { root ->
            assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))

            val duplicate = VfsTestUtil.createFile(
                root,
                "ev/tests/SubTest.java",
                "$HEADER\n@AnalyzeClasses(packages = \"ev.target.b\")\npublic class SubTest extends BaseRules {\n}\n",
            )
            // Each of the two classes runs the inherited rule with its own scope.
            val discovery = service.discovery("base_rule")
            assertEquals(setOf("ev.target.a", "ev.target.b"), (discovery.descriptor.scope as AnalyzeScope.Packages).packageNames.toSet())
            assertEquals(discovery.descriptor.scope, discovery.liveRule?.analyzeScope)
            assertEquals(listOf("ev.tests.SubTest", "ev.tests.SubTest"), discovery.executionPaths.map { it.runnableClass })
            assertCachedDiscoveriesMatchFreshCollection(project)

            VfsTestUtil.deleteFile(duplicate)
            assertScope(AnalyzeScope.Packages(listOf("ev.target.a")))
        }
    }

    private fun assertPackages(
        ruleName: String,
        vararg expected: String,
    ) {
        val discovery = service.discovery(ruleName)
        assertEquals(expected.toSet(), (discovery.descriptor.scope as AnalyzeScope.Packages).packageNames.toSet())
        assertEquals(discovery.descriptor.scope, discovery.liveRule?.analyzeScope)
        assertCachedDiscoveriesMatchFreshCollection(project)
    }

    /** No test class runs `base_rule`: it is listed as execution path unconfirmed and not evaluated. */
    private fun assertUnconfirmed() {
        val discovery = service.discovery("base_rule")
        assertTrue(discovery.executionPathUnconfirmed)
        assertNull(discovery.liveRule)
        assertEquals(emptyList<ExecutionPath>(), discovery.executionPaths)
        assertTrue(TARGET_PACKAGES.none { packageName -> service.rulesForPackage(packageName).any { it.ruleName == "base_rule" } })
        assertCachedDiscoveriesMatchFreshCollection(project)
    }

    private fun assertScope(expected: AnalyzeScope) {
        val discovery = service.discovery("base_rule")
        assertEquals(expected, discovery.descriptor.scope)
        assertEquals(expected, discovery.liveRule?.analyzeScope)
        // Control for the lookup above: the live rule applies in the packages of its scope.
        (expected as? AnalyzeScope.Packages)?.packageNames?.filter(TARGET_PACKAGES::contains)?.forEach { packageName ->
            assertTrue(packageName, service.rulesForPackage(packageName).any { it.ruleName == "base_rule" })
        }
        assertCachedDiscoveriesMatchFreshCollection(project)
    }

    private fun addJava(
        name: String,
        body: String,
    ): PsiFile = myFixture.addFileToProject("ev/tests/$name.java", "$HEADER\n${body.trimIndent()}\n")

    private fun ArchRuleProjectService.discovery(ruleName: String): DiscoveredArchRule = discoveries().single { it.ruleName == ruleName }

    private companion object {
        val TARGET_PACKAGES = listOf("ev.target.a", "ev.target.b")
        val HEADER = """
            package ev.tests;

            import com.tngtech.archunit.junit.AnalyzeClasses;
            import com.tngtech.archunit.junit.ArchIgnore;
            import com.tngtech.archunit.junit.ArchTest;
            import com.tngtech.archunit.junit.ArchTests;
            import com.tngtech.archunit.lang.ArchRule;
            import java.lang.annotation.Retention;
            import java.lang.annotation.RetentionPolicy;

            import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
        """.trimIndent()

        const val SELECTOR_RULE = "svc_types_are_interfaces"

        val LOOKUP_PACKAGES = listOf("ev.target.a", "ev.target.a.svc", "ev.target.b", "ev.target.b.svc", "ev.other.svc")

        val STUBS = listOf(
            "com/tngtech/archunit/junit/AnalyzeClasses.java" to "AnalyzeClasses.java",
            "com/tngtech/archunit/junit/ArchTest.java" to "ArchTest.java",
            "com/tngtech/archunit/junit/ArchTests.java" to "ArchTests.java",
            "com/tngtech/archunit/junit/ArchIgnore.java" to "ArchIgnore.java",
            "java/lang/annotation/Retention.java" to "Retention.java",
            "java/lang/annotation/RetentionPolicy.java" to "RetentionPolicy.java",
            "java/lang/annotation/Inherited.java" to "Inherited.java",
        )
    }
}
